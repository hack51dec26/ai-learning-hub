package com.klx.learninghub.activity.service.imports;

import static com.klx.learninghub.activity.service.imports.Values.text;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.shared.domain.Provider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Extrato IFCAM (CSV ';'). A conclusão exige evidência de primeira conclusão ("Date de la première complétude", com
 * "1ère complétude" como alternativa): {@code Success} ou progresso 100 isolados NÃO bastam. Horas = minutos / 60.
 * Vários registos para a mesma pessoa e formação são legítimos e mantêm-se.
 */
@Component
public class IfcamFormat implements ProviderFormat {

    private static final Pattern DATE_IN_NAME = Pattern.compile("^(\\d{4})(\\d{2})(\\d{2})");

    @Override
    public Provider provider() {
        return Provider.IFCAM;
    }

    @Override
    public String kind() {
        return "IFCAM";
    }

    @Override
    public char delimiter() {
        return ';';
    }

    @Override
    public List<String> requiredHeaders() {
        return List.of("Email address", "Grouping code", "Formation", "Date de la première complétude",
                "Progression %", "Temps passé (min)", "Dernier accès");
    }

    @Override
    public String periodLabel(String fileName) {
        var m = DATE_IN_NAME.matcher(fileName == null ? "" : fileName);
        return m.find() ? "extract " + m.group(1) + "-" + m.group(2) + "-" + m.group(3) : null;
    }

    @Override
    public ParsedRow parse(Map<String, String> r, String periodLabel) {
        ParsedRow p = new ParsedRow();
        p.periodLabel = periodLabel;
        p.emails = List.of(r.getOrDefault("Email address", ""), r.getOrDefault("ID", ""));
        p.ifcamExternalId = text(r.get("ExternalId"));
        p.sourceRecordId = p.ifcamExternalId;
        p.groupingCode = text(r.get("Grouping code"));
        p.providerContentId = p.groupingCode != null ? p.groupingCode : text(r.get("Code"));
        p.contentName = text(r.get("Formation"));
        p.contentType = text(r.get("Learning mode"));

        p.registrationStart = safe(p, "Start of registration", () -> Values.dmy(r.get("Start of registration")));
        p.registrationEnd = safe(p, "End of registration", () -> Values.dmy(r.get("End of registration")));
        OffsetDateTime first = safe(p, "Date de la première complétude", () -> Values.ifcamDateTime(r.get("Date de la première complétude")));
        if (first == null) {
            first = safe(p, "1ère complétude", () -> Values.ifcamDateTime(r.get("1ère complétude")));
        }
        p.completedAt = first;
        p.lastAccessAt = safe(p, "Dernier accès", () -> Values.ifcamDateTime(r.get("Dernier accès")));
        p.completed = first != null;

        BigDecimal progress = safe(p, "Progression %", () -> Values.decimal(r.get("Progression %")));
        if (progress != null && (progress.signum() < 0 || progress.compareTo(BigDecimal.valueOf(100)) > 0)) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", "Progression % fora do intervalo 0-100: " + progress + "; valor rejeitado.");
            progress = null;
        }
        p.progressPercent = progress;
        p.observedHours = Values.minutesToHours(nonNegative(p, "Temps passé (min)", safe(p, "Temps passé (min)", () -> Values.decimal(r.get("Temps passé (min)")))));
        p.estimatedHours = Values.minutesToHours(nonNegative(p, "Durée estimée (en minutes)", safe(p, "Durée estimée (en minutes)", () -> Values.decimal(r.get("Durée estimée (en minutes)")))));

        boolean claimsSuccess = "yes".equalsIgnoreCase(text(r.get("Success"))) || (progress != null && progress.compareTo(BigDecimal.valueOf(100)) >= 0);
        if (!p.completed && claimsSuccess) {
            p.issue(DiagnosticSeverity.WARNING, "COMPLETION_WITHOUT_EVIDENCE",
                    "Success/progresso 100 sem data de primeira conclusão: não conta como concluído.");
        }

        LocalDate date = p.lastAccessAt != null ? p.lastAccessAt.toLocalDate()
                : p.completedAt != null ? p.completedAt.toLocalDate() : p.registrationStart;
        p.activityDate = date;
        if (date == null) {
            p.issue(DiagnosticSeverity.WARNING, "MISSING_ACTIVITY_DATE", "Sem data de atividade: fica fora dos totais por intervalo.");
        }
        return p;
    }

    private static <T> T safe(ParsedRow p, String field, Supplier<T> s) {
        try {
            return s.get();
        } catch (IllegalArgumentException e) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", field + ": " + e.getMessage() + "; valor rejeitado.");
            return null;
        }
    }

    private static BigDecimal nonNegative(ParsedRow p, String field, BigDecimal v) {
        if (v != null && v.signum() < 0) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", field + " negativo (" + v + "); valor rejeitado.");
            return null;
        }
        return v;
    }
}
