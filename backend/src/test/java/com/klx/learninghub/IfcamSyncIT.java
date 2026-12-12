package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** AT03: sincronização completa a 10/12/2026 com os nove movimentos, contra o diretório anterior fornecido. */
class IfcamSyncIT extends IsolatedDatabaseIT {

    private static final String TRAINING = "pedro.almeida.luar.00030@example.invalid";
    private static final String MANAGER = "adriana.ramos.01875@example.invalid";
    private static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String email, String role) {
        return b.header("X-Session-Email", email).header("X-Session-Role", role);
    }

    private long sync() throws Exception {
        String r = mvc.perform(as(post("/api/ifcam/sync"), TRAINING, "TRAINING")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(r, "$.runId")).longValue();
    }

    private byte[] bytes(String url) throws Exception {
        return mvc.perform(as(get(url), TRAINING, "TRAINING")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    private List<CSVRecord> parse(byte[] csv, char delimiter) throws Exception {
        String text = new String(csv, StandardCharsets.UTF_8);
        assertThat(text).startsWith("﻿");
        try (CSVParser p = CSVParser.parse(text.substring(1), CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).get())) {
            return p.getRecords();
        }
    }

    /** Alterações de um ExternalId num run: campo → [antes, depois]. */
    private Map<String, String[]> changesOf(long run, String externalId) throws Exception {
        String body = mvc.perform(as(get("/api/ifcam/runs/" + run + "/changes?size=500&externalId=" + externalId), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        Map<String, String[]> out = new HashMap<>();
        int n = JsonPath.<List<Object>>read(body, "$.items").size();
        for (int i = 0; i < n; i++) {
            out.put(JsonPath.read(body, "$.items[" + i + "].field"), new String[] {java.util.Objects.toString(JsonPath.read(body, "$.items[" + i + "].before"), ""), java.util.Objects.toString(JsonPath.read(body, "$.items[" + i + "].after"), "")});
        }
        return out;
    }

    private String action(long run, String externalId) throws Exception {
        String body = mvc.perform(as(get("/api/ifcam/runs/" + run + "/changes?size=1&externalId=" + externalId), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        return JsonPath.<List<String>>read(body, "$.items[*].action").stream().findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- os nove cenários

    @Test
    void osNoveMovimentosProduzemAsAlteracoesEsperadas() throws Exception {
        long run = sync();
        String summary = mvc.perform(as(get("/api/ifcam/runs/" + run), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(summary, "$.summary.movements[*].status")).hasSize(9).containsOnly("APPLIED");

        // M000 New Joiner → Added, ExternalId = NEW-<código>
        assertThat(action(run, "NEW-K999999")).isEqualTo("ADDED");
        Map<String, String[]> added = changesOf(run, "NEW-K999999");
        assertThat(added.get("*")[0]).isEmpty();
        assertThat(added.get("*")[1]).contains("\"Mail\":\"aurora.vale.99999@example.invalid\"", "\"Language!\":\"2\"", "\"OptionalEnumField4#\":\"1\"", "\"Import_DomainExternalId\":\"462\"");
        assertThat(JsonPath.<Map<String, Object>>read(added.get("*")[1], "$")).hasSize(28);

        // M001 Departure → Removed, linha anterior completa em Before
        assertThat(action(run, "I9000146")).isEqualTo("REMOVED");
        assertThat(changesOf(run, "I9000146").get("*")[0]).contains("\"ExternalId\":\"I9000146\"", "tiago.almeida.00002@example.invalid");

        // M002 Internalization → preserva o ExternalId e muda identidade/código/categoria/data/PIFOR
        Map<String, String[]> m2 = changesOf(run, "I9000278");
        assertThat(m2.keySet()).contains("Login", "Mail", "Code", "Category", "JobStartedOn#", "OptionalField4#");
        assertThat(m2.get("Mail")[1]).isEqualTo("catarina.almeida.00045.int@example.invalid");
        assertThat(m2.get("Code")).containsExactly("X000045", "K000045");
        assertThat(m2.get("Category")).containsExactly("KLx_Ext", "KLx_Int");
        assertThat(m2.get("JobStartedOn#")[1]).isEqualTo("02/12/2026");   // a data de internalização vence a de entrada
        assertThat(action(run, "NEW-K000045")).isNull();   // continua a ser a mesma pessoa

        // M003 Manager Change → o gestor passa a ser Pedro (I9000035)
        assertThat(changesOf(run, "I9000100").get("ManagerExternalId#")[1]).isEqualTo("I9000035");

        // M004 BU Change → estrutura e PIFOR
        Map<String, String[]> m4 = changesOf(run, "I9000021");
        assertThat(m4.get("Structures.Structure.ExternalId")).containsExactly("KLx_LCL", "KLx_CACIB");
        assertThat(m4).containsKey("OptionalField4#");

        // M005 Employee Data Change → cargo atual
        assertThat(changesOf(run, "I9000028").get("PositionTitle")[1]).isEqualTo("Senior Synthetic Specialist");

        // M006 Internal Mobility → estrutura, cargo e gestor fornecidos
        Map<String, String[]> m6 = changesOf(run, "I9000027");
        assertThat(m6.get("Structures.Structure.ExternalId")[1]).isEqualTo("KLx_CACIB");
        assertThat(m6.get("PositionTitle")[1]).isEqualTo("Synthetic Mobility Lead");
        assertThat(m6.get("ManagerExternalId#")[1]).isEqualTo("I9000035");

        // M007 PIFOR Recalculation → só estrutura e códigos (a linha de controlo bate com o diretório anterior no resto)
        assertThat(changesOf(run, "I9000037").keySet()).containsExactlyInAnyOrder("Structures.Structure.ExternalId", "OptionalField4#");

        // M008 Unchanged → nenhuma diferença de negócio
        assertThat(changesOf(run, "I9000036")).isEmpty();
        assertThat(JsonPath.<Integer>read(summary, "$.summary.counts.removed")).isGreaterThanOrEqualTo(1);
    }

    @Test
    void cadaAlteracaoLigaSeAoMovimentoQueAOriginou() throws Exception {
        long run = sync();
        String body = mvc.perform(as(get("/api/ifcam/runs/" + run + "/changes?size=500&externalId=I9000021"), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.items[*].movementId")).containsOnly("M004");
    }

    // ---------------------------------------------------------------- contrato de saída

    @Test
    void contratoExatoDas28ColunasEFormatosDeSaida() throws Exception {
        long run = sync();
        byte[] csv = bytes("/api/ifcam/runs/" + run + "/export.csv");
        String text = new String(csv, StandardCharsets.UTF_8);
        assertThat(csv[0] & 0xFF).isEqualTo(0xEF);   // BOM UTF-8
        assertThat(csv[1] & 0xFF).isEqualTo(0xBB);
        assertThat(csv[2] & 0xFF).isEqualTo(0xBF);
        assertThat(text).contains("\r\n").doesNotContainPattern("[^\r]\n");   // CRLF em todas as linhas
        List<CSVRecord> rows = parse(csv, ';');
        List<String> header = new ArrayList<>(rows.get(0).getParser().getHeaderNames());
        assertThat(header).hasSize(28);
        assertThat(header).containsExactlyElementsOf(jdbc.queryForList("select column_name from ifcam_output_column order by position", String.class));
        assertThat(header).containsSubsequence("ExternalId", "Login", "Mail", "Structures.Structure.ExternalId", "JobStartedOn#", "ManagerExternalId#", "PasswordClear!",
                "Language!", "OptionalField4#", "OptionalEnumField4#", "OptionalField5", "ImportName");
        Set<String> dates = Set.of("JobStartedOn#", "BornOn", "DomainStartedOn#", "StartedOn#", "FinishedOn#");
        for (CSVRecord r : rows) {
            assertThat(r.size()).as(r.get(0)).isEqualTo(28);
            for (String d : dates) {
                assertThat(r.get(d)).as(r.get(0) + " " + d).matches("|\\d{2}/\\d{2}/\\d{4}");
            }
            assertThat(r.get("Category")).isIn("KLx_Int", "KLx_Ext");
            assertThat(r.get("PasswordClear!")).isEmpty();
            assertThat(r.get("OptionalField5")).isEmpty();
            assertThat(r.get("ImportName")).isEqualTo("Generic");
            assertThat(r.get("Language!")).isIn("1", "2");
            assertThat(r.get("OptionalEnumField4#")).isIn("", "0", "1");
        }
    }

    @Test
    void changeReportTemOContratoDoFd() throws Exception {
        long run = sync();
        byte[] csv = bytes("/api/ifcam/runs/" + run + "/change-report.csv");
        assertThat(new String(csv, StandardCharsets.UTF_8)).startsWith("﻿ExternalId,Action,Field,Before,After\r\n");
        List<CSVRecord> rows = parse(csv, ',');
        assertThat(rows.get(0).getParser().getHeaderNames()).containsExactly("ExternalId", "Action", "Field", "Before", "After");
        for (CSVRecord r : rows) {
            assertThat(r.get("Action")).isIn("Added", "Removed", "Modified");
            if (r.get("Action").equals("Modified")) {
                assertThat(r.get("Field")).isNotEqualTo("*");
                assertThat(r.get("Before")).isNotEqualTo(r.get("After"));   // uma linha por campo realmente alterado
            } else {
                assertThat(r.get("Field")).isEqualTo("*");
                String json = r.get("Action").equals("Added") ? r.get("After") : r.get("Before");
                assertThat(JsonPath.<Map<String, Object>>read(json, "$")).hasSize(28);
                assertThat(r.get("Action").equals("Added") ? r.get("Before") : r.get("After")).isEmpty();
            }
        }
        // sem linha para quem não mudou
        assertThat(rows.stream().anyMatch(r -> r.get("ExternalId").equals("I9000036"))).isFalse();
    }

    @Test
    void ordemSobreviventesOriginaisDepoisNovosOrdenados() throws Exception {
        long run = sync();
        List<CSVRecord> rows = parse(bytes("/api/ifcam/runs/" + run + "/export.csv"), ';');
        List<String> ids = rows.stream().map(r -> r.get("ExternalId")).toList();
        List<String> original = jdbc.queryForList("select external_id from ifcam_directory_previous order by row_order", String.class);
        List<String> survivors = ids.stream().filter(i -> !i.startsWith("NEW-")).toList();
        List<String> expected = new ArrayList<>(original);
        expected.retainAll(survivors);
        assertThat(survivors).containsExactlyElementsOf(expected);
        List<String> news = ids.stream().filter(i -> i.startsWith("NEW-")).toList();
        assertThat(news).isSorted();
        assertThat(ids.subList(ids.size() - news.size(), ids.size())).containsExactlyElementsOf(news);   // novos no fim
        assertThat(ids).doesNotHaveDuplicates();
    }

    @Test
    void referenciasDeGestorValidasSemAutoLigacoesNemCiclos() throws Exception {
        long run = sync();
        List<CSVRecord> rows = parse(bytes("/api/ifcam/runs/" + run + "/export.csv"), ';');
        Map<String, String> manager = new HashMap<>();
        rows.stream().forEach(r -> manager.put(r.get("ExternalId"), r.get("ManagerExternalId#")));
        for (var e : manager.entrySet()) {
            if (!e.getValue().isEmpty()) {
                assertThat(manager).as("gestor de " + e.getKey()).containsKey(e.getValue());
                assertThat(e.getValue()).isNotEqualTo(e.getKey());
            }
            Set<String> seen = new HashSet<>();
            String cur = e.getKey();
            while (cur != null && !cur.isEmpty()) {
                assertThat(seen.add(cur)).as("ciclo a partir de " + e.getKey()).isTrue();
                cur = manager.get(cur);
            }
        }
        // nunca um gestor saído do diretório (Tiago, removido)
        assertThat(manager.values()).doesNotContain("I9000146");
    }

    // ---------------------------------------------------------------- repetição e idempotência

    @Test
    void repetirAExecucaoReproduzOMesmoResultadoSemAcumular() throws Exception {
        long run1 = sync();
        long prevCount = jdbc.queryForObject("select count(*) from ifcam_directory_previous", Long.class);
        String prevHash = jdbc.queryForObject("select md5(string_agg(fields::text, '' order by row_order)) from ifcam_directory_previous", String.class);
        long employees = jdbc.queryForObject("select count(*) from employee", Long.class);
        long movements = jdbc.queryForObject("select count(*) from employee_movement where applied_at is not null", Long.class);
        long audit = jdbc.queryForObject("select count(*) from audit_log where action = 'MOVEMENT_APPLIED'", Long.class);

        long run2 = sync();
        assertThat(run2).isGreaterThan(run1);
        String s1 = mvc.perform(as(get("/api/ifcam/runs/" + run1), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        String s2 = mvc.perform(as(get("/api/ifcam/runs/" + run2), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(s2, "$.summary.contentHash")).isEqualTo(JsonPath.<String>read(s1, "$.summary.contentHash"));
        assertThat(JsonPath.<Object>read(s2, "$.summary.counts")).isEqualTo(JsonPath.<Object>read(s1, "$.summary.counts"));
        assertThat(bytes("/api/ifcam/runs/" + run2 + "/export.csv")).isEqualTo(bytes("/api/ifcam/runs/" + run1 + "/export.csv"));
        assertThat(bytes("/api/ifcam/runs/" + run2 + "/change-report.csv")).isEqualTo(bytes("/api/ifcam/runs/" + run1 + "/change-report.csv"));
        // nada acumulou: o diretório anterior, as pessoas e os movimentos aplicados são os mesmos; o 2.º run não reaplicou movimentos
        assertThat(jdbc.queryForObject("select count(*) from ifcam_directory_previous", Long.class)).isEqualTo(prevCount);
        assertThat(jdbc.queryForObject("select md5(string_agg(fields::text, '' order by row_order)) from ifcam_directory_previous", String.class)).isEqualTo(prevHash);
        assertThat(jdbc.queryForObject("select count(*) from employee", Long.class)).isEqualTo(employees);
        assertThat(jdbc.queryForObject("select count(*) from employee_movement where applied_at is not null", Long.class)).isEqualTo(movements);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'MOVEMENT_APPLIED'", Long.class)).isEqualTo(audit);
        assertThat(JsonPath.<List<String>>read(s2, "$.summary.movements[*].status")).containsOnly("ALREADY_APPLIED");
        assertThat(jdbc.queryForObject("select count(*) from notification", Long.class)).isZero();
    }

    @Test
    void semAplicarMovimentosOsMovimentosFicamPendentes() throws Exception {
        mvc.perform(as(post("/api/ifcam/sync?applyMovements=false"), TRAINING, "TRAINING")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from employee_movement where applied_at is not null", Long.class)).isZero();
    }

    @Test
    void exececoesESchemaFicamNosDiagnosticosForaDoRelatorioDeNegocio() throws Exception {
        long run = sync();
        String body = mvc.perform(as(get("/api/ifcam/runs/" + run), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(body, "$.summary.exceptionsByCode.ABSENT_FROM_HR")).isEqualTo(13);
        assertThat(JsonPath.<Integer>read(body, "$.summary.exceptionsByCode.UNKNOWN_BU")).isEqualTo(1);
        assertThat(JsonPath.<List<String>>read(body, "$.summary.schemaNormalization.renamedHeaders")).hasSize(8).contains("Email → Mail", "OptionalEnumField42 → OptionalEnumField4#");
        assertThat(JsonPath.<List<String>>read(body, "$.summary.schemaNormalization.defaultedColumns")).containsExactlyInAnyOrder("OptionalField5", "ImportName");
        // os renomeados de cabeçalho não contam como alteração de negócio
        String report = mvc.perform(as(get("/api/ifcam/runs/" + run + "/changes?field=Mail&size=500"), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(report, "$.totalElements")).isEqualTo(1);   // só a internalização muda o email
        // novo com BU desconhecida → quarentena, nunca no diretório
        String q = mvc.perform(as(get("/api/ifcam/runs/" + run + "/quarantine"), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(q, "$[*].reason")).containsExactly("UNKNOWN_BU");
        assertThat(parse(bytes("/api/ifcam/runs/" + run + "/export.csv"), ';').stream().anyMatch(r -> r.get(0).equals("NEW-K001057"))).isFalse();
        // preservados mantêm a linha original
        assertThat(parse(bytes("/api/ifcam/runs/" + run + "/export.csv"), ';').stream().anyMatch(r -> r.get(0).equals("I9000006"))).isTrue();
    }

    // ---------------------------------------------------------------- acesso

    @Test
    void soATrainingExecutaEConsulta() throws Exception {
        for (String[] s : new String[][] {{EMPLOYEE, "EMPLOYEE"}, {MANAGER, "MANAGER"}}) {
            mvc.perform(as(post("/api/ifcam/sync"), s[0], s[1])).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/ifcam/runs"), s[0], s[1])).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/ifcam/columns"), s[0], s[1])).andExpect(status().isForbidden());
        }
        mvc.perform(as(get("/api/ifcam/runs/999"), TRAINING, "TRAINING")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from ifcam_sync_run", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from employee_movement where applied_at is not null", Long.class)).isZero();
    }

    @Test
    void execucaoFicaAuditada() throws Exception {
        sync();
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'IFCAM_SYNC_RUN'", Long.class)).isEqualTo(1);
    }
}
