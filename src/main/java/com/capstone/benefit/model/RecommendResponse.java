package com.capstone.benefit.model;

import java.util.List;

public record RecommendResponse(
        UserProfile profile,
        int reviewedCount,
        List<Evaluation> evaluations,
        List<Exclusion> exclusions,
        Bundle bundle,
        double marketRate,       // 참고: 금융상품한눈에 12개월 은행 적금 기본금리 평균 (계산에는 쓰지 않음)
        String computedAt
) {
    /** 저축여력 안에서 정부 지원금이 큰 순서로 담은 추천 조합 */
    public record Bundle(List<Evaluation> items, long totalSupport, long monthlyDepositUsed, long monthlySavingBudget) {
    }
}
