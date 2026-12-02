package com.capstone.benefit.chat;

import com.capstone.benefit.chat.advisor.BenefitContextAdvisor;
import com.capstone.benefit.chat.advisor.MaskAdvisor;
import com.capstone.benefit.chat.tool.BenefitTools;
import com.capstone.benefit.chat.tool.DateTimeTools;
import com.capstone.benefit.faq.FaqService;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.UserProfile;
import com.capstone.benefit.rag.RagService;
import com.capstone.benefit.rag.Source;
import com.capstone.benefit.service.RecommendService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    private final ChatClient chatClient;
    private final ChatMemory chatMemory;
    private final ConversationStore store;
    private final SlotExtractor extractor;
    private final LlmSlotExtractor llmExtractor;
    private final RecommendService recommendService;
    private final ChatContext context;
    private final RagService ragService;
    private final ObjectProvider<FaqService> faqProvider;
    private final DateTimeTools dateTimeTools;
    private final BenefitTools benefitTools;
    private final String chatProvider;
    private final String groqModel;
    private final String claudeModel;
    private final String ollamaUrl;
    private final String ollamaChatModel;
    private final String embeddingModel;

    public ChatController(ChatClient chatClient,
                          ChatMemory chatMemory,
                          ConversationStore store,
                          SlotExtractor extractor,
                          LlmSlotExtractor llmExtractor,
                          RecommendService recommendService,
                          ChatContext context,
                          RagService ragService,
                          ObjectProvider<FaqService> faqProvider,
                          DateTimeTools dateTimeTools,
                          BenefitTools benefitTools,
                          @Value("${spring.ai.model.chat}") String chatProvider,
                          @Value("${spring.ai.openai.chat.options.model}") String groqModel,
                          @Value("${spring.ai.anthropic.chat.options.model:}") String claudeModel,
                          @Value("${spring.ai.ollama.base-url}") String ollamaUrl,
                          @Value("${spring.ai.ollama.chat.options.model}") String ollamaChatModel,
                          @Value("${spring.ai.ollama.embedding.options.model}") String embeddingModel) {
        this.chatClient = chatClient;
        this.chatMemory = chatMemory;
        this.store = store;
        this.extractor = extractor;
        this.llmExtractor = llmExtractor;
        this.recommendService = recommendService;
        this.context = context;
        this.ragService = ragService;
        this.faqProvider = faqProvider;
        this.dateTimeTools = dateTimeTools;
        this.benefitTools = benefitTools;
        this.chatProvider = chatProvider;
        this.groqModel = groqModel;
        this.claudeModel = claudeModel;
        this.ollamaUrl = ollamaUrl;
        this.ollamaChatModel = ollamaChatModel;
        this.embeddingModel = embeddingModel;
    }

    /** "연봉이 오르면?"처럼 조건을 가정해 묻는 표현. 저장된 조건은 바꾸지 않고 Tool Calling으로 답한다 */
    private static final Pattern WHAT_IF = Pattern.compile("만약|라면|(오르|내리|늘리|줄이|바꾸|되|넣으)면");

    public record ChatRequest(@NotBlank @Size(max = 64) String conversationId,
                              @NotBlank @Size(max = 2000) String message) {
    }

    /**
     * 스트리밍 이벤트. type은 masked(가린 입력 문장) · notice(안내) · draft(모은 조건) · result(비교표) · sources(답변 근거)
     * · token(답변 조각) · done · error 중 하나.
     */
    public record ChatEvent(String type, String text, RecommendResponse result, ProfileDraft draft, List<Source> sources) {
        static ChatEvent masked(String text) { return new ChatEvent("masked", text, null, null, null); }
        static ChatEvent notice(String text) { return new ChatEvent("notice", text, null, null, null); }
        static ChatEvent draft(ProfileDraft d) { return new ChatEvent("draft", null, null, d, null); }
        static ChatEvent result(RecommendResponse r) { return new ChatEvent("result", null, r, null, null); }
        static ChatEvent sources(List<Source> s) { return new ChatEvent("sources", null, null, null, s); }
        static ChatEvent token(String text) { return new ChatEvent("token", text, null, null, null); }
        static ChatEvent done() { return new ChatEvent("done", null, null, null, null); }
        static ChatEvent error(String msg) { return new ChatEvent("error", msg, null, null, null); }
    }

    /**
     * 1. 조건 추출: 정규식 → 놓친 항목만 LLM 구조화 출력으로 보강 (근거 구절 검증)
     * 2. 나이 · 연소득 · 고용형태 · 월 저축여력이 모였고 이전 계산과 다르면 계산 엔진이 바로 계산 (쓸 시점은 선택)
     * 3. 금액은 계산 엔진 결과만 쓴다. 계산 결과나 빠진 조건 안내도 사용자가 바란 것에 맞춰 ChatClient가 답하고,
     *    AI 호출이 실패하면 서버가 만든 요약 문장으로 대신한다.
     *    중복 가입 · 제외 이유 · 자주 묻는 질문처럼 정답이 정해진 답변은 서버가 문장을 만든다.
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<ChatEvent>> stream(@Valid @RequestBody ChatRequest req) {
        String id = req.conversationId();
        // 수업 MaskAdvisor의 규칙을 입력에도 적용해, 대화 기록과 외부 AI로는 가린 문장만 보낸다
        String message = MaskAdvisor.mask(req.message());

        RecommendResponse previous = store.findResult(id).orElse(null);
        // 계산 결과가 있는 상태의 가정 질문은 조건을 덮어쓰지 않는다 (수업 11/25 Tool Calling으로 가정 계산)
        boolean whatIf = previous != null && WHAT_IF.matcher(message).find();

        ProfileDraft byRule = whatIf ? ProfileDraft.EMPTY : extractor.extract(message);
        ProfileDraft extracted = whatIf ? byRule
                : llmExtractor.extract(message, store.peekDraft(id).merge(byRule)).merge(byRule);
        ProfileDraft draft = store.mergeDraft(id, extracted);

        RecommendResponse fresh = null;
        if (draft.isComplete()) {
            UserProfile profile = draft.toProfile();
            if (previous == null || !previous.profile().equals(profile)) {
                fresh = recommendService.recommend(profile);
                store.saveResult(id, fresh);
                log.info("[chat] 계산 {}", profile);
            }
        }

        List<ChatEvent> head = new ArrayList<>();
        if (!message.equals(req.message())) {
            // 화면의 내 말풍선도 실제로 처리된(가린) 문장으로 바꿔 보여 준다
            head.add(ChatEvent.masked(message));
            head.add(ChatEvent.notice("개인정보로 보이는 값은 위처럼 가린 뒤 처리했어요. 상담에는 필요하지 않으니 입력하지 않으셔도 돼요."));
        }
        head.add(ChatEvent.draft(draft));
        if (fresh != null) {
            head.add(ChatEvent.result(fresh));
        }

        RecommendResponse current = store.findResult(id).orElse(null);
        String factual = context.productReply(message, current);
        Flux<ChatEvent> answer;
        String intent;
        List<String> topics = store.topicProducts(id, context.mentionedProductIds(message));
        if (whatIf) {
            answer = llm(id, message, context.state(draft, current, message), topics, null);
        } else if (fresh != null) {
            // 새로 계산했으면 숫자는 계산 엔진 결과로 주고, 사용자가 바란 기준에 맞춰 답하는 것은 AI가 한다
            answer = llm(id, message, context.state(draft, fresh, previous, message, true), topics,
                    context.resultReply(fresh, previous));
        } else if (!extracted.isEmpty() && !draft.isComplete()) {
            // 조건이 덜 모였어도 질문에 답할 수 있는 부분은 AI가 먼저 답하고 빠진 조건을 묻는다
            answer = llm(id, message, context.state(draft, current, message), topics,
                    context.missingReply(draft));
        } else if (factual != null) {
            answer = scripted(id, message, factual);
        } else if ((intent = findIntent(message)) != null) {
            answer = scripted(id, message, context.intentReply(intent));
        } else {
            answer = llm(id, message, context.state(draft, current, message), topics, null);
        }

        return Flux.fromIterable(head)
                .concatWith(answer)
                .concatWith(Flux.just(ChatEvent.done()))
                .map(ev -> ServerSentEvent.builder(ev).build());
    }

    /**
     * 자주 묻는 질문인지 본다. DB가 있으면 수업 10/28 방식(임베딩 + pgvector 거리)으로,
     * 없으면(memory 프로필) 키워드 규칙으로 의도를 고른다.
     */
    private String findIntent(String message) {
        FaqService faq = faqProvider.getIfAvailable();
        return faq != null ? faq.findIntent(message) : context.intentByKeyword(message);
    }

    /**
     * 자유 질문. 수업처럼 call()로 한 번에 받는다 (MaskAdvisor가 완성된 응답을 가리기 위해).
     * 안내문은 QuestionAnswerAdvisor가 찾아 붙이고, 찾은 문서는 응답 context로 돌려준다.
     *
     * @param fallback AI 호출이 실패했을 때 대신 보낼 서버 문장 (없으면 오류 안내)
     */
    private Flux<ChatEvent> llm(String id, String message, String state, List<String> productIds, String fallback) {
        return Mono.fromCallable(() -> chatClient.prompt()
                        .user(message)
                        // 수업 11/25 Tool Calling: 날짜 확인 · 가정 계산은 AI가 자바 메서드를 불러서 한다
                        .tools(dateTimeTools, benefitTools)
                        .toolContext(Map.of(BenefitTools.CONVERSATION_ID, id))
                        .advisors(a -> {
                            a.param(ChatMemory.CONVERSATION_ID, id);
                            a.param(BenefitContextAdvisor.STATE, state);
                            if (!productIds.isEmpty()) {
                                // 이야기 중인 제도 안내문과 계산 방법 안내문만 찾게 한다 (수업 10/07 filterExpression)
                                a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, "productId in [%s,'guide']".formatted(
                                        productIds.stream().map(p -> "'" + p + "'").collect(Collectors.joining(","))));
                            }
                        })
                        .call()
                        .chatClientResponse())
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(response -> {
                    @SuppressWarnings("unchecked")
                    List<Document> docs = (List<Document>) response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
                    Flux<ChatEvent> head = docs == null || docs.isEmpty()
                            ? Flux.empty()
                            : Flux.just(ChatEvent.sources(docs.stream().map(Source::from).toList()));
                    String answer = response.chatResponse().getResult().getOutput().getText();
                    return head.concatWith(typing(answer == null ? "" : answer));
                })
                .onErrorResume(e -> {
                    log.warn("chat failed: {}", e.toString());
                    return fallback != null ? scripted(id, message, fallback) : Flux.just(ChatEvent.error(friendly(e)));
                });
    }

    /** 완성된 답을 화면에는 몇 글자씩 흘려 보낸다 */
    private static Flux<ChatEvent> typing(String reply) {
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < reply.length(); i += 4) {
            chunks.add(reply.substring(i, Math.min(reply.length(), i + 4)));
        }
        return Flux.fromIterable(chunks).delayElements(Duration.ofMillis(12)).map(ChatEvent::token);
    }

    /** 서버가 만든 답변. LLM을 거치지 않지만 이후 대화를 위해 메모리에는 남긴다 */
    private Flux<ChatEvent> scripted(String id, String message, String reply) {
        chatMemory.add(id, List.of(new UserMessage(message), new AssistantMessage(reply)));
        return typing(reply);
    }

    @GetMapping("/chat/{id}/result")
    public ResponseEntity<RecommendResponse> result(@PathVariable String id) {
        return store.findResult(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.noContent().build());
    }

    @DeleteMapping("/chat/{id}")
    public ResponseEntity<Void> reset(@PathVariable String id) {
        chatMemory.clear(id);
        store.clear(id);
        return ResponseEntity.noContent().build();
    }

    /** 채팅 모델 · 임베딩 모델 · 안내문 검색 상태 */
    @GetMapping("/ai/status")
    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        boolean groq = "openai".equals(chatProvider);
        boolean claude = "anthropic".equals(chatProvider);
        body.put("provider", groq ? "Groq" : claude ? "Claude" : "Ollama");
        body.put("model", groq ? groqModel : claude ? claudeModel : ollamaChatModel);

        List<String> installed = List.of();
        boolean ollamaUp = false;
        try {
            Map<?, ?> tags = RestClient.create(ollamaUrl).get().uri("/api/tags").retrieve().body(Map.class);
            installed = tags == null ? List.of()
                    : ((List<?>) tags.get("models")).stream().map(m -> String.valueOf(((Map<?, ?>) m).get("name"))).toList();
            ollamaUp = true;
        } catch (Exception ignored) {
            // Ollama가 꺼져 있으면 임베딩과 로컬 채팅을 쓸 수 없다
        }
        body.put("ollamaConnected", ollamaUp);
        body.put("embeddingModel", embeddingModel);
        body.put("baseUrl", ollamaUrl);
        // Groq · Claude는 키만 있으면 되므로 연결 확인 없이 준비된 것으로 본다
        body.put("connected", groq || claude || ollamaUp);
        body.put("modelReady", groq || claude || installed.stream().anyMatch(n -> n.startsWith(ollamaChatModel)));

        body.put("faq", faqProvider.getIfAvailable() != null ? "DB 의미 매칭" : "키워드 규칙 (DB 없음)");
        body.put("rag", Map.of("ready", ragService.isReady(), "documents", ragService.loadedChunks(), "message", ragService.statusMessage()));
        return body;
    }

    private String friendly(Throwable e) {
        StringBuilder all = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            all.append(t.getMessage()).append(' ');
        }
        String msg = all.toString().toLowerCase();
        String ai = "anthropic".equals(chatProvider) ? "Claude" : "Groq";
        if (msg.contains("401") || msg.contains("invalid api key") || msg.contains("invalid x-api-key")) {
            return ai + " API 키가 유효하지 않아요. application-secret.properties의 키를 확인해 주세요.";
        }
        if (msg.contains("429") || msg.contains("rate limit")) {
            return ai + " 사용량 한도에 걸렸어요. 잠시 후 다시 시도해 주세요.";
        }
        if (msg.contains("connection refused") || msg.contains("connect")) {
            return "AI 서버에 연결할 수 없어요. 인터넷 연결(" + ai + ") 또는 Ollama 실행 여부를 확인해 주세요.";
        }
        return "답변을 만드는 중에 문제가 생겼어요. 잠시 후 다시 시도해 주세요.";
    }
}
