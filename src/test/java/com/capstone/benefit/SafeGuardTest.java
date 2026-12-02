package com.capstone.benefit;

import com.capstone.benefit.chat.ChatConfig;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.SafeGuardAdvisor;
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

class SafeGuardTest {

    final SafeGuardAdvisor advisor =
            new SafeGuardAdvisor(ChatConfig.SENSITIVE_WORDS, ChatConfig.SAFEGUARD_MESSAGE, Ordered.HIGHEST_PRECEDENCE + 1);

    /** AI 대신 "AI 답변"을 돌려주는 가짜 체인 */
    final CallAdvisorChain ai = new CallAdvisorChain() {
        @Override
        public ChatClientResponse nextCall(ChatClientRequest request) {
            return new ChatClientResponse(new ChatResponse(List.of(new Generation(new AssistantMessage("AI 답변")))), Map.of());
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

    String ask(String question) {
        ChatClientRequest request = ChatClientRequest.builder().prompt(new Prompt(question)).build();
        return advisor.adviseCall(request, ai).chatResponse().getResult().getOutput().getText();
    }

    @Test
    void 투자_대출_권유_요청은_AI를_부르지_않고_안내문으로_답한다() {
        assertThat(ask("요즘 코인 뭐 사면 좋아요?")).isEqualTo(ChatConfig.SAFEGUARD_MESSAGE);
        assertThat(ask("대출 받아서 적금 넣으면 이득일까요?")).isEqualTo(ChatConfig.SAFEGUARD_MESSAGE);
        assertThat(ask("주식 추천 좀 해주세요")).isEqualTo(ChatConfig.SAFEGUARD_MESSAGE);
    }

    @Test
    void 제도에_관한_정상_질문은_막지_않는다() {
        assertThat(ask("청약통장 당첨되면 대출도 받을 수 있어요?")).isEqualTo("AI 답변");
        assertThat(ask("청년미래적금 중도해지하면 어떻게 돼요?")).isEqualTo("AI 답변");
    }
}
