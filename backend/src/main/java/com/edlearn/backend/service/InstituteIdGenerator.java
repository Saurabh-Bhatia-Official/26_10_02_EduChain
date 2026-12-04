package com.edlearn.backend.service;

import java.util.Locale;
import java.util.UUID;

public final class InstituteIdGenerator {
    private InstituteIdGenerator() {}

    public static String generate(String instituteCode, String rolePrefix) {
        String normalizedCode = instituteCode.trim().toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "-")
                .replaceAll("^-|-$", "");
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
        return normalizedCode + "-" + rolePrefix + "-" + suffix;
    }
}