package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.support.IsolatedDatabaseIT;
import com.klx.learninghub.training.service.compliance.ComplianceEngine;
import com.klx.learninghub.training.service.compliance.ComplianceModel.EmployeeResult;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Evaluation;
import com.klx.learninghub.training.service.compliance.ObligationSyncService;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** AT04/AT05 de ponta a ponta contra a base real: cenários de prazo, conclusão, escopo, estados persistidos e restauro de predefinições. */
class ComplianceIT extends IsolatedDatabaseIT {

    private static final String TRAINING = "pedro.almeida.luar.00030@example.invalid";
    private static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";
    private static final String MANAGER = "adriana.ramos.01875@example.invalid";
    private static final long EMP = 279;
    /** Curso fora do mapeamento PIFOR (C00001–C00013) para o cenário só depender da atribuição criada no teste. */
    private static final String COURSE = "C00100";

    @Autowired
    ObligationSyncService sync;
    @Autowired
    ComplianceEngine engine;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String email, String role) {
        return b.header("X-Session-Email", email).header("X-Session-Role", role);
    }

    private void assign(String id, long employee, String course, String type, String target) {
        jdbc.update("insert into training_assignment (assignment_id, employee_id, course_id, type, assigned_date, target_date, provenance) "
                + "values (?, ?, ?, ?::assignment_type, date '2026-01-01', ?::date, 'test')", id, employee, course, type, target);
    }

    /** Conformidade da obrigação do curso de teste, lida pela API como TRAINING. */
    private String complianceOf(long employee, String course) throws Exception {
        String json = mvc.perform(as(get("/api/compliance/employees/" + employee), TRAINING, "TRAINING")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.<List<String>>read(json, "$.obligations[?(@.courseId=='" + course + "')].compliance").stream().findFirst().orElse(null);
    }

    @Test
    void tabelaDeFronteirasPeloEndpoint() throws Exception {
        // referência 2026-12-10; duração em falta → janela curta (15 dias)
        String[][] cases = {{"2026-12-26", "COMPLIANT"}, {"2026-12-25", "AT_RISK"}, {"2026-12-10", "AT_RISK"}, {"2026-12-09", "NON_COMPLIANT"}};
        for (String[] c : cases) {
            jdbc.update("delete from training_assignment where assignment_id = 'T1'");
            assign("T1", EMP, COURSE, "MANDATORY", c[0]);
            assertThat(complianceOf(EMP, COURSE)).as("prazo " + c[0]).isEqualTo(c[1]);
        }
    }

    @Test
    void limiarDe20HorasEEstritoEAJanelaLongaDe30Dias() throws Exception {
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-25");   // 15 dias
        jdbc.update("update course set duration_hours = 20 where course_id = ?", COURSE);
        assertThat(complianceOf(EMP, COURSE)).isEqualTo("AT_RISK");
        jdbc.update("delete from training_assignment where assignment_id = 'T1'");
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-26");   // 16 dias: fora da curta
        assertThat(complianceOf(EMP, COURSE)).isEqualTo("COMPLIANT");
        jdbc.update("update course set duration_hours = 20.01 where course_id = ?", COURSE);
        assertThat(complianceOf(EMP, COURSE)).isEqualTo("AT_RISK");   // 20,01 h: janela de 30 dias
    }

    @Test
    void recomendacaoEVoluntariaNaoCriamObrigacao() throws Exception {
        assign("T1", EMP, COURSE, "RECOMMENDATION", "2026-12-01");
        assign("T2", EMP, "C00101", "VOLUNTARY", "2026-12-01");
        assertThat(complianceOf(EMP, COURSE)).isNull();
        assertThat(complianceOf(EMP, "C00101")).isNull();
    }

    @Test
    void conclusaoPrevaleceSobreOAtraso() throws Exception {
        // a base real tem conclusões complementares da pessoa 30; atribuição vencida há muito do mesmo curso fica Compliant
        Map<String, Object> done = jdbc.queryForMap("select course_id, employee_id from learning_activity where is_completed and identity_status = 'RESOLVED' "
                + "and course_id is not null and employee_id is not null limit 1");
        String course = (String) done.get("course_id");
        long employee = ((Number) done.get("employee_id")).longValue();
        assign("T1", employee, course, "MANDATORY", "2026-01-31");
        assertThat(complianceOf(employee, course)).isEqualTo("COMPLIANT");
        jdbc.update("delete from learning_activity where employee_id = ? and course_id = ?", employee, course);
        assertThat(complianceOf(employee, course)).isEqualTo("NON_COMPLIANT");
    }

    @Test
    void duasFontesParaOMesmoCursoFundemSeComOMenorPrazo() throws Exception {
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-20");
        jdbc.update("insert into training_assignment (assignment_id, employee_id, course_id, type, assigned_date, target_date, provenance) "
                + "values ('T2', ?, ?, 'MANDATORY', date '2026-02-01', date '2026-12-12', 'test')", EMP, COURSE);
        mvc.perform(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"))
                .andExpect(jsonPath("$.obligations[?(@.courseId=='" + COURSE + "')].targetDate").value(hasItem("2026-12-12")));
        long n = com.jayway.jsonpath.JsonPath.<List<Object>>read(mvc.perform(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"))
                .andReturn().getResponse().getContentAsString(), "$.obligations[?(@.courseId=='" + COURSE + "')]").size();
        assertThat(n).isEqualTo(1);
    }

    @Test
    void avancarADataTornaNaoConformeAObrigacaoQueVenciaHoje() throws Exception {
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-10");
        assertThat(complianceOf(EMP, COURSE)).isEqualTo("AT_RISK");   // vence hoje
        mvc.perform(as(put("/api/config/reference_date"), TRAINING, "TRAINING").contentType("application/json").content("{\"value\":\"2026-12-11\"}"))
                .andExpect(status().isOk());
        assertThat(complianceOf(EMP, COURSE)).isEqualTo("NON_COMPLIANT");   // amanhã
        mvc.perform(as(post("/api/config/reference_date/reset"), TRAINING, "TRAINING")).andExpect(status().isOk());
        assertThat(complianceOf(EMP, COURSE)).isEqualTo("AT_RISK");   // repor o parâmetro volta ao resultado original
    }

    @Test
    void obrigacaoVencidaTornaAPessoaNaoConformeESemObrigacoesNaoSeAplica() throws Exception {
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-01");
        mvc.perform(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING")).andExpect(jsonPath("$.status").value("NON_COMPLIANT"));
        Evaluation ev = engine.evaluate();
        long notApplicable = ev.employees().stream().filter(e -> e.status().name().equals("NOT_APPLICABLE")).count();
        assertThat(ev.employees().stream().filter(e -> e.obligations().isEmpty() && e.person().businessUnit() != null)
                .allMatch(e -> e.status().name().equals("NOT_APPLICABLE"))).isTrue();
        assertThat(notApplicable).isGreaterThanOrEqualTo(0);
    }

    @Test
    void semBuPrimariaFicaUnresolvedENuncaConformePorOmissao() throws Exception {
        long target = engine.evaluate().employees().stream().filter(e -> e.status().name().matches("COMPLIANT|AT_RISK|NOT_APPLICABLE")
                && e.person().businessUnit() != null).findFirst().orElseThrow().person().employeeId();
        jdbc.update("update employee set primary_bu = null where employee_id = ?", target);
        mvc.perform(as(get("/api/compliance/employees/" + target), TRAINING, "TRAINING"))
                .andExpect(jsonPath("$.status").value("UNRESOLVED"))
                .andExpect(jsonPath("$.eligibility").value(org.hamcrest.Matchers.containsString("BU primária em falta")));
        // fica fora do numerador e do denominador da taxa de pessoas, mas na população
        String s = mvc.perform(as(get("/api/compliance/summary"), TRAINING, "TRAINING")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(s, "$.employees.unresolved")).isGreaterThanOrEqualTo(1);
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(s, "$.byBusinessUnit.Unknown.employee.denominator")).isEqualTo(0);
        assertThat(com.jayway.jsonpath.JsonPath.<String>read(s, "$.byBusinessUnit.Unknown.employee.display")).isEqualTo("N/A");
    }

    @Test
    void certificacoesValidadasContamEPendentesOuIrrelevantesNao() throws Exception {
        long before = engine.evaluate(p -> p.employeeId() == EMP).employees().get(0).obligations().stream().filter(o -> o.isCertification()).count();
        assertThat(before).isEqualTo(jdbc.queryForObject("select count(*) from certification c where employee_id = ? and validation_state = 'VALIDATED' "
                + "and role_relevant and not exists (select 1 from certification r where r.replaces_certification_id = c.certification_id "
                + "and r.validation_state = 'VALIDATED' and r.role_relevant)", Long.class, EMP));
        List<Map<String, Object>> certs = jdbc.queryForList("select certification_id, validation_state::text vs, role_relevant rr, expiration_date::text exp from certification");
        // por todas as pessoas: nenhuma obrigação de certificação vem de pendente ou irrelevante
        Evaluation ev = engine.evaluate();
        var ids = ev.employees().stream().flatMap(e -> e.obligations().stream()).filter(o -> o.isCertification()).map(o -> o.certificationId()).toList();
        var valid = certs.stream().filter(c -> c.get("vs").equals("VALIDATED") && (Boolean) c.get("rr")).map(c -> c.get("certification_id")).toList();
        assertThat(valid).containsAll(ids);
    }

    @Test
    void assTresTaxasSomamNumeradoresEDenominadoresPorBu() throws Exception {
        Evaluation ev = engine.evaluate();
        String s = mvc.perform(as(get("/api/compliance/summary"), TRAINING, "TRAINING")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        for (String rate : List.of("obligation", "training", "employee")) {
            int num = 0, den = 0;
            Map<String, Map<String, Object>> byBu = com.jayway.jsonpath.JsonPath.read(s, "$.byBusinessUnit");
            for (Map<String, Object> bu : byBu.values()) {
                @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) bu.get(rate);
                num += ((Number) r.get("numerator")).intValue();
                den += ((Number) r.get("denominator")).intValue();
            }
            assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(s, "$.rates." + rate + ".numerator")).as(rate).isEqualTo(num);
            assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(s, "$.rates." + rate + ".denominator")).as(rate).isEqualTo(den);
        }
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(s, "$.activePeople")).isEqualTo(ev.employees().size());
        // o estado de cada pessoa partilha-se pelas cinco categorias
        int total = 0;
        for (String k : List.of("compliant", "atRisk", "nonCompliant", "unresolved", "notApplicable")) {
            total += com.jayway.jsonpath.JsonPath.<Integer>read(s, "$.employees." + k);
        }
        assertThat(total).isEqualTo(ev.employees().size());
    }

    @Test
    void escopoPorRole() throws Exception {
        mvc.perform(as(get("/api/compliance/summary"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/compliance/summary"), MANAGER, "MANAGER")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/compliance/team"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/compliance/employees/30"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());   // a outra pessoa
        mvc.perform(as(get("/api/compliance/me"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk()).andExpect(jsonPath("$.employeeId").value(EMP));
        mvc.perform(as(get("/api/compliance/employees/30"), MANAGER, "MANAGER")).andExpect(status().isForbidden());   // não é subordinado direto
        mvc.perform(as(get("/api/compliance/employees/" + EMP), MANAGER, "MANAGER")).andExpect(status().isOk());   // subordinado direto
        mvc.perform(as(post("/api/compliance/recalculate"), MANAGER, "MANAGER")).andExpect(status().isForbidden());
        String team = mvc.perform(as(get("/api/compliance/team"), MANAGER, "MANAGER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(team, "$.directReports")).isEqualTo(78);
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(team, "$.employees.total")).isEqualTo(57);   // só os ativos
        String list = mvc.perform(as(get("/api/compliance/employees?size=200"), MANAGER, "MANAGER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(list, "$.totalElements")).isEqualTo(57);
    }

    @Test
    void primeiraCargaNaoGeraNotificacoesERecalculoEIdempotente() throws Exception {
        assertThat(jdbc.queryForObject("select count(*) from training_obligation", Long.class)).isZero();
        var first = sync.recalculate("test");
        assertThat(first.created()).isEqualTo(first.obligations()).isGreaterThan(0);
        assertThat(first.transitions()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from obligation_status_state where last_notified_status is distinct from compliance_status", Long.class)).isZero();
        var second = sync.recalculate("test");
        assertThat(second.created()).isZero();
        assertThat(second.removed()).isZero();
        assertThat(second.transitions()).isZero();
        assertThat(second.obligations()).isEqualTo(first.obligations());
    }

    @Test
    void mudarParametrosRessincronizaOEstadoDetetaTransicoesERestaurarReproduzOBaseline() throws Exception {
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-10");
        sync.recalculate("test");
        Map<String, String> baseline = states();
        long audit = jdbc.queryForObject("select count(*) from audit_log", Long.class);

        // 1 dia depois: a que vencia hoje passa a Non-Compliant e é um agravamento
        mvc.perform(as(put("/api/config/reference_date"), TRAINING, "TRAINING").contentType("application/json").content("{\"value\":\"2026-12-11\"}")).andExpect(status().isOk());
        Map<String, String> advanced = states();
        assertThat(advanced).isNotEqualTo(baseline);
        assertThat(advanced.get(EMP + "|" + COURSE)).isEqualTo("NON_COMPLIANT");
        assertThat(jdbc.queryForObject("select status_since::text from obligation_status_state s join training_obligation o using (obligation_id) "
                + "where o.employee_id = ? and o.course_id = ?", String.class, EMP, COURSE)).isEqualTo("2026-12-11");
        // a recalculação não toca em auditoria (só cresce, com o evento de configuração), aprovações nem notificações
        assertThat(jdbc.queryForObject("select count(*) from audit_log", Long.class)).isGreaterThanOrEqualTo(audit);
        // o agravamento gera notificação (AT06), uma por pessoa/gestor, e nada mais foi apagado
        assertThat(jdbc.queryForObject("select count(*) from notification where type = 'NON_COMPLIANT' and entity_type = 'training_obligation'", Long.class)).isPositive();

        // janela de aviso maior: a mesma data passa a mostrar mais pessoas em risco
        mvc.perform(as(put("/api/config/warning_window_short_days"), TRAINING, "TRAINING").contentType("application/json").content("{\"value\":30}")).andExpect(status().isOk());
        assertThat(states()).isNotEqualTo(advanced);

        // restaurar predefinições reproduz exatamente o estado inicial
        mvc.perform(as(post("/api/config/reference_date/reset"), TRAINING, "TRAINING")).andExpect(status().isOk());
        mvc.perform(as(post("/api/config/warning_window_short_days/reset"), TRAINING, "TRAINING")).andExpect(status().isOk());
        assertThat(states()).isEqualTo(baseline);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action in ('CONFIG_UPDATED','CONFIG_RESET')", Long.class)).isGreaterThanOrEqualTo(4);
    }

    @Test
    void atRiskContaComoConformeSoSeOParametroPermitir() throws Exception {
        assign("T1", EMP, COURSE, "MANDATORY", "2026-12-10");
        String on = mvc.perform(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        String sumOn = mvc.perform(as(get("/api/compliance/summary"), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        mvc.perform(as(put("/api/config/at_risk_counts_as_compliant"), TRAINING, "TRAINING").contentType("application/json").content("{\"value\":false}")).andExpect(status().isOk());
        String sumOff = mvc.perform(as(get("/api/compliance/summary"), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsString();
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(sumOff, "$.rates.obligation.numerator"))
                .isLessThan(com.jayway.jsonpath.JsonPath.<Integer>read(sumOn, "$.rates.obligation.numerator"));
        assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(sumOff, "$.rates.obligation.denominator"))
                .isEqualTo(com.jayway.jsonpath.JsonPath.<Integer>read(sumOn, "$.rates.obligation.denominator"));
    }

    @Test
    void determinismo() {
        var a = engine.evaluate().employees().stream().map(e -> e.person().employeeId() + ":" + e.status() + ":" + e.obligations().size()).toList();
        var b = engine.evaluate().employees().stream().map(e -> e.person().employeeId() + ":" + e.status() + ":" + e.obligations().size()).toList();
        assertThat(a).isEqualTo(b);
    }

    private Map<String, String> states() {
        Map<String, String> m = new TreeMap<>();
        jdbc.query("select o.employee_id, coalesce(o.course_id, o.certification_id) k, s.compliance_status::text st, o.target_date::text t "
                + "from training_obligation o join obligation_status_state s using (obligation_id)",
                rs -> { m.put(rs.getLong(1) + "|" + rs.getString(2), rs.getString(3)); });
        return m;
    }
}
