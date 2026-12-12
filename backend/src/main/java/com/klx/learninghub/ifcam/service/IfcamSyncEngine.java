package com.klx.learninghub.ifcam.service;

import com.klx.learninghub.people.service.HrDirectoryFacts.BuStructure;
import com.klx.learninghub.people.service.HrDirectoryFacts.HrPerson;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Sincronização completa do diretório IFCAM (AT03, FD 3.5) como função PURA: dado o diretório anterior, o RH e os parâmetros, devolve o
 * novo diretório (28 colunas), o relatório de alterações campo a campo, a quarentena e as exceções. Sem banco, sem relógio: repetir a
 * execução com os mesmos dados dá exatamente o mesmo resultado (idempotência). Nada aqui altera o RH nem o diretório anterior.
 */
public final class IfcamSyncEngine {

    public static final String PIFOR_COLUMN = "OptionalField4#";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public record PrevRow(String externalId, int order, Map<String, String> fields) {
    }

    /** Parâmetros editáveis (AT05): domínio, prefixo de novos ExternalId e língua por defeito. */
    public record Params(LocalDate referenceDate, String domainExternalId, String newIdPrefix, String defaultLanguage) {
    }

    public interface PiforLookup {
        /** Códigos aplicáveis (já ordenáveis); lista vazia = sem correspondência. */
        List<String> codes(boolean internal, String primaryBu, String hrRole);
    }

    public record Input(List<String> columns, List<PrevRow> previous, List<HrPerson> hr, Map<String, BuStructure> businessUnits, Params params,
                        PiforLookup pifor, Function<String, Optional<Long>> resolveEmail, Map<Long, String> movementByEmployee) {
    }

    public record ExportRow(int order, String externalId, Long employeeId, Map<String, String> fields) {
    }

    public enum Action { ADDED, REMOVED, MODIFIED }

    public record Change(String externalId, Action action, String field, String before, String after, String movementId) {
    }

    public record Quarantine(String externalId, Long employeeId, String reason, Map<String, String> fields) {
    }

    public record Exception(String code, String externalId, Long employeeId, String detail) {
    }

    public record Result(List<ExportRow> rows, List<Change> changes, List<Quarantine> quarantine, List<Exception> exceptions, Map<String, Integer> counts) {
    }

    private IfcamSyncEngine() {
    }

    // =============================================================== algoritmo

    public static Result run(Input in) {
        LocalDate ref = in.params().referenceDate();
        List<String> cols = in.columns();
        Map<String, HrPerson> hrByExt = new HashMap<>();
        Map<Long, HrPerson> hrById = new HashMap<>();
        for (HrPerson p : in.hr()) {
            hrById.put(p.employeeId(), p);
            if (p.ifcamExternalId() != null) {
                hrByExt.put(p.ifcamExternalId(), p);
            }
        }
        List<Exception> exceptions = new ArrayList<>();
        List<Quarantine> quarantine = new ArrayList<>();
        Set<String> previousIds = new HashSet<>();
        in.previous().forEach(p -> previousIds.add(p.externalId()));

        // 1) Cada linha anterior: sobrevive (recalculada), é removida (saída) ou é preservada (ausente do RH / BU desconhecida)
        Map<String, Map<String, String>> kept = new LinkedHashMap<>();   // ExternalId → linha final (sem gestor resolvido)
        Map<String, Long> employeeOf = new HashMap<>();
        Set<String> recalculated = new HashSet<>();   // linhas que vieram do RH (o gestor é reavaliado)
        List<Change> changes = new ArrayList<>();
        Set<Long> linked = new HashSet<>();
        int removed = 0;
        int noPifor = 0;
        for (PrevRow prev : in.previous()) {
            HrPerson hr = hrByExt.get(prev.externalId());
            if (hr == null) {
                Optional<Long> byEmail = in.resolveEmail().apply(prev.fields().getOrDefault("Mail", ""));
                if (byEmail.isPresent() && hrById.containsKey(byEmail.get()) && hrById.get(byEmail.get()).ifcamExternalId() == null) {
                    hr = hrById.get(byEmail.get());   // ligação explícita pelo próprio diretório anterior
                }
            }
            if (hr == null) {
                Map<String, String> row = globalClears(copy(prev.fields(), cols));
                kept.put(prev.externalId(), row);
                exceptions.add(new Exception("ABSENT_FROM_HR", prev.externalId(), null, "Sem correspondência no RH e sem evidência de saída: linha preservada."));
                continue;
            }
            linked.add(hr.employeeId());
            employeeOf.put(prev.externalId(), hr.employeeId());
            if (hr.departedOn(ref)) {
                removed++;
                changes.add(new Change(prev.externalId(), Action.REMOVED, "*", json(cols, prev.fields()), "", movementOf(in, hr.employeeId())));
                continue;
            }
            BuStructure bu = hr.primaryBu() == null ? null : in.businessUnits().get(hr.primaryBu());
            if (bu == null) {
                kept.put(prev.externalId(), globalClears(copy(prev.fields(), cols)));
                exceptions.add(new Exception("UNKNOWN_BU", prev.externalId(), hr.employeeId(), "BU primária desconhecida: linha existente preservada, sem inventar estrutura."));
                continue;
            }
            Map<String, String> row = existingRow(prev.fields(), cols, hr, bu, in);
            if (row.get(PIFOR_COLUMN).isEmpty()) {
                noPifor++;
                exceptions.add(new Exception("NO_PIFOR_MATCH", prev.externalId(), hr.employeeId(), "Nenhuma regra PIFOR corresponde: lista vazia."));
            }
            kept.put(prev.externalId(), row);
            recalculated.add(prev.externalId());
        }

        // 2) Novos ingressos: ativos sem linha anterior
        Map<String, HrPerson> newcomers = new java.util.TreeMap<>();
        Map<String, List<HrPerson>> byGeneratedId = new HashMap<>();
        for (HrPerson hr : in.hr()) {
            if (linked.contains(hr.employeeId()) || hr.ifcamExternalId() != null || !hr.activeOn(ref)) {
                continue;
            }
            String code = hr.internalCode() != null ? hr.internalCode() : hr.externalCode();
            BuStructure bu = hr.primaryBu() == null ? null : in.businessUnits().get(hr.primaryBu());
            if (code == null) {
                quarantine.add(new Quarantine(null, hr.employeeId(), "MISSING_CODE", null));
                continue;
            }
            if (bu == null) {
                quarantine.add(new Quarantine(in.params().newIdPrefix() + code, hr.employeeId(), "UNKNOWN_BU", null));
                continue;
            }
            byGeneratedId.computeIfAbsent(in.params().newIdPrefix() + code, k -> new ArrayList<>()).add(hr);
        }
        for (Map.Entry<String, List<HrPerson>> e : byGeneratedId.entrySet()) {
            if (e.getValue().size() > 1 || previousIds.contains(e.getKey())) {   // rejeitar ExternalId gerados em conflito
                e.getValue().forEach(h -> quarantine.add(new Quarantine(e.getKey(), h.employeeId(), "CONFLICTING_EXTERNAL_ID", null)));
            } else {
                newcomers.put(e.getKey(), e.getValue().get(0));
            }
        }
        for (Map.Entry<String, HrPerson> e : newcomers.entrySet()) {
            HrPerson hr = e.getValue();
            Map<String, String> row = newRow(e.getKey(), cols, hr, in.businessUnits().get(hr.primaryBu()), in);
            if (row.get(PIFOR_COLUMN).isEmpty()) {
                noPifor++;
                exceptions.add(new Exception("NO_PIFOR_MATCH", e.getKey(), hr.employeeId(), "Nenhuma regra PIFOR corresponde: lista vazia."));
            }
            kept.put(e.getKey(), row);
            employeeOf.put(e.getKey(), hr.employeeId());
            recalculated.add(e.getKey());
        }

        // 3) Gestores: gestor ativo com identidade no diretório final; senão PRM da BU; senão em branco + exceção
        Set<String> finalIds = kept.keySet();
        Map<Long, String> extByEmployee = new HashMap<>();
        employeeOf.forEach((ext, emp) -> {
            if (finalIds.contains(ext)) {
                extByEmployee.put(emp, ext);
            }
        });
        int fallbacks = 0;
        for (String ext : recalculated) {
            HrPerson hr = hrById.get(employeeOf.get(ext));
            String manager = "";
            HrPerson m = hr.managerId() == null ? null : hrById.get(hr.managerId());
            if (m != null && !m.departedOn(ref) && extByEmployee.containsKey(m.employeeId()) && !extByEmployee.get(m.employeeId()).equals(ext)) {
                manager = extByEmployee.get(m.employeeId());
            } else {
                String prm = in.businessUnits().get(hr.primaryBu()).prmFallbackExternalId();
                if (prm != null && !prm.equals(ext) && finalIds.contains(prm)) {
                    manager = prm;
                    fallbacks++;
                } else {
                    exceptions.add(new Exception("MANAGER_UNAVAILABLE", ext, hr.employeeId(), "Sem gestor utilizável nem PRM disponível: em branco."));
                }
            }
            kept.get(ext).put("ManagerExternalId#", manager);
        }

        // 4) Grafo de gestores: referências inexistentes, auto-ligações e ciclos (corta-se a aresta da linha mais antiga do ciclo)
        List<String> order = orderOf(in.previous(), kept.keySet(), newcomers.keySet());
        Map<String, Integer> rowIndex = new HashMap<>();
        for (int i = 0; i < order.size(); i++) {
            rowIndex.put(order.get(i), i);
        }
        int cycles = 0;
        for (String ext : order) {
            String mgr = kept.get(ext).get("ManagerExternalId#");
            if (mgr == null || mgr.isEmpty()) {
                continue;
            }
            if (mgr.equals(ext)) {
                kept.get(ext).put("ManagerExternalId#", "");
                exceptions.add(new Exception("MANAGER_SELF_LINK", ext, employeeOf.get(ext), "Auto-ligação removida."));
            } else if (!kept.containsKey(mgr)) {
                kept.get(ext).put("ManagerExternalId#", "");
                exceptions.add(new Exception("MANAGER_INVALID_REFERENCE", ext, employeeOf.get(ext), "Gestor " + mgr + " não existe no diretório final: referência limpa."));
            }
        }
        for (String start : order) {
            List<String> path = new ArrayList<>();
            Set<String> onPath = new HashSet<>();
            String cur = start;
            while (cur != null && !cur.isEmpty() && kept.containsKey(cur) && onPath.add(cur)) {
                path.add(cur);
                cur = kept.get(cur).get("ManagerExternalId#");
            }
            if (cur != null && onPath.contains(cur)) {
                List<String> cycle = path.subList(path.indexOf(cur), path.size());
                String earliest = cycle.stream().min(Comparator.comparingInt(rowIndex::get)).orElseThrow();
                exceptions.add(new Exception("MANAGER_CYCLE", earliest, employeeOf.get(earliest), "Ciclo " + String.join(" → ", cycle) + ": aresta da linha mais antiga removida."));
                kept.get(earliest).put("ManagerExternalId#", "");
                cycles++;
            }
        }

        // 5) Diretório final, relatório de alterações (campo a campo) e ordem
        List<ExportRow> rows = new ArrayList<>();
        int n = 1;
        for (String ext : order) {
            rows.add(new ExportRow(n++, ext, employeeOf.get(ext), kept.get(ext)));
        }
        int modifiedRows = 0;
        int unchanged = 0;
        Map<String, PrevRow> prevById = new HashMap<>();
        in.previous().forEach(p -> prevById.put(p.externalId(), p));
        List<Change> report = new ArrayList<>();
        for (PrevRow prev : in.previous()) {
            Map<String, String> now = kept.get(prev.externalId());
            if (now == null) {
                changes.stream().filter(c -> c.externalId().equals(prev.externalId()) && c.action() == Action.REMOVED).forEach(report::add);
                continue;
            }
            boolean any = false;
            for (String col : cols) {
                String before = normalize(col, prev.fields().get(col));
                String after = normalize(col, now.get(col));
                if (!before.equals(after)) {
                    report.add(new Change(prev.externalId(), Action.MODIFIED, col, before, after, movementOf(in, employeeOf.get(prev.externalId()))));
                    any = true;
                }
            }
            if (any) {
                modifiedRows++;
            } else {
                unchanged++;
            }
        }
        for (String ext : newcomers.keySet()) {
            report.add(new Change(ext, Action.ADDED, "*", "", json(cols, kept.get(ext)), movementOf(in, employeeOf.get(ext))));
        }

        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("previousRows", in.previous().size());
        counts.put("exportedRows", rows.size());
        counts.put("added", newcomers.size());
        counts.put("removed", removed);
        counts.put("modifiedRows", modifiedRows);
        counts.put("unchangedRows", unchanged);
        counts.put("changeReportRows", report.size());
        counts.put("quarantined", quarantine.size());
        counts.put("exceptions", exceptions.size());
        counts.put("managerFallbacks", fallbacks);
        counts.put("managerCyclesCut", cycles);
        counts.put("noPiforMatch", noPifor);
        return new Result(rows, report, quarantine, exceptions, counts);
    }

    private static String movementOf(Input in, Long employeeId) {
        return employeeId == null ? null : in.movementByEmployee().get(employeeId);
    }

    // =============================================================== construção das linhas

    private static Map<String, String> existingRow(Map<String, String> prev, List<String> cols, HrPerson hr, BuStructure bu, Input in) {
        Map<String, String> row = copy(prev, cols);
        String email = hr.primaryEmail();
        row.put("Login", email);
        row.put("Mail", email);
        String[] names = splitName(hr.fullName());
        putIfNotBlank(row, "FirstName", names[0]);
        putIfNotBlank(row, "LastName", names[1]);
        putIfNotBlank(row, "Code", code(hr));
        row.put("Category", hr.internal() ? "KLx_Int" : "KLx_Ext");
        row.put("Structures.Structure.ExternalId", bu.ifcamStructure());
        putIfNotBlank(row, "PositionTitle", hr.jobTitle());
        LocalDate start = hr.internalizationDate() != null ? hr.internalizationDate() : hr.entryDate();   // internalização antes da entrada
        if (start != null) {
            row.put("JobStartedOn#", DATE.format(start));
        }
        row.put(PIFOR_COLUMN, pifor(in, hr));
        String lang = row.getOrDefault("Language!", "").trim();
        row.put("Language!", lang.equals("1") || lang.equals("2") ? lang : in.params().defaultLanguage());
        row.put("OptionalEnumField4#", row.getOrDefault("OptionalEnumField4#", "").trim());   // preservado tal como está, mesmo vazio
        if (row.getOrDefault("Import_CodeProfils", "").isBlank()) {
            row.put("Import_CodeProfils", "Apprenant");
        }
        if (row.getOrDefault("Import_DomainExternalId", "").isBlank()) {
            row.put("Import_DomainExternalId", in.params().domainExternalId());
        }
        return globalClears(row);
    }

    private static Map<String, String> newRow(String ext, List<String> cols, HrPerson hr, BuStructure bu, Input in) {
        Map<String, String> row = new LinkedHashMap<>();
        cols.forEach(c -> row.put(c, ""));
        String[] names = splitName(hr.fullName());
        row.put("ExternalId", ext);
        row.put("Login", hr.primaryEmail());
        row.put("Mail", hr.primaryEmail());
        row.put("FirstName", names[0]);
        row.put("LastName", names[1]);
        row.put("Import_DomainExternalId", in.params().domainExternalId());
        row.put("Structures.Structure.ExternalId", bu.ifcamStructure());
        row.put("Import_CodeProfils", "Apprenant");
        String sex = "Male".equalsIgnoreCase(hr.gender()) ? "1" : "Female".equalsIgnoreCase(hr.gender()) ? "2" : "";
        row.put("Prefix", sex);
        row.put("Gender", sex);
        row.put("PositionTitle", hr.jobTitle() == null ? "" : hr.jobTitle());
        LocalDate start = hr.internalizationDate() != null ? hr.internalizationDate() : hr.entryDate();
        row.put("JobStartedOn#", start == null ? "" : DATE.format(start));
        row.put("Category", hr.internal() ? "KLx_Int" : "KLx_Ext");
        row.put("Code", code(hr));
        row.put("BornOn", hr.dateOfBirth() == null ? "" : DATE.format(hr.dateOfBirth()));
        row.put("Language!", "2");
        row.put(PIFOR_COLUMN, pifor(in, hr));
        row.put("OptionalEnumField4#", "1");
        return globalClears(row);
    }

    /** Regras que valem para todas as linhas exportadas: sem palavra-passe, sem OptionalField5, ImportName Generic. */
    private static Map<String, String> globalClears(Map<String, String> row) {
        row.put("PasswordClear!", "");
        row.put("OptionalField5", "");
        row.put("ImportName", "Generic");
        return row;
    }

    private static String pifor(Input in, HrPerson hr) {
        return String.join("|", new TreeSet<>(in.pifor().codes(hr.internal(), hr.primaryBu(), hr.hrRole())));
    }

    private static String code(HrPerson hr) {
        return hr.internalCode() != null ? hr.internalCode() : hr.externalCode() == null ? "" : hr.externalCode();
    }

    private static String[] splitName(String full) {
        String[] parts = full == null ? new String[0] : full.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return new String[] {"", ""};
        }
        return new String[] {parts[0], String.join(" ", Arrays.copyOfRange(parts, 1, parts.length))};
    }

    private static void putIfNotBlank(Map<String, String> row, String col, String value) {
        if (value != null && !value.isBlank()) {
            row.put(col, value.trim());
        }
    }

    private static Map<String, String> copy(Map<String, String> src, List<String> cols) {
        Map<String, String> row = new LinkedHashMap<>();
        for (String c : cols) {
            String v = src.get(c);
            row.put(c, v == null ? "" : v.trim());
        }
        return row;
    }

    /** Sobreviventes pela ordem original; os novos acrescentam-se ordenados lexicalmente por ExternalId. */
    private static List<String> orderOf(List<PrevRow> previous, Set<String> keptIds, Set<String> newIds) {
        List<String> order = new ArrayList<>();
        for (PrevRow p : previous) {
            if (keptIds.contains(p.externalId())) {
                order.add(p.externalId());
            }
        }
        newIds.stream().sorted().forEach(order::add);
        return order;
    }

    // =============================================================== comparação e serialização

    /** Valor normalizado para comparar: sem espaços; as listas PIFOR sem repetições e ordenadas. */
    static String normalize(String column, String value) {
        String v = value == null ? "" : value.trim();
        if (PIFOR_COLUMN.equals(column)) {
            TreeSet<String> codes = new TreeSet<>();
            for (String t : v.split("\\|")) {
                if (!t.isBlank()) {
                    codes.add(t.trim());
                }
            }
            return String.join("|", codes);
        }
        return v;
    }

    /** Linha canónica como JSON, com as colunas pela ordem do contrato. */
    static String json(List<String> cols, Map<String, String> row) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(esc(cols.get(i))).append("\":\"").append(esc(normalize(cols.get(i), row.get(cols.get(i))))).append('"');
        }
        return sb.append('}').toString();
    }

    private static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
