package com.alerting.config;

/** Centralized environment-variable access with local-dev defaults. */
public final class Config {

    private Config() {
    }

    /** Reads an env var, falling back to {@code fallback} when blank/unset. */
    public static String env(String key, String fallback) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? fallback : v;
    }

    /** Reads an env var as an int, falling back to {@code fallback} when unset/invalid. */
    public static int envInt(String key, int fallback) {
        try {
            return Integer.parseInt(env(key, Integer.toString(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Reads an env var as a long, falling back to {@code fallback} when unset/invalid. */
    public static long envLong(String key, long fallback) {
        try {
            return Long.parseLong(env(key, Long.toString(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
