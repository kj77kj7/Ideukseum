package com.capstone.benefit.model;

import java.util.List;

/**
 * 비교표 한 행. 금액 단위는 원.
 * 혜택 금액은 공식 안내에 적힌 정부 지원금(기여금 · 매칭 · 수당 · 장려금)만 계산한다.
 */
public record Evaluation(
        String productId,
        String name,
        String provider,
        String typeLabel,
        String summary,

        long monthlyDeposit,
        int termMonths,
        long principal,          // 본인 납입 원금 합계

        long supportTotal,       // 정부 지원금 합계
        String supportDetail,    // 지원금 산정 방식 (예: 월 30만원 × 36개월)
        boolean upTo,            // 최대 금액인지 (실제 월세 · 가구원 수에 따라 줄어들 수 있음)

        List<String> otherBenefits,
        List<String> checkItems,
        List<String> notes,
        String source
) {
}
