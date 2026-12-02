package com.capstone.benefit.model;

import java.util.List;
import java.util.Set;

/**
 * 지원제도 · 정책금융상품을 하나의 계산 가능한 형태로 정규화한 사양.
 * 금액 단위는 원, 소득 단위는 만원(연).
 * 공식 안내에서 확인된 값만 넣는다. 확인되지 않은 값(은행 금리, 신청 소요 시간 등)은 항목 자체를 두지 않는다.
 */
public record Product(
        String id,
        String name,
        String provider,
        ProductType type,
        String summary,

        // 자격요건
        int minAge,
        int maxAge,
        int minIncome,
        int maxIncome,
        String incomeBasis,      // 소득 기준의 근거 (예: 1인 가구 기준중위소득 50%)
        int youthMaxAge,         // 청년 특례가 있으면 그 나이 상한 (없으면 0)
        int youthMaxIncome,      // 청년 특례 소득 상한
        Set<EmploymentType> allowedEmployment,
        List<String> extraConditions,

        // 적금형 사양
        int termMonths,
        long monthlyMin,
        long monthlyMax,
        List<MatchTier> matchTiers,
        List<Long> supportByYear, // 연차별 정액 지원 (희망저축계좌Ⅱ: 1년차 10만 → 2년차 20만 → 3년차 30만)

        // 현금지원형 사양
        long cashPerMonth,
        int cashMonths,

        // 금액으로 계산하지 않는 공식 혜택 (비과세 · 소득공제 · 대출 연계 등)
        List<String> otherBenefits,
        String source
) {
    public boolean isSavings() {
        return type == ProductType.POLICY_SAVINGS;
    }

    /** 나이에 따라 달라지는 소득 상한 */
    public int incomeLimit(int age) {
        return youthMaxAge > 0 && age <= youthMaxAge ? youthMaxIncome : maxIncome;
    }
}
