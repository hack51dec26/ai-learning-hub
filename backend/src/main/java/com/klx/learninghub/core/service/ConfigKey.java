package com.klx.learninghub.core.service;

import com.klx.learninghub.core.error.ApiException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Parâmetros conhecidos (FD 2.5 / 3.4). Só estas chaves existem; o valor é validado pelo tipo antes de gravar.
 * Os valores por defeito estão em app_config.default_value (carga V103).
 */
public enum ConfigKey {
    REFERENCE_DATE("reference_date", Rules.date()),
    REPORTING_INTERVAL("reporting_interval", Rules.dateRange()),
    MOVEMENT_EFFECTIVE_DATE("movement_effective_date", Rules.date()),
    SHORT_COURSE_MAX_HOURS("short_course_max_hours", Rules.integer(1, 1000)),
    WARNING_WINDOW_SHORT_DAYS("warning_window_short_days", Rules.integer(0, 3650)),
    WARNING_WINDOW_LONG_DAYS("warning_window_long_days", Rules.integer(0, 3650)),
    CERTIFICATION_WARNING_DAYS("certification_warning_days", Rules.integer(0, 3650)),
    CURRENCY("currency", Rules.text(3, 3)),
    IFCAM_DEFAULT_LANGUAGE("ifcam_default_language", Rules.integer(1, 4)),
    IFCAM_DOMAIN_EXTERNAL_ID("ifcam_domain_external_id", Rules.text(1, 50)),
    IFCAM_NEW_EXTERNAL_ID_PREFIX("ifcam_new_external_id_prefix", Rules.text(1, 20)),
    PIFOR_INITIAL_DEADLINE_DAYS("pifor_initial_deadline_days", Rules.integer(0, 3650)),
    AT_RISK_COUNTS_AS_COMPLIANT("at_risk_counts_as_compliant", Rules.bool()),
    ZERO_DENOMINATOR_DISPLAY("zero_denominator_display", Rules.text(1, 10)),
    RATE_DECIMALS("rate_decimals", Rules.integer(0, 6)),
    HOURS_DECIMALS("hours_decimals", Rules.integer(0, 6));

    private final String key;
    private final Rule rule;

    ConfigKey(String key, Rule rule) {
        this.key = key;
        this.rule = rule;
    }

    public String key() {
        return key;
    }

    public static Optional<ConfigKey> of(String key) {
        return Arrays.stream(values()).filter(k -> k.key.equals(key)).findFirst();
    }

    /** @throws ApiException.BadRequest se o valor não respeitar o tipo da chave */
    public void validate(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            throw new ApiException.BadRequest("INVALID_CONFIG_VALUE", "A value for '" + key + "' is required.");
        }
        try {
            rule.check(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException.BadRequest("INVALID_CONFIG_VALUE", "Invalid value for '" + key + "': " + e.getMessage());
        }
    }

    @FunctionalInterface
    interface Rule {
        void check(JsonNode value);
    }

    static final class Rules {
        private Rules() {
        }

        static Rule date() {
            return v -> parseDate(v);
        }

        static Rule dateRange() {
            return v -> {
                if (!v.isObject() || !v.has("start") || !v.has("end")) {
                    throw new IllegalArgumentException("esperado {\"start\": data, \"end\": data}");
                }
                LocalDate start = parseDate(v.get("start"));
                LocalDate end = parseDate(v.get("end"));
                if (end.isBefore(start)) {
                    throw new IllegalArgumentException("End date must be on or after the start date.");
                }
            };
        }

        static Rule integer(int min, int max) {
            return v -> {
                if (!v.isIntegralNumber() || !v.canConvertToInt()) {
                    throw new IllegalArgumentException("Expected an integer.");
                }
                int n = v.intValue();
                if (n < min || n > max) {
                    throw new IllegalArgumentException("Must be in the range [" + min + ", " + max + "]");
                }
            };
        }

        static Rule bool() {
            return v -> {
                if (!v.isBoolean()) {
                    throw new IllegalArgumentException("Expected true or false.");
                }
            };
        }

        static Rule text(int min, int max) {
            return v -> {
                if (!v.isString() || v.asString().length() < min || v.asString().length() > max) {
                    throw new IllegalArgumentException("Expected text with " + min + " to " + max + " characters");
                }
            };
        }

        static LocalDate parseDate(JsonNode v) {
            if (!v.isString()) {
                throw new IllegalArgumentException("Expected an ISO date (yyyy-MM-dd).");
            }
            try {
                return LocalDate.parse(v.asString());
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("Invalid date '" + v.asString() + "' (use yyyy-MM-dd)");
            }
        }
    }
}
