package com.capstone.benefit.ai;

import com.capstone.benefit.chat.ChatContext;
import com.capstone.benefit.model.Evaluation;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.UserProfile;
import com.capstone.benefit.service.RecommendService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;


/**
 * 수업(9/16) AiServiceByChatClient.generateStreamText: system · user · options 후 .stream().content().
 * 제도 하나의 계산 결과를 쉬운 말로 풀어 준다. 숫자는 계산 엔진 결과만 넘겨 AI가 새로 계산하지 않게 한다.
 */
@Service
public class ExplainService {

    private ChatClient chatClient;

    @Autowired
    private RecommendService recommendService;

    /** openai(Groq) · anthropic(Claude) · ollama */
    @Value("${spring.ai.model.chat}")
    private String chatProvider;

    public ExplainService(ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder.build();
    }

    public Flux<String> generateStreamText(UserProfile profile, String productId, boolean inBundle) {
        Evaluation e = find(profile, productId, inBundle);
        if (e == null) {
            return Flux.just("이 조건에서는 해당 제도의 계산 결과가 없어요.");
        }
        return this.chatClient.prompt()
                .system("""
                        너의 역할은 친절한 금융 상담사야. 사용자가 받은 계산 결과를 중학생도 이해할 수 있게 한국어로 풀어서 설명해줘.
                        아래에 주어진 금액 표기(만원 단위)를 그대로 쓰고, 새로 계산하거나 단위를 바꾸거나 없는 내용을 지어내지 마.
                        지켜야 할 조건은 주어진 문장 그대로 나열하고, 조건끼리 '또는'으로 묶지 마.
                        정부 지원금이 어떻게 계산됐는지, 받으려면 어떤 조건을 지켜야 하는지 설명해.
                        은행 이자처럼 주어지지 않은 금액은 말하지 말고, 필요하면 "공식 안내에 없어 계산에 넣지 않았다"고만 말해.
                        5~7문장, 마크다운 기호 없이 평범한 문장으로 써줘.
                        """)
                .user(facts(e, profile))
                // 수업(2.0.1)은 빌더를 그대로 넘기지만 1.1.8은 build()한 옵션을 받는다
                .options(options())
                .stream()
                .content();
    }

    /** Groq(gpt-oss)는 추론 토큰까지 포함하는 maxCompletionTokens, Claude · Ollama는 공통 maxTokens를 쓴다 */
    private ChatOptions options() {
        if ("openai".equals(chatProvider)) {
            return OpenAiChatOptions.builder().temperature(0.3).maxCompletionTokens(1500).build();
        }
        return ChatOptions.builder().temperature(0.3).maxTokens(1500).build();
    }

    private Evaluation find(UserProfile profile, String productId, boolean inBundle) {
        RecommendResponse r = recommendService.recommend(profile);
        return (inBundle ? r.bundle().items() : r.evaluations()).stream()
                .filter(e -> e.productId().equals(productId))
                .findFirst()
                .orElse(null);
    }

    /** 계산 엔진이 만든 사실만 모은다. 단위 변환 실수를 막으려고 금액은 만원 단위 글로 넘긴다 */
    private static String facts(Evaluation e, UserProfile p) {
        return """
                사용자: %d세, %s, 연소득 %,d만원, 월 저축여력 %d만원, %d개월 뒤 사용 예정
                제도: %s (%s) - %s
                월 납입: %s, 기간: %d개월, 본인 납입 원금: %s
                정부 지원금 합계: %s (%s)
                금액 외 혜택: %s
                지켜야 할 조건 (모두 충족해야 함): %s
                참고: %s
                """.formatted(
                p.age(), p.employmentType().getLabel(), p.annualIncome(), p.monthlySaving(), p.goalMonths(),
                e.name(), e.typeLabel(), e.summary(),
                ChatContext.man(e.monthlyDeposit()), e.termMonths(), ChatContext.man(e.principal()),
                ChatContext.amountText(e), e.supportDetail(),
                e.otherBenefits().isEmpty() ? "없음" : String.join(", ", e.otherBenefits()),
                String.join(" / ", e.checkItems()),
                e.notes().isEmpty() ? "없음" : String.join(" / ", e.notes()));
    }
}
