package com.chatqy.generation;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.stereotype.Service;

import com.chatqy.importer.chunk.TokenCounter;
import com.chatqy.retrieval.ChunkSearchService;
import com.chatqy.retrieval.RerankedChunk;
import com.chatqy.retrieval.RetrievalRequest;
import com.chatqy.retrieval.SpeakerScope;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 核心 RAG 回答服务：混合召回（dense + 关键词 + RRF） -> rerank + 最低分过滤 -> 组装上下文 -> 调 LLM 生成带引用的回答。
 *
 * <p>没有命中可用上下文时直接返回兜底文案，不调用大模型，避免无依据生成。人设既影响 system prompt 口吻，
 * 也把检索范围限定到该群友映射的 (corpus_id, speaker) 组合；通用会话不限定范围。</p>
 */
@Service
public class ChatGenerationService implements AnswerGenerator {

    private static final Logger log = LoggerFactory.getLogger(ChatGenerationService.class);

    public static final String NO_ANSWER_TEXT = "没有在当前知识库中找到与这个问题相关的聊天记录，暂时无法回答。";

    private static final String BASE_SYSTEM_PROMPT = """
            你是 ChatQy 群聊知识库助手。请只依据用户提供的【参考资料】回答：
            1. 尽量使用资料中的原话和细节，不要编造资料里没有的信息；
            2. 在相关句子后标注引用编号，例如 [1]、[2]，编号必须与资料中的编号一致；
            3. 如果资料不足以回答，直接说明“根据当前聊天记录无法确定”；
            4. 使用自然、简洁的中文回答。
            """;

    private final ChunkSearchService searchService;
    private final PromptContextBuilder contextBuilder;
    private final ChatClient chatClient;
    private final TokenCounter tokenCounter;

    public ChatGenerationService(
            ChunkSearchService searchService,
            PromptContextBuilder contextBuilder,
            ChatClient chatClient,
            TokenCounter tokenCounter) {
        this.searchService = Objects.requireNonNull(searchService, "searchService 不能为空");
        this.contextBuilder = Objects.requireNonNull(contextBuilder, "contextBuilder 不能为空");
        this.chatClient = Objects.requireNonNull(chatClient, "chatClient 不能为空");
        this.tokenCounter = Objects.requireNonNull(tokenCounter, "tokenCounter 不能为空");
    }

    @Override
    public ChatAnswer answer(String question) {
        return answer(null, null, question, null);
    }

    @Override
    public ChatAnswer answer(String personaSender, String question, GenerationParams params) {
        return answer(personaSender, null, question, params);
    }

    @Override
    public ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params) {
        validateQuestion(question);
        String trimmedQuestion = question.trim();
        PreparedPrompt prepared = prepare(trimmedQuestion, personaSender, speakerScopes, params);

        BuiltContext context = prepared.context();
        if (context.citations().isEmpty()) {
            long elapsedMs = elapsedMillis(prepared.startNanos());
            log.info("没有可用上下文，返回兜底回答：耗时 {} ms", elapsedMs);
            return new ChatAnswer(NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false);
        }

        ChatResponse response;
        try {
            response = chatClient.prompt()
                    .system(prepared.systemPrompt())
                    .user(prepared.userPrompt())
                    .call()
                    .chatResponse();
        } catch (RuntimeException ex) {
            throw new ChatGenerationException(
                    "大模型调用失败，问题长度=" + trimmedQuestion.length(), ex);
        }

        String answerText = extractAnswer(response);
        TokenUsage usage = resolveUsage(
                extractUsage(response), prepared.systemPrompt(), prepared.userPrompt(), answerText);
        String model = extractModel(response, "unknown");
        long elapsedMs = elapsedMillis(prepared.startNanos());
        log.info("RAG 回答完成：persona={}，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                safePersona(personaSender), context.citations().size(),
                usage.promptTokens(), usage.completionTokens(), elapsedMs);
        return new ChatAnswer(answerText, context.citations(), usage, model, elapsedMs, true);
    }

    @Override
    public Flux<ChatStreamEvent> stream(String question) {
        return stream(null, null, question, null);
    }

    @Override
    public Flux<ChatStreamEvent> stream(String personaSender, String question, GenerationParams params) {
        return stream(personaSender, null, question, params);
    }

    @Override
    public Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params) {
        validateQuestion(question);
        String trimmedQuestion = question.trim();
        PreparedPrompt prepared = prepare(trimmedQuestion, personaSender, speakerScopes, params);
        BuiltContext context = prepared.context();

        if (context.citations().isEmpty()) {
            long elapsedMs = elapsedMillis(prepared.startNanos());
            log.info("没有可用上下文，返回流式兜底回答：耗时 {} ms", elapsedMs);
            ChatAnswer fallback = new ChatAnswer(
                    NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false);
            return Flux.just(
                    new ChatStreamEvent.Delta(NO_ANSWER_TEXT),
                    new ChatStreamEvent.Done(fallback));
        }

        return Flux.defer(() -> {
            StringBuilder answerBuffer = new StringBuilder();
            AtomicReference<TokenUsage> usageRef = new AtomicReference<>(TokenUsage.ZERO);
            AtomicReference<String> modelRef = new AtomicReference<>("unknown");

            Flux<ChatStreamEvent> deltas = chatClient.prompt()
                    .system(prepared.systemPrompt())
                    .user(prepared.userPrompt())
                    .stream()
                    .chatResponse()
                    .<ChatStreamEvent>handle((response, sink) -> {
                        if (response == null) {
                            return;
                        }
                        String delta = extractDelta(response);
                        if (delta != null && !delta.isEmpty()) {
                            answerBuffer.append(delta);
                            sink.next(new ChatStreamEvent.Delta(delta));
                        }
                        TokenUsage chunkUsage = extractUsage(response);
                        if (hasUsage(chunkUsage)) {
                            usageRef.set(chunkUsage);
                        }
                        String model = extractModel(response, null);
                        if (model != null) {
                            modelRef.set(model);
                        }
                    })
                    .onErrorMap(
                            ex -> !(ex instanceof ChatGenerationException),
                            ex -> new ChatGenerationException(
                                    "流式大模型调用失败，问题长度=" + trimmedQuestion.length(),
                                    ex));

            Mono<ChatStreamEvent> done = Mono.defer(() -> {
                String answerText = answerBuffer.toString().strip();
                if (answerText.isEmpty()) {
                    return Mono.error(new ChatGenerationException("大模型返回了空回答"));
                }
                long elapsedMs = elapsedMillis(prepared.startNanos());
                TokenUsage usage = resolveUsage(
                        usageRef.get(), prepared.systemPrompt(), prepared.userPrompt(), answerText);
                ChatAnswer answer = new ChatAnswer(
                        answerText, context.citations(), usage, modelRef.get(), elapsedMs, true);
                log.info("RAG 流式回答完成：persona={}，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                        safePersona(personaSender), context.citations().size(),
                        usage.promptTokens(), usage.completionTokens(), elapsedMs);
                return Mono.just(new ChatStreamEvent.Done(answer));
            });

            return Flux.concat(deltas, done);
        });
    }

    private PreparedPrompt prepare(
            String question,
            String personaSender,
            List<SpeakerScope> speakerScopes,
            GenerationParams params) {
        long startNanos = System.nanoTime();
        List<RerankedChunk> chunks;
        BuiltContext context;
        if (params == null) {
            chunks = searchService.search(question, speakerScopes);
            context = contextBuilder.build(chunks);
        } else {
            RetrievalRequest coarseRequest = new RetrievalRequest(
                    question,
                    params.candidateTopK(),
                    params.similarityThreshold(),
                    List.of(),
                    speakerScopes);
            chunks = searchService.search(
                    coarseRequest, params.rerankTopN(), params.rerankMinScore());
            context = contextBuilder.build(chunks, params.toContextOptions());
        }
        String systemPrompt = buildSystemPrompt(personaSender);
        String userPrompt = context.citations().isEmpty()
                ? ""
                : buildUserPrompt(question, context.text());
        return new PreparedPrompt(context, systemPrompt, userPrompt, startNanos);
    }

    private static void validateQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question 不能为空");
        }
    }

    private static String buildSystemPrompt(String personaSender) {
        if (personaSender == null || personaSender.isBlank()) {
            return BASE_SYSTEM_PROMPT;
        }
        return BASE_SYSTEM_PROMPT
                + "\n5. 你正在模拟群聊成员「" + personaSender.trim()
                + "」：请用该成员的第一人称口吻和群聊风格回答，但仍只能依据参考资料，"
                + "不能编造该成员没说过或资料里没有的信息。\n";
    }

    private String buildUserPrompt(String question, String contextText) {
        return """
                【参考资料】
                %s

                【问题】
                %s

                请根据参考资料回答，并使用 [编号] 标注引用来源。
                """.formatted(contextText, question);
    }

    private static String extractAnswer(ChatResponse response) {
        if (response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                || response.getResult().getOutput().getText() == null
                || response.getResult().getOutput().getText().isBlank()) {
            throw new ChatGenerationException("大模型返回了空回答");
        }
        return response.getResult().getOutput().getText().strip();
    }

    private static String extractDelta(ChatResponse response) {
        if (response.getResults() == null || response.getResults().isEmpty()) {
            return null;
        }
        Generation generation = response.getResult();
        if (generation == null || generation.getOutput() == null) {
            return null;
        }
        return generation.getOutput().getText();
    }

    private static String extractModel(ChatResponse response, String fallback) {
        if (response == null || response.getMetadata() == null) {
            return fallback;
        }
        String model = response.getMetadata().getModel();
        return model == null || model.isBlank() ? fallback : model;
    }

    private static TokenUsage extractUsage(ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return TokenUsage.ZERO;
        }
        Usage usage = response.getMetadata().getUsage();
        if (usage == null) {
            return TokenUsage.ZERO;
        }
        return TokenUsage.from(
                usage.getPromptTokens(),
                usage.getCompletionTokens(),
                usage.getTotalTokens());
    }

    private TokenUsage resolveUsage(
            TokenUsage usage, String systemPrompt, String userPrompt, String answerText) {
        if (hasUsage(usage)) {
            return usage;
        }
        int promptTokens = tokenCounter.count(systemPrompt) + tokenCounter.count(userPrompt);
        int completionTokens = tokenCounter.count(answerText);
        log.warn("大模型响应未返回 token usage，使用本地 tokenizer 估算：prompt={}，completion={}",
                promptTokens, completionTokens);
        return new TokenUsage(promptTokens, completionTokens, promptTokens + completionTokens);
    }

    private static boolean hasUsage(TokenUsage usage) {
        return usage != null
                && (usage.promptTokens() > 0 || usage.completionTokens() > 0 || usage.totalTokens() > 0);
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static String safePersona(String personaSender) {
        return personaSender == null || personaSender.isBlank() ? "通用" : personaSender.trim();
    }

    private record PreparedPrompt(BuiltContext context, String systemPrompt, String userPrompt, long startNanos) {
    }
}