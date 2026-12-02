package com.capstone.benefit.model;

/**
 * 소득 구간별 정부기여금 규칙. 연소득(만원)이 maxIncome 이하이면 적용된다.
 * 월 기여금 = min(월 납입액 x matchRate, monthlyCap)
 */
public record MatchTier(int maxIncome, double matchRate, long monthlyCap) {
}
