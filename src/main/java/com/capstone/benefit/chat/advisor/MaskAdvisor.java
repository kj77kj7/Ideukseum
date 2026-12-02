package com.capstone.benefit.chat.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;

/**
 * 수업(11/11) MaskAdvisor: AI 응답에 섞인 개인정보를 가린다.
 * <p>
 * 금융 상담이라 수업 규칙(전화 · 주민 · 이메일)에 카드 · 계좌번호를 더했다.
 * 같은 규칙({@link #mask})을 ChatController에서 사용자 입력에도 적용해,
 * 개인정보가 외부 AI와 대화 기록으로 넘어가지 않게 한다.
 */
public class MaskAdvisor implements CallAdvisor {

    private int order;

    public MaskAdvisor(int order) {
        this.order = order;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        ChatClientResponse res = chain.nextCall(request);
        String answer = res.chatResponse().getResult().getOutput().getText();
        String m = mask(answer == null ? "" : answer);
        ChatResponse r = new ChatResponse(
                List.of(new Generation(new AssistantMessage(m))));
        return new ChatClientResponse(r, res.context());
    }

    public static String mask(String text) {
        return text
                .replaceAll("\\d{4}[-\u2010-\u2015\u00A0\s]?\\d{4}[-\u2010-\u2015\u00A0\s]?\\d{4}[-\u2010-\u2015\u00A0\s]?\\d{4}", "****-****-****-****") // 카드
                .replaceAll("01\\d[-\u2010-\u2015\u00A0\s]?\\d{3,4}[-\u2010-\u2015\u00A0\s]?\\d{4}", "010-****-****") // 전화
                .replaceAll("\\d{6}[-\u2010-\u2015\u00A0\s]?\\d{7}", "******-*******") // 주민
                .replaceAll("\\d{3,6}-\\d{2,6}-\\d{4,8}(-\\d{1,3})?", "***-***-******") // 계좌
                .replaceAll("[\\w.]+@[\\w.]+", "***@***"); // 이메일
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
