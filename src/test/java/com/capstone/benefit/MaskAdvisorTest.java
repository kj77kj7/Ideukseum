package com.capstone.benefit;

import com.capstone.benefit.chat.advisor.MaskAdvisor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MaskAdvisorTest {

    @Test
    void 개인정보는_가리고_상담에_필요한_숫자는_남긴다() {
        String masked = MaskAdvisor.mask("""
                27살 연봉 2,800만원, 월 50만원 저축, 2026-11-25 상담
                전화 010-1234-5678, 주민 900101-1234567, 카드 1234-5678-9012-3456
                계좌 110-123-456789, 메일 kim@example.com""");

        assertThat(masked)
                .contains("27살 연봉 2,800만원, 월 50만원 저축, 2026-11-25 상담")
                .contains("010-****-****", "******-*******", "****-****-****-****", "***-***-******", "***@***")
                .doesNotContain("1234-5678", "1234567", "9012-3456", "456789", "kim@");
    }

    @Test
    void AI_응답에_섞인_개인정보를_가린다() {
        CallAdvisorChain chain = new CallAdvisorChain() {
            @Override
            public ChatClientResponse nextCall(ChatClientRequest request) {
                ChatResponse answer = new ChatResponse(List.of(new Generation(
                        new AssistantMessage("말씀하신 번호 010-9876-5432로 안내드릴게요."))));
                return new ChatClientResponse(answer, Map.of());
            }

            @Override
            public List<CallAdvisor> getCallAdvisors() {
                return List.of();
            }

            @Override
            public CallAdvisorChain copy(CallAdvisor after) {
                return this;
            }
        };

        ChatClientResponse res = new MaskAdvisor(Ordered.HIGHEST_PRECEDENCE)
                .adviseCall(ChatClientRequest.builder().prompt(new Prompt("질문")).build(), chain);

        assertThat(res.chatResponse().getResult().getOutput().getText())
                .isEqualTo("말씀하신 번호 010-****-****로 안내드릴게요.");
    }
}
