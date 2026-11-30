package com.healthdekho.insurance.domain;

public enum PolicyType {
    LIFE("Life"), HEALTH("Health"), MOTOR("Motor");

    private final String label;

    PolicyType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
