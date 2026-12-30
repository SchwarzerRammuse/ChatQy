package com.chatqy.retrieval;

import java.util.List;

/** 关键词/全文召回接口，与 dense 向量召回并列，供混合检索融合使用。 */
public interface KeywordRetriever {

    /**
     * @param speakerScopes null 表示全库；非 null 时只允许命中这些 (corpus_id, speaker) 组合，空列表表示无结果
     * @param speakers      兼容旧调用：speakerScopes 为 null 时按发言人昵称过滤
     */
    List<RetrievedChunk> search(
            String query,
            int topK,
            List<SpeakerScope> speakerScopes,
            List<String> speakers);
}