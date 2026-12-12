package com.klx.learninghub.activity.service.imports;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Linha de um fornecedor já normalizada para o modelo comum, mais os problemas encontrados ao lê-la. */
public final class ParsedRow {

    public record Issue(DiagnosticSeverity severity, String code, String message) {
    }

    public String sourceRecordId;
    /** Moradas de email que identificam a pessoa (todas têm de concordar). */
    public List<String> emails = List.of();
    /** Identificador secundário IFCAM (apenas corrobora). */
    public String ifcamExternalId;
    public String providerContentId;
    public String groupingCode;
    public String contentName;
    public String contentType;
    public LocalDate registrationStart;
    public LocalDate registrationEnd;
    public OffsetDateTime startedAt;
    public OffsetDateTime lastAccessAt;
    public OffsetDateTime completedAt;
    public LocalDate activityDate;
    public BigDecimal progressPercent;
    /** {@code null} = em falta (nunca zero). */
    public BigDecimal observedHours;
    public BigDecimal estimatedHours;
    public boolean completed;
    public String periodLabel;
    public final List<Issue> issues = new ArrayList<>();

    public void issue(DiagnosticSeverity severity, String code, String message) {
        issues.add(new Issue(severity, code, message));
    }
}
