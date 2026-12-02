package com.capstone.benefit.model;

public enum EmploymentType {
    REGULAR("정규직"),
    CONTRACT("계약직"),
    FREELANCE("프리랜서"),
    JOB_SEEKER("구직자"),
    STUDENT("학생");

    private final String label;

    EmploymentType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isWorking() {
        return this == REGULAR || this == CONTRACT || this == FREELANCE;
    }
}
