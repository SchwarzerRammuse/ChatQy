package com.chatqy.generation;

import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

import com.chatqy.retrieval.ChunkSearchService;
import com.chatqy.retrieval.RerankedChunk;

/**
 * 核心 RAG 回答服务：召回 -> rerank -> 组装上下文 -> 调 LLM 生成带引用的回答。
 *
 * <p>没有命中可用上下文时直接返回兜底文案，不调用大模型，避免无依据生成。</p>
 */
@Service
public class ChatGenerationService {

    private static final Logger log = LoggerFactory.getLogger(ChatGenerationService.class);

    public static final String NO_ANSWER_TEXT = "没有在当前语料中找到与这个问题相关的聊天记录，暂时无法回答。";

    private static final String SYSTEM_PROMPT = """
            你是 ChatQy 群聊知识库助手。请只依据用户提供的【参考资料】回答：
            1. 尽量使用资料中的原话和细节，不要编造资料里没有的信息；
            2. 在相关句子后标注引用编号，例如 [1]、[2]，编号必须与资料中的编号一致；
            3. 如果资料不足以回答，直接说明“根据当前聊天记录无法确定”；
            4. 使用自然、简洁的中文回答。
            """;

    private final ChunkSearchService searchService;
    private final PromptContextBuilder contextBuilder;
    private final ChatClient chatClient;

    public ChatGenerationService(
            ChunkSearchService searchService,
            PromptContextBuilder contextBuilder,
            ChatClient chatClient) {
        this.searchService = Objects.requireNonNull(searchService, "searchService 不能为空");
        this.contextBuilder = Objects.requireNonNull(contextBuilder, "contextBuilder 不能为空");
        this.chatClient = Objects.requireNonNull(chatClient, "chatClient 不能为空");
    }

    public ChatAnswer answer(long corpusId, String question) {
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question 不能为空");
        }
        String trimmedQuestion = question.trim();
        long startNanos = System.nanoTime();

        List<RerankedChunk> chunks = searchService.search(corpusId, trimmedQuestion);
        BuiltContext context = contextBuilder.build(chunks);
        if (context.citations().isEmpty()) {
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.info("没有可用上下文，返回兜底回答：corpusId={}，耗时 {} ms", corpusId, elapsedMs);
            return new ChatAnswer(NO_ANSWER_TEXT, List.of(), TokenUsage.ZERO, "none", elapsedMs, false);
        }

        String userPrompt = buildUserPrompt(trimmedQuestion, context.text());
        ChatResponse response;
        try {
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(userPrompt)
                    .call()
                    .chatResponse();
        } catch (RuntimeException ex) {
            throw new ChatGenerationException(
                    "大模型调用失败，corpusId=" + corpusId + "，问题长度=" + trimmedQuestion.length(), ex);
        }

        String answerText = extractAnswer(response);
        TokenUsage usage = extractUsage(response);
        String model = response.getMetadata() == null || response.getMetadata().getModel() == null
                ? "unknown"
                : response.getMetadata().getModel();
        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("RAG 回答完成：corpusId={}，引用 {} 条，promptTokens={}，completionTokens={}，耗时 {} ms",
                corpusId, context.citations().size(), usage.promptTokens(), usage.completionTokens(), elapsedMs);
        return new ChatAnswer(answerText, context.citations(), usage, model, elapsedMs, true);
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
}