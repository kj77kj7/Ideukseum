package com.capstone.benefit.chat;

import com.capstone.benefit.model.RecommendResponse;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 대화별로 모은 조건과 마지막 계산 결과를 보관한다. 서버를 재시작하면 사라진다.
 */
@Component
public class ConversationStore {

    private final Map<String, ProfileDraft> drafts = new ConcurrentHashMap<>();
    private final Map<String, RecommendResponse> results = new ConcurrentHashMap<>();
    private final Map<String, List<String>> lastProducts = new ConcurrentHashMap<>();

    /** 이번 메시지에서 뽑은 조건을 지금까지의 조건에 합친다 */
    public ProfileDraft mergeDraft(String conversationId, ProfileDraft extracted) {
        return drafts.merge(conversationId, extracted, ProfileDraft::merge);
    }

    /** 지금까지 모은 조건 (저장하지 않고 보기만) */
    public ProfileDraft peekDraft(String conversationId) {
        return drafts.getOrDefault(conversationId, ProfileDraft.EMPTY);
    }

    public void saveResult(String conversationId, RecommendResponse result) {
        results.put(conversationId, result);
    }

    public Optional<RecommendResponse> findResult(String conversationId) {
        return Optional.ofNullable(results.get(conversationId));
    }

    /**
     * 이번 질문에 나온 제도를 기억하고, 나온 제도가 없으면 직전에 이야기하던 제도를 돌려준다.
     * "그럼 신청은 어디서 해요?"처럼 제도 이름 없이 이어지는 질문도 같은 제도 안내문에서 찾게 하려는 것.
     */
    public List<String> topicProducts(String conversationId, List<String> mentioned) {
        if (!mentioned.isEmpty()) {
            lastProducts.put(conversationId, mentioned);
            return mentioned;
        }
        return lastProducts.getOrDefault(conversationId, List.of());
    }

    public void clear(String conversationId) {
        drafts.remove(conversationId);
        results.remove(conversationId);
        lastProducts.remove(conversationId);
    }
}
