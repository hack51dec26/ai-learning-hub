package com.klx.learninghub.analytics.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exportações de aprendizagem e conformidade (AT14). Escopo igual ao das APIs (TRAINING empresa; MANAGER subordinados diretos; EMPLOYEE só o próprio).
 * Minimização de dados: identificadores internos, nunca nome, email ou data de nascimento. Cada exportação fica no trilho de auditoria.
 */
@Service
@RequiredArgsConstructor
public class ExportService {

    private final ComplianceQueryService compliance;
    private final KpiService kpis;
    private final AuditService audit;

    @Transactional
    public byte[] complianceCsv(Session s, String businessUnit, Boolean internal, List<String> businessUnits) {
        if (s.role() == com.klx.learninghub.shared.domain.AppRole.FINANCE) {
            throw new ApiException.Forbidden("The Finance role cannot export compliance data.");
        }
        var lines = compliance.lines(s, null, businessUnit, internal);
        var filter = new KpiService.Filter(null, null, businessUnit, internal, null, businessUnits);
        List<List<Object>> rows = lines.stream().filter(line -> filter.includesBusinessUnit(line.businessUnit())).map(l -> List.<Object>of(l.employeeId(), l.businessUnit() == null ? "Unknown" : l.businessUnit(),
                l.internal() ? "Internal" : "External", l.status().name(), l.obligations(), l.compliant(), l.atRisk(), l.nonCompliant(),
                l.nextDeadline() == null ? "" : l.nextDeadline().toString())).toList();
        audit("compliance", s, rows.size(), Map.of("businessUnit", String.valueOf(businessUnit), "internal", String.valueOf(internal), "businessUnits", businessUnits == null ? List.of() : businessUnits));
        return csv(List.of("EmployeeId", "BusinessUnit", "Population", "Status", "Obligations", "Compliant", "AtRisk", "NonCompliant", "NextDeadline"), rows);
    }

    @Transactional
    public byte[] learningCsv(Session s, KpiService.Filter f) {
        if (s.role() == com.klx.learninghub.shared.domain.AppRole.FINANCE) {
            throw new ApiException.Forbidden("The Finance role cannot export learning data.");
        }
        // EMPLOYEE só exporta o próprio: o filtro de pessoa é forçado e o acesso validado pela mesma política dos painéis
        KpiService.Filter eff = s.role() == com.klx.learninghub.shared.domain.AppRole.EMPLOYEE
                ? new KpiService.Filter(f.from(), f.to(), null, null, s.employeeId()) : f;
        KpiService.Dataset d = s.role() == com.klx.learninghub.shared.domain.AppRole.EMPLOYEE
                ? kpis.datasetForOwn(s, eff) : kpis.dataset(s, eff);
        List<List<Object>> rows = d.activity().stream().map(a -> List.<Object>of(a.activityId(), a.employeeId(), a.provider(), a.courseKey(), a.activityDate().toString(),
                a.progress() == null ? "" : a.progress().toPlainString(), a.completed(), a.hours() == null ? "" : a.hours().toPlainString(),
                a.requestId() == null ? "" : a.requestId())).toList();
        Map<String, Object> det = new LinkedHashMap<>();
        det.put("from", d.from().toString());
        det.put("to", d.to().toString());
        det.put("businessUnits", f.businessUnits() == null ? List.of() : f.businessUnits());
        audit("learning", s, rows.size(), det);
        return csv(List.of("ActivityId", "EmployeeId", "Provider", "Course", "ActivityDate", "ProgressPercent", "Completed", "ObservedHours", "RequestId"), rows);
    }

    private void audit(String kind, Session s, int rows, Map<String, Object> filters) {
        Map<String, Object> d = new LinkedHashMap<>(filters);
        d.put("rows", rows);
        d.put("scopeRole", s.role().name());
        audit.record("EXPORT_GENERATED", "export", kind, null, null, d);
    }

    private static byte[] csv(List<String> header, List<List<Object>> rows) {
        try (StringWriter out = new StringWriter(); CSVPrinter p = new CSVPrinter(out, CSVFormat.DEFAULT.builder().setRecordSeparator("\r\n").build())) {
            p.printRecord(header);
            for (List<Object> r : rows) {
                p.printRecord(r);
            }
            p.flush();
            return ("﻿" + out).getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
