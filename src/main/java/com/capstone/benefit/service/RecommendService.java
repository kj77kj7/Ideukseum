package com.capstone.benefit.service;

import com.capstone.benefit.model.Evaluation;
import com.capstone.benefit.model.Exclusion;
import com.capstone.benefit.model.Product;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.RecommendResponse.Bundle;
import com.capstone.benefit.model.UserProfile;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class RecommendService {

    private final ProductCatalog catalog;
    private final BenefitCalculator calculator;

    public RecommendService(ProductCatalog catalog, BenefitCalculator calculator) {
        this.catalog = catalog;
        this.calculator = calculator;
    }

    public RecommendResponse recommend(UserProfile profile) {
        long budget = profile.monthlySaving() * 10_000L;
        Map<String, Product> eligible = new LinkedHashMap<>();
        List<Exclusion> exclusions = new ArrayList<>();

        // 1. 후보 수집: 자격요건 통과 항목만 남긴다
        for (Product product : catalog.findAll()) {
            List<String> reasons = checkEligibility(product, profile, budget);
            if (reasons.isEmpty()) {
                eligible.put(product.id(), product);
            } else {
                exclusions.add(new Exclusion(product.id(), product.name(), product.type().getLabel(), reasons));
            }
        }

        // 2. 정부 지원금 계산: 제도별로 저축여력 전체를 넣는다고 가정해 독립 비교
        List<Evaluation> evaluations = eligible.values().stream()
                .map(p -> calculator.evaluate(p, profile, budget))
                .sorted(Comparator.comparingLong(Evaluation::supportTotal).reversed())
                .toList();

        return new RecommendResponse(profile, catalog.findAll().size(), evaluations, exclusions,
                bundle(evaluations, eligible, profile, budget), catalog.marketRate(),
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")));
    }

    /**
     * 3. 추천 조합: 정부 지원금이 큰 순서로 담되, 적금형은 남은 저축여력 안에서 다시 계산한다.
     * 현금지원형은 저축여력을 쓰지 않으므로 조건만 맞으면 함께 담는다.
     */
    private Bundle bundle(List<Evaluation> ranked, Map<String, Product> eligible, UserProfile profile, long budget) {
        List<Evaluation> picked = new ArrayList<>();
        long remaining = budget;

        for (Evaluation candidate : ranked) {
            Product product = eligible.get(candidate.productId());
            if (candidate.supportTotal() <= 0) {
                continue;
            }
            Evaluation chosen = candidate;
            if (product.isSavings()) {
                if (remaining <= 0 || remaining < product.monthlyMin()) {
                    continue;
                }
                chosen = calculator.evaluate(product, profile, remaining);
                if (chosen.supportTotal() <= 0) {
                    continue;
                }
                remaining -= chosen.monthlyDeposit();
            }
            picked.add(chosen);
        }

        long total = picked.stream().mapToLong(Evaluation::supportTotal).sum();
        return new Bundle(picked, total, budget - remaining, budget);
    }

    private List<String> checkEligibility(Product product, UserProfile profile, long budget) {
        List<String> reasons = new ArrayList<>();
        if (profile.age() < product.minAge() || profile.age() > product.maxAge()) {
            reasons.add("나이 %d~%d세 대상 (입력 %d세)".formatted(product.minAge(), product.maxAge(), profile.age()));
        }
        int limit = product.incomeLimit(profile.age());
        if (profile.annualIncome() > limit) {
            String basis = limit == product.maxIncome() ? product.incomeBasis()
                    : "%d세 이하 청년 특례 연소득 %,d만원 이하".formatted(product.youthMaxAge(), limit);
            reasons.add("소득 기준 초과 · %s (입력 %,d만원)".formatted(basis, profile.annualIncome()));
        }
        if (profile.annualIncome() < product.minIncome()) {
            reasons.add(product.minIncome() > 1
                    ? "근로·사업소득 연 %,d만원 이상 필요 (입력 %,d만원)".formatted(product.minIncome(), profile.annualIncome())
                    : "근로·사업소득이 있어야 함");
        }
        if (!product.allowedEmployment().contains(profile.employmentType())) {
            reasons.add("%s 대상 아님".formatted(profile.employmentType().getLabel()));
        }
        if (product.isSavings() && product.monthlyMin() > 0 && budget < product.monthlyMin()) {
            reasons.add("월 최소 납입액 %,d원보다 저축여력이 적음".formatted(product.monthlyMin()));
        }
        return reasons;
    }
}
