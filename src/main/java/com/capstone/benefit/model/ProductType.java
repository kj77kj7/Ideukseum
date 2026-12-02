package com.capstone.benefit.model;

public enum ProductType {
    POLICY_SAVINGS("정책금융"),
    CASH_SUPPORT("현금지원");

    private final String label;

    ProductType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
