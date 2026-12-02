package com.capstone.benefit.model;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 사용자 입력 다섯 가지. 계좌 연동이나 인증 없이 직접 입력한다.
 *
 * @param annualIncome  연소득 (만원)
 * @param monthlySaving 월 저축여력 (만원)
 * @param goalMonths    목표 시점까지 남은 개월 수
 */
public record UserProfile(
        @NotNull @Min(15) @Max(70) Integer age,
        @NotNull @Min(0) @Max(20000) Integer annualIncome,
        @NotNull EmploymentType employmentType,
        @NotNull @Min(0) @Max(1000) Integer monthlySaving,
        @NotNull @Min(6) @Max(120) Integer goalMonths
) {
}
