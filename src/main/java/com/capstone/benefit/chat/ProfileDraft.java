package com.capstone.benefit.chat;

import com.capstone.benefit.model.EmploymentType;
import com.capstone.benefit.model.UserProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * 대화 중에 모으는 조건 5개. 아직 모르는 값은 null.
 * 목표 시점은 지원금 계산에 쓰이지 않으므로(가입 기간이 목표보다 길 때 알림에만 쓴다) 선택 항목이다.
 * 말하지 않으면 '시점 미정'({@link #GOAL_UNSET}개월)으로 보고 바로 계산한다.
 *
 * @param annualIncome  연소득 (만원)
 * @param monthlySaving 월 저축여력 (만원)
 * @param goalMonths    목표 시점까지 개월 수
 */
public record ProfileDraft(
        Integer age,
        Integer annualIncome,
        EmploymentType employmentType,
        Integer monthlySaving,
        Integer goalMonths
) {
    public static final ProfileDraft EMPTY = new ProfileDraft(null, null, null, null, null);

    /** 목표 시점을 정하지 않았을 때 쓰는 값 (기간 제한 없음) */
    public static final int GOAL_UNSET = 120;

    /** 새로 들은 값이 있으면 덮어쓴다 */
    public ProfileDraft merge(ProfileDraft next) {
        return new ProfileDraft(
                next.age != null ? next.age : age,
                next.annualIncome != null ? next.annualIncome : annualIncome,
                next.employmentType != null ? next.employmentType : employmentType,
                next.monthlySaving != null ? next.monthlySaving : monthlySaving,
                next.goalMonths != null ? next.goalMonths : goalMonths);
    }

    public boolean isEmpty() {
        return equals(EMPTY);
    }

    public boolean isComplete() {
        return missing().isEmpty();
    }

    public List<String> missing() {
        List<String> m = new ArrayList<>();
        if (age == null) m.add("나이");
        if (annualIncome == null) m.add("연소득");
        if (employmentType == null) m.add("고용형태");
        if (monthlySaving == null) m.add("월 저축여력");
        return m;
    }

    public List<String> known() {
        List<String> k = new ArrayList<>();
        if (age != null) k.add(age + "세");
        if (annualIncome != null) k.add(annualIncome == 0 ? "소득 없음" : "연소득 %,d만원".formatted(annualIncome));
        if (employmentType != null) k.add(employmentType.getLabel());
        if (monthlySaving != null) k.add("월 저축 %d만원".formatted(monthlySaving));
        if (goalMonths != null) k.add(goalMonths >= GOAL_UNSET ? "목표 시점 미정" : "%d개월 후 사용".formatted(goalMonths));
        return k;
    }

    public UserProfile toProfile() {
        return new UserProfile(
                Math.max(15, Math.min(70, age)),
                Math.max(0, Math.min(20000, annualIncome)),
                employmentType,
                Math.max(0, Math.min(1000, monthlySaving)),
                goalMonths == null ? GOAL_UNSET : Math.max(6, Math.min(GOAL_UNSET, goalMonths)));
    }
}
