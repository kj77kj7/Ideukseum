package com.capstone.benefit.chat.tool;

import com.capstone.benefit.chat.ChatContext;
import com.capstone.benefit.chat.ConversationStore;
import com.capstone.benefit.model.EmploymentType;
import com.capstone.benefit.model.Evaluation;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.UserProfile;
import com.capstone.benefit.service.RecommendService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 수업(11/25) DateTimeTools처럼 @Tool로 계산 엔진을 AI에게 도구로 준다.
 * "연봉이 오르면?" 같은 가정 질문에서 AI가 이 메서드를 부르고, 숫자는 계산 엔진이 만든다.
 * 어느 대화의 조건인지는 ChatClient.toolContext로 받은 대화 id로 찾는다.
 */
@Component
public class BenefitTools {

    private static final Logger log = LoggerFactory.getLogger(BenefitTools.class);

    /** ChatClient.toolContext로 넘기는 대화 id 키 */
    public static final String CONVERSATION_ID = "conversationId";

    @Autowired
    private ConversationStore store;

    @Autowired
    private RecommendService recommendService;

    @Tool(description = """
            사용자의 현재 조건에서 일부 값만 바꿨을 때 받을 수 있는 정부 지원금을 다시 계산합니다.
            "연봉이 3500만원이면?", "월 50만원씩 넣으면?" 같은 가정 질문에 사용합니다.
            바꿀 값만 넣고 나머지는 비워 둡니다. 실제 저장된 조건은 바뀌지 않습니다.""")
    public String simulateBenefit(
            @ToolParam(description = "나이(세)", required = false) Integer age,
            @ToolParam(description = "바꾼 뒤의 연소득(만원). '500만원 더 오르면'처럼 차이로 말하면 현재 연소득에 더하거나 뺀 값을 넣는다",
                    required = false) Integer annualIncome,
            @ToolParam(description = "고용형태: REGULAR(정규직) CONTRACT(계약직) FREELANCE(프리랜서) JOB_SEEKER(구직자) STUDENT(학생)",
                    required = false) EmploymentType employmentType,
            @ToolParam(description = "바꾼 뒤의 월 저축여력(만원). '10만원 더 넣으면'처럼 차이로 말하면 현재 값에 더하거나 뺀 값을 넣는다",
                    required = false) Integer monthlySaving,
            @ToolParam(description = "목표 시점(개월)", required = false) Integer goalMonths,
            ToolContext toolContext) {
        String conversationId = String.valueOf(toolContext.getContext().get(CONVERSATION_ID));
        RecommendResponse before = store.findResult(conversationId).orElse(null);
        if (before == null) {
            return "아직 계산한 조건이 없어 가정 계산을 할 수 없습니다. 나이, 연소득, 고용형태, 월 저축여력을 먼저 알려 달라고 안내하세요. 모은 돈을 쓸 시점은 몰라도 됩니다.";
        }
        UserProfile p = before.profile();
        UserProfile changed = new UserProfile(
                age != null ? age : p.age(),
                annualIncome != null ? annualIncome : p.annualIncome(),
                employmentType != null ? employmentType : p.employmentType(),
                monthlySaving != null ? monthlySaving : p.monthlySaving(),
                goalMonths != null ? goalMonths : p.goalMonths());
        RecommendResponse after = recommendService.recommend(changed);
        log.info("[tool] simulateBenefit {} → {}", p, changed);

        List<String> lines = new ArrayList<>();
        lines.add("바뀐 조건: " + describe(p, changed));
        lines.add("추천 조합 정부 지원금 합계: 지금 " + ChatContext.man(before.bundle().totalSupport())
                + " → 가정 " + ChatContext.man(after.bundle().totalSupport())
                + " (차이 " + signed(after.bundle().totalSupport() - before.bundle().totalSupport()) + ")");
        lines.add("가정했을 때 추천 조합: " + names(after.bundle().items()));
        after.evaluations().stream().filter(e -> e.supportTotal() > 0).limit(3).forEach(e -> lines.add(
                "- " + e.name() + " 정부 지원금 " + ChatContext.amountText(e) + " (" + e.supportDetail() + ")"));
        if (!after.exclusions().isEmpty()) {
            lines.add("가정했을 때 자격 미달: " + after.exclusions().stream()
                    .map(x -> x.name() + "(" + String.join(", ", x.reasons()) + ")")
                    .collect(Collectors.joining(", ")));
        }
        lines.add("이 값은 가정 계산이며 저장된 조건은 그대로입니다.");
        return String.join("\n", lines);
    }

    private static String signed(long won) {
        return (won > 0 ? "+" : won < 0 ? "-" : "") + ChatContext.man(Math.abs(won));
    }

    private static String names(List<Evaluation> items) {
        return items.isEmpty() ? "없음" : items.stream().map(Evaluation::name).collect(Collectors.joining(", "));
    }

    private static String describe(UserProfile a, UserProfile b) {
        List<String> diff = new ArrayList<>();
        if (!a.age().equals(b.age())) diff.add("나이 " + a.age() + "세 → " + b.age() + "세");
        if (!a.annualIncome().equals(b.annualIncome())) diff.add("연소득 " + a.annualIncome() + "만원 → " + b.annualIncome() + "만원");
        if (a.employmentType() != b.employmentType()) diff.add("고용형태 " + a.employmentType().getLabel() + " → " + b.employmentType().getLabel());
        if (!a.monthlySaving().equals(b.monthlySaving())) diff.add("월 저축 " + a.monthlySaving() + "만원 → " + b.monthlySaving() + "만원");
        if (!a.goalMonths().equals(b.goalMonths())) diff.add("목표 " + a.goalMonths() + "개월 → " + b.goalMonths() + "개월");
        return diff.isEmpty() ? "없음" : String.join(", ", diff);
    }
}
