package com.capstone.benefit.chat.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.SystemPromptTemplate;
import org.springframework.core.io.Resource;

import java.util.Map;
import java.util.function.Supplier;

/**
 * 수업(11/04) MaxCharLengthAdvisor처럼 요청 context에서 값을 꺼내 프롬프트를 고친 뒤 다음 단계로 넘긴다.
 * 서버가 확인한 대화 상황(모은 조건 · 계산 결과, context의 {@link #STATE})과 제도 목록을
 * 수업(9/23) SystemPromptTemplate으로 시스템 프롬프트에 넣는다.
 * 안내문 검색은 QuestionAnswerAdvisor(수업 11/18)가 맡는다.
 */
public class BenefitContextAdvisor implements CallAdvisor {

    public static final String STATE = "benefit.state";

    private final SystemPromptTemplate systemTemplate;
    private final Supplier<String> catalog;
    private final int order;

    public BenefitContextAdvisor(Resource systemPrompt, Supplier<String> catalog, int order) {
        this.systemTemplate = new SystemPromptTemplate(systemPrompt);
        this.catalog = catalog;
        this.order = order;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        String state = String.valueOf(request.context().getOrDefault(STATE, "알려진 사용자 정보 없음"));
        String system = systemTemplate.render(Map.of("catalog", catalog.get(), "state", state));
        Prompt updatedPrompt = request.prompt().augmentSystemMessage(system);
        ChatClientRequest updatedRequest = request.mutate().prompt(updatedPrompt).build();
        return chain.nextCall(updatedRequest);
    }

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }

    @Override
    public int getOrder() {
        return this.order;
    }
}
