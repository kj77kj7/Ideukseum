package com.capstone.benefit.chat;

import com.capstone.benefit.chat.advisor.BenefitContextAdvisor;
import com.capstone.benefit.chat.advisor.MaskAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.SafeGuardAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.io.Resource;

import java.util.List;

@Configuration
public class ChatConfig {

    /**
     * 수업(11/04) SafeGuardAdvisor의 금칙어. 이득셈은 투자 · 대출 상품을 추천하지 않는다.
     * SafeGuard는 단순 포함 여부로 막으므로 "대출"처럼 정상 질문(청약 연계 대출)에도 나오는 단어 대신
     * 권유를 바라는 표현으로 고른다.
     */
    public static final List<String> SENSITIVE_WORDS = List.of(
            "코인", "비트코인", "주식 추천", "종목 추천", "투자 추천", "어디에 투자",
            "대출 추천", "대출받아서", "대출 받아서", "빚내서", "빚 내서");

    public static final String SAFEGUARD_MESSAGE =
            "이득셈은 정부 지원제도와 정책금융상품으로 받을 수 있는 지원금만 계산해요. "
                    + "주식 · 코인 같은 투자 상품이나 대출은 추천하지 않아요. "
                    + "궁금한 제도나 조건을 알려 주시면 계산해 드릴게요.";

    /** 대화별 최근 20개 메시지를 기억한다. 서버를 재시작하면 사라진다. */
    @Bean
    public ChatMemory chatMemory() {
        return MessageWindowChatMemory.builder().maxMessages(20).build();
    }

    /**
     * 자유 질문에 답하는 ChatClient. Advisor는 order 순서대로 요청을 처리하고, 응답은 거꾸로 돌아온다.
     * <ol>
     *     <li>MaskAdvisor — 수업 11/11. 마지막에 돌아오는 AI 응답의 개인정보를 가린다</li>
     *     <li>SafeGuardAdvisor — 수업 11/04. 투자 · 대출 권유 요청이면 AI를 부르지 않고 안내문으로 답한다.
     *     프롬프트 전체에서 금칙어를 찾으므로 시스템 프롬프트 · 안내문 · 이전 대화가 붙기 전에 실행한다</li>
     *     <li>BenefitContextAdvisor — 수업 11/04 방식. 대화 상황과 제도 목록을 시스템 프롬프트에 넣는다</li>
     *     <li>MessageChatMemoryAdvisor — 수업 11/11. 이전 대화를 붙인다</li>
     *     <li>QuestionAnswerAdvisor — 수업 11/18. 질문과 가까운 안내문을 찾아 사용자 메시지에 붙인다.
     *     대화 기억 다음에 실행해야 기억에는 안내문이 붙지 않은 원래 질문이 저장된다</li>
     * </ol>
     */
    @Bean
    public ChatClient chatClient(ChatClient.Builder builder,
                                 ChatMemory chatMemory,
                                 VectorStore vectorStore,
                                 ChatContext context,
                                 @Value("classpath:prompts/system.md") Resource systemPrompt,
                                 @Value("classpath:prompts/rag.st") Resource ragPrompt,
                                 @Value("${benefit.rag.top-k}") int topK,
                                 @Value("${benefit.rag.similarity-threshold}") double similarityThreshold) {
        QuestionAnswerAdvisor rag = QuestionAnswerAdvisor.builder(vectorStore)
                .searchRequest(SearchRequest.builder()
                        .topK(topK)
                        .similarityThreshold(similarityThreshold)
                        .build())
                .promptTemplate(new PromptTemplate(ragPrompt))
                .order(Advisor.DEFAULT_CHAT_MEMORY_PRECEDENCE_ORDER + 1)
                .build();

        return builder
                .defaultAdvisors(
                        new MaskAdvisor(Ordered.HIGHEST_PRECEDENCE),
                        new SafeGuardAdvisor(SENSITIVE_WORDS, SAFEGUARD_MESSAGE, Ordered.HIGHEST_PRECEDENCE + 1),
                        new BenefitContextAdvisor(systemPrompt, context::catalogSummary, Ordered.HIGHEST_PRECEDENCE + 10),
                        MessageChatMemoryAdvisor.builder(chatMemory).build(),
                        rag)
                .build();
    }
}
