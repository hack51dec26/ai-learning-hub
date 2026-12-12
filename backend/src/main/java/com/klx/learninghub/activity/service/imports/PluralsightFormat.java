package com.klx.learninghub.activity.service.imports;

import static com.klx.learninghub.activity.service.imports.Values.text;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.shared.domain.Provider;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Pluralsight (CSV ',', resumo mensal). CompletionPercentage vem em 0-1: ×100 dá o progresso (1 = concluído,
 * 0.5 = 50% e NÃO concluído). Fora de 0-1 é rejeitado com diagnóstico. Horas observadas = TotalHours;
 * ContentDuration é uma estimativa e nunca conta como atividade. A data de conclusão é LastViewDate (proxy).
 */
@Component
public class PluralsightFormat implements ProviderFormat {

    @Override
    public Provider provider() {
        return Provider.PLURALSIGHT;
    }

    @Override
    public String kind() {
        return "PLURALSIGHT";
    }

    @Override
    public char delimiter() {
        return ',';
    }

    @Override
    public List<String> requiredHeaders() {
        return List.of("Email", "ContentId", "ContentName", "TotalHours", "CompletionPercentage", "LastViewDate");
    }

    @Override
    public String periodLabel(String fileName) {
        return null;   // o período está em cada linha (Year/Month)
    }

    @Override
    public ParsedRow parse(Map<String, String> r, String ignored) {
        ParsedRow p = new ParsedRow();
        String year = text(r.get("Year"));
        String month = text(r.get("Month"));
        p.periodLabel = year != null && month != null ? "%s-%02d".formatted(year, safeInt(month)) : null;
        p.emails = List.of(r.getOrDefault("Email", ""));
        p.providerContentId = text(r.get("ContentId"));
        p.contentName = text(r.get("ContentName"));
        p.contentType = text(r.get("ContentType"));
        p.startedAt = safe(p, "StartDate", () -> Values.isoDate(r.get("StartDate")));
        p.lastAccessAt = safe(p, "LastViewDate", () -> Values.isoDate(r.get("LastViewDate")));

        BigDecimal raw = safe(p, "CompletionPercentage", () -> Values.decimal(r.get("CompletionPercentage")));
        if (raw != null && (raw.signum() < 0 || raw.compareTo(BigDecimal.ONE) > 0)) {
            p.issue(DiagnosticSeverity.ERROR, "PROGRESS_OUT_OF_RANGE",
                    "CompletionPercentage " + raw + " fora da escala 0-1; valor rejeitado.");
            raw = null;
        }
        p.progressPercent = raw == null ? null : raw.multiply(BigDecimal.valueOf(100));
        p.completed = raw != null && raw.compareTo(BigDecimal.ONE) == 0;
        p.completedAt = p.completed ? p.lastAccessAt : null;

        BigDecimal hours = safe(p, "TotalHours", () -> Values.decimal(r.get("TotalHours")));
        if (hours != null && hours.signum() < 0) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", "TotalHours negativo (" + hours + "); valor rejeitado.");
            hours = null;
        }
        p.observedHours = hours;
        p.estimatedHours = safe(p, "ContentDuration", () -> Values.decimal(r.get("ContentDuration")));
        p.activityDate = p.lastAccessAt == null ? null : p.lastAccessAt.toLocalDate();
        if (p.activityDate == null) {
            p.issue(DiagnosticSeverity.WARNING, "MISSING_ACTIVITY_DATE", "Sem LastViewDate: fica fora dos totais por intervalo.");
        }
        return p;
    }

    private static int safeInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static <T> T safe(ParsedRow p, String field, Supplier<T> s) {
        try {
            return s.get();
        } catch (IllegalArgumentException e) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", field + ": " + e.getMessage() + "; valor rejeitado.");
            return null;
        }
    }
}
