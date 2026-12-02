package com.capstone.benefit.service;

import com.capstone.benefit.model.Evaluation;
import com.capstone.benefit.model.MatchTier;
import com.capstone.benefit.model.Product;
import com.capstone.benefit.model.UserProfile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 제도 하나에 대해 공식 안내에 적힌 정부 지원금(기여금 · 매칭 · 수당 · 장려금)을 계산한다.
 * <p>
 * 공식 안내에 숫자가 없는 값(은행 기본금리, 중도해지 금리, 만기 유지 확률, 신청 소요 시간)은 계산에 넣지 않는다.
 */
@Component
public class BenefitCalculator {

    /**
     * @param depositBudget 이 제도에 배정할 수 있는 월 납입 한도 (원)
     */
    public Evaluation evaluate(Product product, UserProfile profile, long depositBudget) {
        return product.isSavings()
                ? evaluateSavings(product, profile, depositBudget)
                : evaluateCash(product, profile);
    }

    private Evaluation evaluateSavings(Product product, UserProfile profile, long depositBudget) {
        int n = product.termMonths();
        long m = Math.min(depositBudget, product.monthlyMax());
        List<String> notes = new ArrayList<>();

        long support;
        String detail;
        if (!product.supportByYear().isEmpty()) {
            // 연차별 정액 지원: 1년차 월 a원, 2년차 월 b원 ...
            support = product.supportByYear().stream().mapToLong(v -> v * 12).sum();
            detail = yearlyText(product.supportByYear());
        } else {
            long monthly = monthlyMatch(product, profile.annualIncome(), m);
            support = monthly * n;
            detail = monthly > 0 ? "월 %,d원 × %d개월".formatted(monthly, n) : "";
        }

        if (support > 0 && m < depositBudget) {
            notes.add("월 납입 한도 %,d원까지만 반영".formatted(product.monthlyMax()));
        }
        if (support > 0) {
            notes.add("은행 이자는 취급 은행 금리에 따라 달라 금액에 넣지 않음");
        }
        if (n > 0 && n > profile.goalMonths()) {
            notes.add("만기(%d개월)가 목표 시점(%d개월)보다 길어 만기 전에 해지하면 정부지원금을 받지 못할 수 있음"
                    .formatted(n, profile.goalMonths()));
        }

        return new Evaluation(product.id(), product.name(), product.provider(), product.type().getLabel(), product.summary(),
                support > 0 ? m : 0, n, support > 0 ? m * n : 0,
                support, detail, false,
                product.otherBenefits(), product.extraConditions(), notes, product.source());
    }

    private Evaluation evaluateCash(Product product, UserProfile profile) {
        List<String> notes = new ArrayList<>();
        long total;
        String detail;
        boolean upTo = false;

        if ("eitc".equals(product.id())) {
            total = eitcAmount(profile.annualIncome());
            detail = "국세청 단독가구 산정식 (연소득 %,d만원)".formatted(profile.annualIncome());
            notes.add("재산이 1억7천만원 이상이면 50%만 지급 (국세청)");
        } else {
            total = product.cashPerMonth() * product.cashMonths();
            detail = "월 %,d원 × %d개월".formatted(product.cashPerMonth(), product.cashMonths());
            if ("youth-rent".equals(product.id())) {
                upTo = true;
                notes.add("월 최대 20만원 기준 · 실제 월세가 더 적으면 그만큼만 지원");
            }
            if ("job-seeking".equals(product.id())) {
                notes.add("월 60~100만원 중 최소액 기준 · 부양가족이 있으면 늘어남");
            }
        }

        return new Evaluation(product.id(), product.name(), product.provider(), product.type().getLabel(), product.summary(),
                0, product.cashMonths(), 0,
                total, detail, upTo,
                product.otherBenefits(), product.extraConditions(), notes, product.source());
    }

    static long monthlyMatch(Product product, int annualIncome, long deposit) {
        for (MatchTier tier : product.matchTiers()) {
            if (annualIncome <= tier.maxIncome()) {
                return Math.min(Math.round(deposit * tier.matchRate()), tier.monthlyCap());
            }
        }
        return 0;
    }

    private static String yearlyText(List<Long> byYear) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < byYear.size(); i++) {
            parts.add("%d년차 월 %,d원".formatted(i + 1, byYear.get(i)));
        }
        return String.join(" → ", parts);
    }

    /** 근로장려금 단독가구 산정식 (국세청). 연소득 만원 → 지급액 원 */
    static long eitcAmount(int annualIncome) {
        long income = annualIncome * 10_000L;
        if (income < 4_000_000) {
            return Math.round(income * 0.4125);
        }
        if (income <= 9_000_000) {
            return 1_650_000;
        }
        if (income < 22_000_000) {
            return Math.round(1_650_000 - (income - 9_000_000) * (1_650_000 / 13_000_000.0));
        }
        return 0;
    }
}
