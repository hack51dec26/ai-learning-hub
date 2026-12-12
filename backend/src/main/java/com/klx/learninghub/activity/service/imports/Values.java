package com.klx.learninghub.activity.service.imports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/** Conversões tolerantes: vazio = em falta ({@code null}); valor inválido lança {@link IllegalArgumentException}. */
final class Values {

    static final ZoneId LOS_ANGELES = ZoneId.of("America/Los_Angeles");
    private static final DateTimeFormatter DMY = DateTimeFormatter.ofPattern("dd/MM/uuuu");
    private static final DateTimeFormatter DMY_HM = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");
    private static final DateTimeFormatter US_DATETIME = DateTimeFormatter.ofPattern("M/d/uu, h:mm a", Locale.ENGLISH);

    private Values() {
    }

    static String text(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static BigDecimal decimal(String s) {
        String t = text(s);
        if (t == null) {
            return null;
        }
        try {
            return new BigDecimal(t.replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("número inválido '" + s + "'");
        }
    }

    /** {@code dd/MM/yyyy}. */
    static LocalDate dmy(String s) {
        String t = text(s);
        try {
            return t == null ? null : LocalDate.parse(t, DMY);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("data inválida '" + s + "' (esperado dd/MM/aaaa)");
        }
    }

    /** {@code dd/MM/yyyy HH:mm} ou só a data; o IFCAM não indica fuso, interpreta-se em UTC. */
    static OffsetDateTime ifcamDateTime(String s) {
        String t = text(s);
        if (t == null) {
            return null;
        }
        try {
            return t.length() > 10 ? LocalDateTime.parse(t, DMY_HM).atOffset(ZoneOffset.UTC)
                    : LocalDate.parse(t, DMY).atStartOfDay().atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("data/hora inválida '" + s + "'");
        }
    }

    /** {@code yyyy-MM-dd} (UTC, início do dia). */
    static OffsetDateTime isoDate(String s) {
        String t = text(s);
        try {
            return t == null ? null : LocalDate.parse(t).atStartOfDay().atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("data inválida '" + s + "' (esperado aaaa-mm-dd)");
        }
    }

    /** LinkedIn: {@code M/d/yy, h:mm AM}, hora local do Pacífico (PST/PDT conforme a data). */
    static OffsetDateTime linkedInDateTime(String s) {
        String t = text(s);
        if (t == null) {
            return null;
        }
        try {
            LocalDateTime local = LocalDateTime.parse(t.replace(' ', ' ').replace(' ', ' '), US_DATETIME);
            return local.atZone(LOS_ANGELES).toOffsetDateTime();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("data/hora inválida '" + s + "'");
        }
    }

    static BigDecimal minutesToHours(BigDecimal minutes) {
        return minutes == null ? null : minutes.divide(BigDecimal.valueOf(60), 10, java.math.RoundingMode.HALF_UP);
    }

    /** {@code hh:mm:ss} → horas decimais; um número simples mantém-se como horas decimais. */
    static BigDecimal hoursViewed(String s) {
        String t = text(s);
        if (t == null) {
            return null;
        }
        if (t.contains(":")) {
            String[] p = t.split(":");
            try {
                if (p.length != 3) {
                    throw new NumberFormatException();
                }
                long seconds = Long.parseLong(p[0].trim()) * 3600 + Long.parseLong(p[1].trim()) * 60 + Long.parseLong(p[2].trim());
                return BigDecimal.valueOf(seconds).divide(BigDecimal.valueOf(3600), 10, java.math.RoundingMode.HALF_UP);   // uma só divisão: sem erro acumulado
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("horas inválidas '" + s + "' (esperado hh:mm:ss ou decimal)");
            }
        }
        return decimal(t);
    }
}
