package com.klx.learninghub.activity.service;

import com.klx.learninghub.activity.repository.ActivityStore;
import com.klx.learninghub.activity.service.imports.ParsedRow;
import com.klx.learninghub.activity.service.imports.ProviderFormat;
import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.core.domain.ImportBatch;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ImportBatchService;
import com.klx.learninghub.core.service.ImportBatchService.DiagnosticDraft;
import com.klx.learninghub.people.service.IdentityResolver;
import com.klx.learninghub.shared.domain.Provider;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Importação de atividade dos fornecedores (AT02), sem integração em direto: o ficheiro é carregado, cada linha é
 * normalizada, ligada a uma pessoa e gravada uma única vez.
 * <ul>
 *   <li><b>Idempotente:</b> o fingerprint de cada linha (conteúdo + ocorrência da linha idêntica no ficheiro) impede
 *       duplicados; registos genuínos repetidos mantêm-se porque a ocorrência os distingue.</li>
 *   <li><b>Identidade:</b> só por email ({@link IdentityResolver}); o ExternalId IFCAM apenas corrobora. Ambíguo ou
 *       ausente fica gravado como {@code AMBIGUOUS}/{@code UNRESOLVED} com diagnóstico, nunca por nome nem inventado.</li>
 *   <li><b>Re-resolução:</b> ao reimportar, linhas antes por resolver voltam a ser tentadas (ex.: o RH entretanto
 *       passou a conhecer o email) e os seus diagnósticos ficam marcados como resolvidos.</li>
 *   <li><b>Tudo ou nada:</b> uma única transação por ficheiro.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityImportService {

    public record Report(Long importBatchId, String fileName, String provider, boolean fileAlreadyImported, int rows,
                         int inserted, int duplicates, int rejectedRows, int resolved, int unresolved, int ambiguous,
                         int reResolved, int missingHours, Map<String, Long> diagnosticsByCode) {
    }

    private final List<ProviderFormat> formats;
    private final ActivityStore store;
    private final ImportBatchService batches;
    private final IdentityResolver identity;
    private final CatalogService catalog;
    private final AuditService audit;
    private final ObjectMapper json;

    public ProviderFormat format(String name) {
        return formats.stream().filter(f -> f.kind().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new ApiException.NotFound("Unknown provider: " + name + " (choose ifcam, linkedin or pluralsight)."));
    }

    @Transactional
    public Report importFile(String providerName, String fileName, byte[] content) {
        ProviderFormat format = format(providerName);
        String sha = sha256(content);
        List<Map<String, String>> rows = new ArrayList<>();
        List<Integer> rowNumbers = new ArrayList<>();
        List<DiagnosticDraft> structural = new ArrayList<>();
        parse(format, content, rows, rowNumbers, structural);

        boolean again = batches.alreadyImported(sha, format.kind());
        ImportBatch batch = batches.start(fileName, format.kind(), sha, rows.size() + structural.size());
        String period = format.periodLabel(fileName);
        Map<String, ActivityStore.Existing> existing = store.existing(format.kind());
        Map<String, String> courseByContent = catalog.courseIdsByContentId(format.provider());
        Map<String, IdentityResolver.Resolution> byEmails = new HashMap<>();
        Map<String, java.util.Optional<Long>> byExternalId = new HashMap<>();
        Map<String, Integer> occurrences = new HashMap<>();

        List<ActivityStore.NewRow> toInsert = new ArrayList<>();
        List<DiagnosticDraft> diagnostics = new ArrayList<>(structural);
        int duplicates = 0, resolved = 0, unresolved = 0, ambiguous = 0, reResolved = 0, missingHours = 0;

        for (int i = 0; i < rows.size(); i++) {
            Map<String, String> raw = rows.get(i);
            int rowNo = rowNumbers.get(i);
            String base = format.kind() + "\u0000" + String.join("\u0001", raw.values());
            int occurrence = occurrences.merge(base, 1, Integer::sum) - 1;
            String fingerprint = sha256((base + "\u0000" + occurrence).getBytes(StandardCharsets.UTF_8));

            ParsedRow parsed = format.parse(raw, period);
            Resolution r = resolve(parsed, byEmails, byExternalId);

            ActivityStore.Existing prior = existing.get(fingerprint);
            if (prior != null) {
                duplicates++;
                // só se tenta de novo o que ainda não estava resolvido; uma ligação já resolvida nunca é desfeita em silêncio
                if (!"RESOLVED".equals(prior.identityStatus()) && !prior.identityStatus().equals(r.status)) {
                    store.updateIdentity(prior.activityId(), r.employeeId, r.status);
                    if ("RESOLVED".equals(r.status) && prior.importBatchId() != null) {
                        batches.markResolved(prior.importBatchId(), prior.sourceRow(), List.of("UNRESOLVED_IDENTITY", "AMBIGUOUS_IDENTITY", "IDENTITY_CONFLICT"));
                    }
                    reResolved++;
                }
                continue;
            }

            if (parsed.observedHours == null) {
                missingHours++;
            }
            switch (r.status) {
                case "RESOLVED" -> resolved++;
                case "AMBIGUOUS" -> ambiguous++;
                default -> unresolved++;
            }
            String courseId = parsed.providerContentId == null ? null : courseByContent.get(parsed.providerContentId);
            Map<String, Object> rawRecord = new LinkedHashMap<>(raw);
            if (!"RESOLVED".equals(r.status)) {
                diagnostics.add(new DiagnosticDraft(DiagnosticSeverity.WARNING, r.code, r.message, rowNo, parsed.ifcamExternalId, null, rawRecord));
            }
            if (courseId == null) {
                diagnostics.add(new DiagnosticDraft(DiagnosticSeverity.WARNING, "COURSE_NOT_IN_CATALOGUE",
                        "Conteúdo '" + parsed.providerContentId + "' não existe no catálogo; a linha mantém-se sem curso associado.", rowNo,
                        parsed.ifcamExternalId, r.employeeId, rawRecord));
            }
            for (ParsedRow.Issue issue : parsed.issues) {
                diagnostics.add(new DiagnosticDraft(issue.severity(), issue.code(), issue.message(), rowNo, parsed.ifcamExternalId, r.employeeId, rawRecord));
            }
            toInsert.add(new ActivityStore.NewRow(format.kind(), format.provider().name(), fingerprint, batch.getImportBatchId(), rowNo,
                    parsed.emails.stream().filter(e -> e != null && !e.isBlank()).findFirst().map(String::trim).orElse(null),
                    r.employeeId, r.status, courseId, parsed, toJson(rawRecord)));
        }

        store.insertAll(toInsert);
        batches.recordAll(batch, diagnostics);
        Map<String, Long> byCode = batches.summarize(batch.getImportBatchId());

        Report report = new Report(batch.getImportBatchId(), fileName, format.provider().name(), again, rows.size() + structural.size(),
                toInsert.size(), duplicates, structural.size(), resolved, unresolved, ambiguous, reResolved, missingHours, byCode);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("provider", report.provider());
        details.put("rows", report.rows());
        details.put("inserted", report.inserted());
        details.put("duplicates", report.duplicates());
        details.put("unresolved", report.unresolved());
        details.put("ambiguous", report.ambiguous());
        details.put("reResolved", report.reResolved());
        details.put("diagnosticsByCode", byCode);
        audit.recordImport("IMPORT_COMPLETED", "import_batch", String.valueOf(batch.getImportBatchId()), null, null, details,
                batch.getImportBatchId(), null);
        log.info("Importação {} '{}': {}", format.kind(), fileName, details);
        return report;
    }

    // ---- identidade ----

    private record Resolution(String status, Long employeeId, String code, String message) {
    }

    private Resolution resolve(ParsedRow p, Map<String, IdentityResolver.Resolution> byEmails, Map<String, java.util.Optional<Long>> byExternalId) {
        List<String> emails = p.emails.stream().filter(e -> e != null && !e.isBlank()).map(e -> e.trim().toLowerCase(Locale.ROOT)).distinct().sorted().toList();
        if (emails.isEmpty()) {
            return new Resolution("UNRESOLVED", null, "UNRESOLVED_IDENTITY", "Linha sem email: não é possível identificar a pessoa.");
        }
        var res = byEmails.computeIfAbsent(String.join(",", emails), k -> identity.resolveAll(emails));
        if (res.status() == IdentityResolver.Status.AMBIGUOUS) {
            return new Resolution("AMBIGUOUS", null, "AMBIGUOUS_IDENTITY", "Os emails " + emails + " identificam mais de uma pessoa " + res.candidates() + "; fica por resolver.");
        }
        if (res.status() == IdentityResolver.Status.NOT_FOUND) {
            return new Resolution("UNRESOLVED", null, "UNRESOLVED_IDENTITY", "O email " + emails + " não existe no registo de RH (nem como alias); fica por resolver.");
        }
        if (p.ifcamExternalId != null) {   // o identificador secundário só pode contradizer, nunca ligar
            var other = byExternalId.computeIfAbsent(p.ifcamExternalId, identity::employeeIdByIfcamExternalId);
            if (other.isPresent() && !other.get().equals(res.employeeId())) {
                return new Resolution("AMBIGUOUS", null, "IDENTITY_CONFLICT", "O email identifica a pessoa " + res.employeeId()
                        + " mas o ExternalId '" + p.ifcamExternalId + "' pertence à pessoa " + other.get() + "; evidência em conflito.");
            }
        }
        return new Resolution("RESOLVED", res.employeeId(), null, null);
    }

    // ---- ficheiro ----

    private void parse(ProviderFormat format, byte[] content, List<Map<String, String>> rows, List<Integer> rowNumbers, List<DiagnosticDraft> structural) {
        String text = new String(content, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '﻿') {
            text = text.substring(1);
        }
        CSVFormat csv = CSVFormat.DEFAULT.builder().setDelimiter(format.delimiter()).setHeader().setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true).setAllowMissingColumnNames(true).get();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), csv)) {
            List<String> headers = parser.getHeaderNames();
            List<String> missing = format.requiredHeaders().stream().filter(h -> !headers.contains(h)).toList();
            if (!missing.isEmpty()) {
                throw new ApiException.BadRequest("IMPORT_BAD_FORMAT", "The file does not look like a valid extract for " + format.kind()
                        + ". Missing headers: " + missing + ".");
            }
            for (CSVRecord rec : parser) {
                int rowNo = (int) rec.getRecordNumber() + 1;   // linha 1 = cabeçalho
                if (!rec.isConsistent()) {
                    structural.add(new DiagnosticDraft(DiagnosticSeverity.ERROR, "INVALID_ROW",
                            "Linha com " + rec.size() + " colunas em vez de " + headers.size() + "; rejeitada.", rowNo, null, null,
                            Map.of("record", rec.toList().toString())));
                    continue;
                }
                Map<String, String> row = new LinkedHashMap<>();
                for (String h : headers) {
                    if (h != null && !h.isEmpty()) {
                        row.put(h, rec.get(h));
                    }
                }
                rows.add(row);
                rowNumbers.add(rowNo);
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw new ApiException.BadRequest("IMPORT_BAD_FORMAT", "Could not read the CSV file: " + e.getMessage());
        }
        if (rows.isEmpty() && structural.isEmpty()) {
            throw new ApiException.BadRequest("IMPORT_EMPTY", "The CSV file contains no data rows.");
        }
    }

    private String toJson(Map<String, Object> map) {
        return json.writeValueAsString(map);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
