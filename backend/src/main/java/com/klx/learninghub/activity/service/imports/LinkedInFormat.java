package com.klx.learninghub.activity.service.imports;

import static com.klx.learninghub.activity.service.imports.Values.text;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.shared.domain.Provider;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * LinkedIn Learning (CSV ','). Conclusão por "Completed At" ou por 100%. Horas "hh:mm:ss" ou decimais (em falta
 * continua em falta). As datas vêm em hora do Pacífico (PST/PDT conforme a data) e guardam-se com o seu desvio.
 */
@Component
public class LinkedInFormat implements ProviderFormat {

    static final String HOURS = "Hours Viewed (LinkedIn Learning and Organization Content Only)";
    private static final Pattern PERIOD = Pattern.compile("(\\d{2}[A-Za-z]{3}\\d{4}-\\d{2}[A-Za-z]{3}\\d{4})");

    @Override
    public Provider provider() {
        return Provider.LINKEDIN;
    }

    @Override
    public String kind() {
        return "LINKEDIN";
    }

    @Override
    public char delimiter() {
        return ',';
    }

    @Override
    public List<String> requiredHeaders() {
        return List.of("Email", "Content ID", "Content Name", "Percent Completed", HOURS,
                "Started (PST/PDT)", "Last Viewed During Time Range (PST/PDT)", "Completed At (PST/PDT)");
    }

    @Override
    public String periodLabel(String fileName) {
        var m = PERIOD.matcher(fileName == null ? "" : fileName);
        return m.find() ? m.group(1) : null;
    }

    @Override
    public ParsedRow parse(Map<String, String> r, String periodLabel) {
        ParsedRow p = new ParsedRow();
        p.periodLabel = periodLabel;
        p.emails = List.of(r.getOrDefault("Email", ""));
        p.sourceRecordId = text(r.get("Unique User ID"));
        p.providerContentId = text(r.get("Content ID"));
        p.contentName = text(r.get("Content Name"));
        p.contentType = text(r.get("Content Type"));
        p.startedAt = safe(p, "Started (PST/PDT)", () -> Values.linkedInDateTime(r.get("Started (PST/PDT)")));
        p.lastAccessAt = safe(p, "Last Viewed During Time Range (PST/PDT)", () -> Values.linkedInDateTime(r.get("Last Viewed During Time Range (PST/PDT)")));
        OffsetDateTime completedAt = safe(p, "Completed At (PST/PDT)", () -> Values.linkedInDateTime(r.get("Completed At (PST/PDT)")));

        BigDecimal pct = safe(p, "Percent Completed", () -> {
            String t = text(r.get("Percent Completed"));
            return t == null ? null : Values.decimal(t.replace("%", ""));
        });
        if (pct != null && (pct.signum() < 0 || pct.compareTo(BigDecimal.valueOf(100)) > 0)) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", "Percent Completed fora do intervalo 0-100: " + pct + "; valor rejeitado.");
            pct = null;
        }
        p.progressPercent = pct;
        BigDecimal hours = safe(p, HOURS, () -> Values.hoursViewed(r.get(HOURS)));
        if (hours != null && hours.signum() < 0) {
            p.issue(DiagnosticSeverity.ERROR, "INVALID_VALUE", "Horas negativas (" + hours + "); valor rejeitado.");
            hours = null;
        }
        p.observedHours = hours;

        boolean full = pct != null && pct.compareTo(BigDecimal.valueOf(100)) >= 0;
        p.completed = completedAt != null || full;
        p.completedAt = completedAt != null ? completedAt : (full ? p.lastAccessAt : null);
        p.activityDate = (p.lastAccessAt != null ? p.lastAccessAt : p.completedAt != null ? p.completedAt : p.startedAt) == null ? null
                : (p.lastAccessAt != null ? p.lastAccessAt : p.completedAt != null ? p.completedAt : p.startedAt).toLocalDate();
        if (p.activityDate == null) {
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
}
