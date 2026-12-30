package com.chatqy.generation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.chatqy.debug.DebugTrace;
import com.chatqy.importer.chunk.TokenCounter;
import com.chatqy.memory.MemoryOptions;
import com.chatqy.retrieval.ChunkSearchService;
import com.chatqy.retrieval.RerankedChunk;
import com.chatqy.retrieval.RetrievalRequest;
import com.chatqy.retrieval.SearchOutcome;
import com.chatqy.retrieval.SearchTrace;
import com.chatqy.retrieval.SpeakerScope;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 核心 RAG 回答服务：混合召回（dense + 关键词 + RRF） -> rerank + 最低分过滤 -> 组装上下文 -> 调 LLM 生成带引用的回答。
 *
 * <p>没有命中可用上下文时直接返回兜底文案，不调用大模型，避免无依据生成。人设既影响 system prompt 口吻，
 * 也把检索范围限定到该群友映射的 (corpus_id, speaker) 组合；通用会话不限定范围。
 * 短期记忆只把最近若干轮对话放进生成提示词，用于理解上下文与指代；当前检索仍使用本轮问题（问题改写后续再做）。</p>
 */
@Service
public class ChatGenerationService implements AnswerGenerator {

    private static final Logger log = LoggerFactory.getLogger(ChatGenerationService.class);

    public static final String NO_ANSWER_TEXT = "没有在当前知识库中找到与这个问题相关的聊天记录，暂时无法回答。";

    private static final Pattern CITATION_MARKER = Pattern.compile("\\[\\d+\\]");

    private static final String BASE_SYSTEM_PROMPT = """
            你是 ChatQy 群聊知识库助手。请只依据用户提供的【参考资料】回答：
            1. 尽量使用资料中的原话和细节，不要编造资料里没有的信息；
            2. 在相关句子后标注引用编号，例如 [1]、[2]，编号必须与资料中的编号一致；
            3. 如果资料不足以回答，直接说明“根据当前聊天记录无法确定”；
            4. 使用自然、简洁的中文回答；
            5. 可以使用【最近对话】理解指代和上下文，但事实依据仍只能来自【参考资料】，不要复述与本轮无关的历史内容。
            """;

    private final ChunkSearchService searchService;
    private final PromptContextBuilder contextBuilder;
    private final ChatClient chatClient;
    private final TokenCounter tokenCounter;
    private final MemoryOptions memoryOptions;

    @Autowired
    public ChatGenerationService(
            ChunkSearchService searchService,
            PromptContextBuilder contextBuilder,
            ChatClient chatClient,
            TokenCounter tokenCounter,
            MemoryOptions memoryOptions) {
        this.searchService = Objects.requireNonNull(searchService, "searchService 不能为空");
        this.contextBuilder = Objects.requireNonNull(contextBuilder, "contextBuilder 不能为空");
        this.chatClient = Objects.requireNonNull(chatClient, "chatClient 不能为空");
        this.tokenCounter = Objects.requireNonNull(tokenCounter, "tokenCounter 不能为空");
        this.memoryOptions = Objects.requireNonNull(memoryOptions, "memoryOptions 不能为空");
    }

    /** 兼容旧测试/调用：使用默认短期记忆参数。 */
    public ChatGenerationService(
            ChunkSearchService searchService,
            PromptContextBuilder contextBuilder,
            ChatClient chatClient,
            TokenCounter tokenCounter) {
        this(searchService, contextBuilder, chatClient, tokenCounter, MemoryOptions.defaults());
    }

    @Override
    public ChatAnswer answer(String question) {
        return answer(null, null, question, null, List.of(), false);
    }

    @Override
    public ChatAnswer answer(String personaSender, String question, GenerationParams params) {
        return answer(personaSender, null, question, params, List.of(), false);
    }

    @Override
    public ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params) {
        return answer(personaSender, speakerScopes, question, params, List.of(), false);
    }

    @Override
    public ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history) {
        return answer(personaSender, speakerScopes, question, params, history, false);
    }

    @Override
    public ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        validateQuestion(question);
        String trimmedQuestion = question.trim();
        PreparedPrompt prepared = prepare(
                trimmedQuestion, personaSender, speakerScopes, params, history, debug);

        BuiltContext context = prepared.context();
        if (context.citations().isEmpty()) {
            long elapsedMs = elapsedMillis(prepared.startNanos());
            log.info("没有可用上下文，返回兜底回答：耗时 {} ms", elapsedMs);
            DebugTrace trace = prepared.debug()
                    ? buildDebugTrace(prepared, TokenUsage.ZERO, "none", elapsedMs, false)
                    : null;
            return new ChatAnswer(
                    NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false, trace);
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
        log.info("RAG 回答完成：persona={}，历史消息 {} 条，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                safePersona(personaSender), prepared.historyCount(), context.citations().size(),
                usage.promptTokens(), usage.completionTokens(), elapsedMs);
        DebugTrace trace = prepared.debug()
                ? buildDebugTrace(prepared, usage, model, elapsedMs, true)
                : null;
        return new ChatAnswer(answerText, context.citations(), usage, model, elapsedMs, true, trace);
    }

    @Override
    public Flux<ChatStreamEvent> stream(String question) {
        return stream(null, null, question, null, List.of(), false);
    }

    @Override
    public Flux<ChatStreamEvent> stream(String personaSender, String question, GenerationParams params) {
        return stream(personaSender, null, question, params, List.of(), false);
    }

    @Override
    public Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params) {
        return stream(personaSender, speakerScopes, question, params, List.of(), false);
    }

    @Override
    public Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history) {
        return stream(personaSender, speakerScopes, question, params, history, false);
    }

    @Override
    public Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        validateQuestion(question);
        String trimmedQuestion = question.trim();
        PreparedPrompt prepared = prepare(
                trimmedQuestion, personaSender, speakerScopes, params, history, debug);
        BuiltContext context = prepared.context();

        if (context.citations().isEmpty()) {
            long elapsedMs = elapsedMillis(prepared.startNanos());
            log.info("没有可用上下文，返回流式兜底回答：耗时 {} ms", elapsedMs);
            DebugTrace trace = prepared.debug()
                    ? buildDebugTrace(prepared, TokenUsage.ZERO, "none", elapsedMs, false)
                    : null;
            ChatAnswer fallback = new ChatAnswer(
                    NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false, trace);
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
                String model = modelRef.get();
                DebugTrace trace = prepared.debug()
                        ? buildDebugTrace(prepared, usage, model, elapsedMs, true)
                        : null;
                ChatAnswer answer = new ChatAnswer(
                        answerText, context.citations(), usage, model, elapsedMs, true, trace);
                log.info("RAG 流式回答完成：persona={}，历史消息 {} 条，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                        safePersona(personaSender), prepared.historyCount(), context.citations().size(),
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
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        long startNanos = System.nanoTime();
        BuiltContext context;
        SearchOutcome searchOutcome;
        if (params == null) {
            searchOutcome = searchService.searchWithTrace(question, speakerScopes);
            context = contextBuilder.build(searchOutcome.chunks());
        } else {
            RetrievalRequest coarseRequest = new RetrievalRequest(
                    question,
                    params.candidateTopK(),
                    params.similarityThreshold(),
                    List.of(),
                    speakerScopes);
            searchOutcome = searchService.searchWithTrace(
                    coarseRequest, params.rerankTopN(), params.rerankMinScore());
            context = contextBuilder.build(searchOutcome.chunks(), params.toContextOptions());
        }
        SearchTrace searchTrace = debug ? searchOutcome.trace() : null;
        String systemPrompt = buildSystemPrompt(personaSender);
        HistoryBlock historyBlock = formatHistory(history);
        String userPrompt = context.citations().isEmpty()
                ? ""
                : buildUserPrompt(question, context.text(), historyBlock.text());
        return new PreparedPrompt(
                context, systemPrompt, userPrompt, startNanos, historyBlock.messageCount(),
                debug, searchTrace, params, question, personaSender, speakerScopes);
    }

    private DebugTrace buildDebugTrace(
            PreparedPrompt prepared,
            TokenUsage usage,
            String model,
            long latencyMs,
            boolean answered) {
        SearchTrace searchTrace = prepared.searchTrace();
        GenerationParams params = prepared.params();
        List<DebugTrace.ChunkInfo> dense = searchTrace.denseCandidates().stream()
                .map(chunk -> new DebugTrace.ChunkInfo(
                        chunk.chunkId(), chunk.corpusId(), chunk.chunkIndex(), chunk.text(),
                        chunk.speakers(), chunk.score()))
                .toList();
        List<DebugTrace.ChunkInfo> keyword = searchTrace.keywordCandidates().stream()
                .map(chunk -> new DebugTrace.ChunkInfo(
                        chunk.chunkId(), chunk.corpusId(), chunk.chunkIndex(), chunk.text(),
                        chunk.speakers(), chunk.score()))
                .toList();
        List<DebugTrace.FusedInfo> fused = searchTrace.fusedCandidates().stream()
                .map(item -> new DebugTrace.FusedInfo(
                        item.chunkId(), item.corpusId(), item.chunkIndex(), item.text(), item.speakers(),
                        item.fusionScore(), item.denseRank(), item.keywordRank(), item.coarseRank()))
                .toList();
        List<DebugTrace.RerankInfo> rerank = searchTrace.rerankCandidates().stream()
                .map(item -> new DebugTrace.RerankInfo(
                        item.chunkId(), item.corpusId(), item.chunkIndex(), item.text(), item.speakers(),
                        item.rerankScore(), item.coarseRank(), item.rerankOrder(), item.kept(), item.dropReason()))
                .toList();
        List<DebugTrace.RerankInfo> finalCandidates = searchTrace.finalCandidates().stream()
                .map(chunk -> new DebugTrace.RerankInfo(
                        chunk.chunk().chunkId(), chunk.chunk().corpusId(), chunk.chunk().chunkIndex(),
                        chunk.chunk().text(), chunk.chunk().speakers(), chunk.rerankScore(),
                        chunk.vectorRank(), chunk.rerankRank(), true, null))
                .toList();
        List<DebugTrace.ContextInfo> contextCandidates = prepared.context().citations().stream()
                .map(citation -> new DebugTrace.ContextInfo(
                        citation.index(), citation.chunkId(), citation.corpusId(), citation.chunkIndex(),
                        citation.text(), citation.speakers(), citation.vectorScore(), citation.rerankScore()))
                .toList();

        DebugTrace.RequestInfo request = new DebugTrace.RequestInfo(
                prepared.question(),
                prepared.personaSender(),
                prepared.speakerScopes() == null
                        ? List.of()
                        : prepared.speakerScopes().stream()
                                .map(scope -> new DebugTrace.ScopeInfo(scope.corpusId(), scope.speaker()))
                                .toList(),
                prepared.historyCount(),
                params == null ? null : params.candidateTopK(),
                params == null ? null : params.similarityThreshold(),
                searchTrace.keywordTopK(),
                searchTrace.rrfK(),
                params == null ? null : params.rerankTopN(),
                params == null ? null : params.rerankMinScore(),
                params == null ? null : params.contextMaxTokens(),
                params == null ? null : params.contextMaxChunks());
        DebugTrace.RetrievalInfo retrieval = new DebugTrace.RetrievalInfo(
                dense, keyword, searchTrace.keywordDegraded(), searchTrace.keywordError(),
                fused, rerank, finalCandidates, contextCandidates,
                searchTrace.skipReason(), searchTrace.elapsedMs());
        DebugTrace.PromptInfo prompt = new DebugTrace.PromptInfo(
                prepared.systemPrompt(), prepared.userPrompt(), prepared.context().text(),
                prepared.context().tokenCount(), prepared.context().citations().size());
        DebugTrace.GenerationInfo generation = new DebugTrace.GenerationInfo(
                model, usage.promptTokens(), usage.completionTokens(), usage.totalTokens(),
                latencyMs, answered);
        return new DebugTrace(request, retrieval, prompt, generation);
    }

    /**
     * 取最近 maxTurns 轮、并按 maxTokens 预算裁剪（从最新消息往前保留）。
     * 历史回答里的 [1]/[2] 引用标记会被去掉，避免模型把它们当成本轮参考资料编号。
     */
    private HistoryBlock formatHistory(List<ChatHistoryMessage> history) {
        if (history == null || history.isEmpty()) {
            return new HistoryBlock("", 0);
        }
        int maxMessages = memoryOptions.maxTurns() * 2;
        List<ChatHistoryMessage> recent = history.size() > maxMessages
                ? history.subList(history.size() - maxMessages, history.size())
                : history;
        List<String> keptReversed = new ArrayList<>();
        int usedTokens = 0;
        for (int i = recent.size() - 1; i >= 0; i--) {
            ChatHistoryMessage message = recent.get(i);
            if (message == null) {
                continue;
            }
            String content = CITATION_MARKER.matcher(message.content()).replaceAll("").strip();
            if (content.isEmpty()) {
                continue;
            }
            String prefix = "user".equals(message.role()) ? "用户：" : "助手：";
            String line = prefix + content;
            int lineTokens = tokenCounter.count(line);
            if (usedTokens + lineTokens <= memoryOptions.maxTokens()) {
                keptReversed.add(line);
                usedTokens += lineTokens;
                continue;
            }
            if (keptReversed.isEmpty()) {
                int remaining = memoryOptions.maxTokens() - tokenCounter.count(prefix);
                if (remaining > 0) {
                    String truncated = tokenCounter.truncate(content, remaining);
                    if (!truncated.isBlank()) {
                        keptReversed.add(prefix + truncated.strip());
                    }
                }
            }
            break;
        }
        if (keptReversed.isEmpty()) {
            return new HistoryBlock("", 0);
        }
        Collections.reverse(keptReversed);
        return new HistoryBlock(String.join("\n", keptReversed), keptReversed.size());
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
                + "\n6. 你正在模拟群聊成员「" + personaSender.trim()
                + "」：请用该成员的第一人称口吻和群聊风格回答，但仍只能依据参考资料，"
                + "不能编造该成员没说过或资料里没有的信息。\n";
    }

    private String buildUserPrompt(String question, String contextText, String historyText) {
        StringBuilder prompt = new StringBuilder();
        if (historyText != null && !historyText.isBlank()) {
            prompt.append("【最近对话】\n")
                    .append(historyText)
                    .append("\n\n");
        }
        prompt.append("""
                【参考资料】
                %s

                【问题】
                %s

                请根据参考资料回答，并使用 [编号] 标注引用来源。
                """.formatted(contextText, question));
        return prompt.toString();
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

    private record HistoryBlock(String text, int messageCount) {
    }

    private record PreparedPrompt(
            BuiltContext context,
            String systemPrompt,
            String userPrompt,
            long startNanos,
            int historyCount,
            boolean debug,
            SearchTrace searchTrace,
            GenerationParams params,
            String question,
            String personaSender,
            List<SpeakerScope> speakerScopes) {
    }
}
