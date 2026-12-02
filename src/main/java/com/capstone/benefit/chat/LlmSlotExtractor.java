package com.capstone.benefit.chat;

import com.capstone.benefit.model.EmploymentType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 정규식이 놓친 조건을 LLM 구조화 출력(.entity)으로 보강한다.
 * <p>
 * "이천팔백", "20대 후반", "내후년에 결혼해요"처럼 규칙으로 잡기 어려운 표현을 처리한다.
 * LLM이 값을 지어내지 못하도록 값마다 근거가 된 원문 구절(evidence)을 함께 받고,
 * 그 구절이 실제 메시지에 없으면 값을 버린다.
 */
@Component
public class LlmSlotExtractor {

    private static final Logger log = LoggerFactory.getLogger(LlmSlotExtractor.class);

    /** 조건이 들어 있을 법한 메시지인지. 아니면 LLM을 부르지 않아 응답이 느려지지 않는다 */
    private static final Pattern HAS_INFO = Pattern.compile(
            "\\d|[일이삼사오육칠팔구십]+\\s*(?:살|세)|스물|서른|마흔|대\\s*(?:초|중|후)반|연봉|소득|월급|수입|저축|모으|모을|모아|저금|"
                    + "직장|회사|정규직|계약직|프리랜서|사업자|자영업|학생|구직|취준|백수|무직|내년|내후년|결혼|이사|목돈");

    /** LLM이 돌려주는 형식. 모르는 값은 null, 근거는 원문 그대로 */
    public record Extracted(
            Integer age, String ageEvidence,
            Integer annualIncomeManwon, String incomeEvidence,
            String employmentType, String employmentEvidence,
            Integer monthlySavingManwon, String savingEvidence,
            Integer goalMonths, String goalEvidence
    ) {
    }

    /** 수업(9/23) promptTemplate4처럼 시스템 지시문을 문자열로 둔다. 변수가 없으므로 예시 JSON의 중괄호를 그대로 쓸 수 있다 */
    private static final String SYSTEM_TEXT = """
            사용자 문장에서 금융 상담 조건을 추출한다. 문장에 직접 나온 값만 채우고, 나오지 않은 값은 반드시 null로 둔다.
            각 값의 evidence에는 그 값의 근거가 된 사용자 문장의 일부를 글자 그대로 복사한다.

            - age: 만 나이(정수). "20대 후반"이면 28, "30대 초반"이면 31
            - annualIncomeManwon: 연소득(만원). "연봉 이천팔백"→2800, "월급 250"→3000, "소득 없음"→0
            - employmentType: REGULAR, CONTRACT, FREELANCE, JOB_SEEKER, STUDENT 중 하나
            - monthlySavingManwon: 한 달 저축 가능 금액(만원)
            - goalMonths: 모은 돈을 쓸 때까지 개월 수. "내년"→12, "내후년"→24, "3년 뒤 결혼"→36, "아직 모름"→120

            예시) 문장: 스물아홉 직장인인데 내후년에 결혼해요
            {"age":29,"ageEvidence":"스물아홉","annualIncomeManwon":null,"incomeEvidence":null,"employmentType":"REGULAR","employmentEvidence":"직장인","monthlySavingManwon":null,"savingEvidence":null,"goalMonths":24,"goalEvidence":"내후년에 결혼"}
            """;

    private final ChatClient chatClient;

    /** 대화용 Advisor 없이 추출만 하는 별도 ChatClient. 정답이 정해진 작업이라 temperature 0 */
    public LlmSlotExtractor(ChatClient.Builder builder) {
        this.chatClient = builder
                .defaultOptions(ChatOptions.builder().temperature(0.0).build())
                .build();
    }

    /**
     * @param missingBefore 정규식으로 채우지 못한 항목이 있을 때만 의미가 있다
     * @return 근거가 확인된 값만 채운 결과. 부를 필요가 없거나 실패하면 빈 값
     */
    public ProfileDraft extract(String message, ProfileDraft regexResult) {
        if (!HAS_INFO.matcher(message).find() || regexResult.isComplete()) {
            return ProfileDraft.EMPTY;
        }
        long start = System.currentTimeMillis();
        try {
            // 수업(9/30) beanOutput2: .entity(클래스)로 JSON 응답을 바로 객체로 받는다
            Extracted x = chatClient.prompt()
                    .system(SYSTEM_TEXT)
                    .user("문장: %s".formatted(message))
                    .call()
                    .entity(Extracted.class);
            if (x == null) {
                return ProfileDraft.EMPTY;
            }
            ProfileDraft result = new ProfileDraft(
                    verified(message, x.age(), x.ageEvidence(), 15, 80),
                    verified(message, x.annualIncomeManwon(), x.incomeEvidence(), 0, 20000),
                    verifiedEmployment(message, x.employmentType(), x.employmentEvidence()),
                    verified(message, x.monthlySavingManwon(), x.savingEvidence(), 0, 1000),
                    verified(message, x.goalMonths(), x.goalEvidence(), 1, 120));
            log.info("[extract] LLM 보강 {} ({}ms) ← {}", result, System.currentTimeMillis() - start, x);
            return result;
        } catch (Exception e) {
            log.warn("[extract] LLM 추출 실패, 정규식 결과만 사용: {}", e.toString());
            return ProfileDraft.EMPTY;
        }
    }

    private static Integer verified(String message, Integer value, String evidence, int min, int max) {
        if (value == null || value < min || value > max || !appears(message, evidence)) {
            return null;
        }
        return value;
    }

    private static EmploymentType verifiedEmployment(String message, String value, String evidence) {
        if (value == null || !appears(message, evidence)) {
            return null;
        }
        try {
            return EmploymentType.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 공백 차이는 무시하고 근거 구절이 원문에 있는지 본다 */
    private static boolean appears(String message, String evidence) {
        if (evidence == null || evidence.isBlank()) {
            return false;
        }
        return message.replace(" ", "").contains(evidence.replace(" ", ""));
    }
}
