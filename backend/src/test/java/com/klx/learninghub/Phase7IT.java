package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** AT07 (painéis de pessoas), AT13 (KPIs executivos) e AT14 (auditoria, rastreio e exportações) de ponta a ponta. */
class Phase7IT extends IsolatedDatabaseIT {

    private static final String TRAINING = "pedro.almeida.luar.00030@example.invalid";
    private static final String MANAGER = "adriana.ramos.01875@example.invalid";
    private static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";   // 279, gestor 1875
    private static final String FINANCE_EMAIL = TRAINING;   // o mesmo utilizador tem sessão FINANCE separada

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String email, String role) {
        return b.header("X-Session-Email", email).header("X-Session-Role", role);
    }

    private String body(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String kpis(String qs) throws Exception {
        return body(as(get("/api/kpis" + qs), TRAINING, "TRAINING"));
    }

    private double num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).doubleValue();
    }

    // ============================================================ AT13 — KPIs

    @Test
    void at13_osDezIndicadoresBatemCertoComOsDadosDeOrigem() throws Exception {
        String k = kpis("");
        // pedidos: distintos, criados no intervalo, todos os estados
        assertThat((long) num(k, "$.trainingRequests")).isEqualTo(jdbc.queryForObject("select count(distinct request_id) from training_request where request_date between '2026-01-01' and '2026-12-10'", Long.class));
        long approved = jdbc.queryForObject("select count(*) from training_request where state = 'APPROVED' and request_date between '2026-01-01' and '2026-12-10'", Long.class);
        long implemented = jdbc.queryForObject("""
                select count(*) from training_request r where r.state = 'APPROVED' and r.request_date between '2026-01-01' and '2026-12-10'
                  and exists (select 1 from learning_activity a where a.request_id = r.request_id
                              and (a.is_completed or coalesce(a.progress_percent,0) > 0 or coalesce(a.observed_hours,0) > 0))""", Long.class);
        assertThat((long) num(k, "$.approvedRequests")).isEqualTo(approved);
        assertThat((long) num(k, "$.implementedTrainings")).isEqualTo(implemented);
        assertThat((long) num(k, "$.implementationRate.numerator")).isEqualTo(implemented);
        assertThat((long) num(k, "$.implementationRate.denominator")).isEqualTo(approved);
        assertThat(num(k, "$.implementationRate.percent")).isEqualTo(Math.round(10000.0 * implemented / approved) / 100.0);
        // horas observadas: só pessoas ativas e identificadas; nunca a duração estimada
        BigDecimal hours = jdbc.queryForObject("""
                select coalesce(sum(a.observed_hours), 0) from learning_activity a join employee e on e.employee_id = a.employee_id
                where a.identity_status = 'RESOLVED' and a.activity_date between '2026-01-01' and '2026-12-10'
                  and e.is_active_flag and (e.entry_date is null or e.entry_date <= '2026-12-10') and (e.leave_date is null or e.leave_date > '2026-12-10')""", BigDecimal.class);
        assertThat(num(k, "$.totalTrainingHours.total")).isEqualTo(hours.setScale(4, java.math.RoundingMode.HALF_UP).doubleValue());
        // média = horas ÷ TODAS as pessoas ativas (incluindo quem não tem atividade)
        long active = (long) num(k, "$.activePeople");
        assertThat(active).isEqualTo(1246);
        assertThat(num(k, "$.averageTrainingHours.employees")).isEqualTo(active);
        assertThat(num(k, "$.averageTrainingHours.value")).isEqualTo(hours.divide(BigDecimal.valueOf(active), 20, java.math.RoundingMode.HALF_UP).setScale(4, java.math.RoundingMode.HALF_UP).doubleValue());
        // cursos distintos ≠ participações
        long records = jdbc.queryForObject("select count(*) from learning_activity where identity_status = 'RESOLVED'", Long.class);
        assertThat(num(k, "$.individualParticipations")).isLessThanOrEqualTo(records);
        assertThat(num(k, "$.distinctCourses")).isGreaterThan(0).isLessThanOrEqualTo(num(k, "$.individualParticipations"));
        // estados exclusivos somam o total de registos do intervalo
        double statusSum = num(k, "$.trainingStatus.COMPLETED") + num(k, "$.trainingStatus.NOT_COMPLETED") + num(k, "$.trainingStatus.IN_PROGRESS") + num(k, "$.trainingStatus.NOT_STARTED");
        assertThat(statusSum).isEqualTo(num(k, "$.totalTrainingHours.recordsWithHours") + num(k, "$.totalTrainingHours.recordsMissingHours"));
        // cobertura rotulada e sem tendências inventadas
        assertThat(JsonPath.<List<String>>read(k, "$.coverage[*].note")).isNotEmpty().allMatch(n -> n.contains("sem extrapolação") || n.contains("cobrem o intervalo"));
    }

    @Test
    void at13_aConformidadeDoKpiEIgualAoPainelDeConformidade() throws Exception {
        String k = kpis("");
        String c = body(as(get("/api/compliance/summary"), TRAINING, "TRAINING"));
        for (String r : List.of("obligation", "training", "employee")) {
            assertThat(num(k, "$.compliance.rates." + r + ".numerator")).isEqualTo(num(c, "$.rates." + r + ".numerator"));
            assertThat(num(k, "$.compliance.rates." + r + ".denominator")).isEqualTo(num(c, "$.rates." + r + ".denominator"));
        }
        assertThat(num(k, "$.compliance.activePeople")).isEqualTo(num(c, "$.activePeople"));
    }

    @Test
    void at13_filtrosSomamSeAEmpresaEOIntervaloExcluiPorDataDeAtividade() throws Exception {
        double total = num(kpis(""), "$.totalTrainingHours.total");
        double internal = num(kpis("?internal=true"), "$.totalTrainingHours.total");
        double external = num(kpis("?internal=false"), "$.totalTrainingHours.total");
        assertThat(internal + external).isCloseTo(total, org.assertj.core.data.Offset.offset(0.0002));
        assertThat(num(kpis("?internal=true"), "$.activePeople") + num(kpis("?internal=false"), "$.activePeople")).isEqualTo(1246);
        // as atividades do baseline são de novembro: um intervalo anterior deixa-as fora (a data de atividade manda, não o nome do ficheiro)
        String early = kpis("?from=2026-01-01&to=2026-10-31");
        assertThat(num(early, "$.totalTrainingHours.total")).isZero();
        assertThat(num(early, "$.individualParticipations")).isZero();
        assertThat(num(early, "$.distinctCourses")).isZero();
        // as horas passam a existir quando o intervalo inclui as datas (inclusivo nos extremos)
        String exact = kpis("?from=2026-11-25&to=2026-11-26");
        assertThat(num(exact, "$.totalTrainingHours.total")).isEqualTo(num(total(), "$.totalTrainingHours.total"));
    }

    private String total() throws Exception {
        return kpis("");
    }

    @Test
    void at13_denominadorZeroDaNAEZeroGenuinoNaoEFaltaDeDados() throws Exception {
        // pessoa ativa sem atividade nem pedidos: média = 0 (zero genuíno), taxa de implementação = N/A (denominador zero)
        long quiet = jdbc.queryForObject("""
                select e.employee_id from employee e where e.is_active_flag and e.primary_bu is not null
                  and not exists (select 1 from learning_activity a where a.employee_id = e.employee_id)
                  and not exists (select 1 from training_request r where r.employee_id = e.employee_id)
                order by e.employee_id limit 1""", Long.class);
        String k = kpis("?employeeId=" + quiet);
        assertThat(num(k, "$.activePeople")).isEqualTo(1);
        assertThat(num(k, "$.averageTrainingHours.value")).isZero();
        assertThat(num(k, "$.totalTrainingHours.total")).isZero();
        assertThat(JsonPath.<Object>read(k, "$.totalTrainingHours.note")).isNull();   // não há registos com horas em falta
        assertThat(JsonPath.<Object>read(k, "$.implementationRate.percent")).isNull();
        assertThat(JsonPath.<String>read(k, "$.implementationRate.display")).isEqualTo("N/A");
        // filtro que não corresponde a ninguém: a média é N/A, não zero
        String none = kpis("?businessUnit=NAO_EXISTE");
        assertThat(num(none, "$.activePeople")).isZero();
        assertThat(JsonPath.<Object>read(none, "$.averageTrainingHours.value")).isNull();
        assertThat(JsonPath.<String>read(none, "$.averageTrainingHours.display")).isEqualTo("N/A");
    }

    @Test
    void at13_horasEmFaltaFicamContadasEDistintasDeZero() throws Exception {
        jdbc.update("update learning_activity set observed_hours = null where activity_id in (select activity_id from learning_activity order by activity_id limit 3)");
        String k = kpis("");
        assertThat(num(k, "$.totalTrainingHours.recordsMissingHours")).isEqualTo(3);
        assertThat(JsonPath.<String>read(k, "$.totalTrainingHours.note")).contains("3 registos sem horas");
        // um registo com zero horas genuíno conta como participação mas não como em falta
        jdbc.update("update learning_activity set observed_hours = 0 where activity_id = (select min(activity_id) from learning_activity where observed_hours is null)");
        assertThat(num(kpis(""), "$.totalTrainingHours.recordsMissingHours")).isEqualTo(2);
    }

    @Test
    void at13_registosSemDataFicamForaDoIntervaloComDiagnostico() throws Exception {
        jdbc.update("update learning_activity set activity_date = null where activity_id in (select activity_id from learning_activity order by activity_id limit 4)");
        String k = kpis("");
        assertThat(num(k, "$.diagnostics.undatedRecordsExcluded")).isEqualTo(4);
        assertThat(num(k, "$.individualParticipations")).isLessThan(190);
    }

    @Test
    void at13_managerVeSoAEquipaEEmployeeEFinanceNaoTemKpis() throws Exception {
        String team = body(as(get("/api/kpis"), MANAGER, "MANAGER"));
        assertThat(JsonPath.<String>read(team, "$.scope")).isEqualTo("TEAM");
        assertThat(num(team, "$.activePeople")).isEqualTo(57);   // subordinados diretos ativos
        assertThat(num(team, "$.activePeople")).isLessThan(num(kpis(""), "$.activePeople"));
        mvc.perform(as(get("/api/kpis?employeeId=30"), MANAGER, "MANAGER")).andExpect(status().isForbidden());   // não é subordinado
        mvc.perform(as(get("/api/kpis?employeeId=279"), MANAGER, "MANAGER")).andExpect(status().isOk());
        mvc.perform(as(get("/api/kpis"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/kpis"), FINANCE_EMAIL, "FINANCE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/kpis?from=2026-12-10&to=2026-01-01"), TRAINING, "TRAINING")).andExpect(status().isBadRequest());
    }

    // ============================================================ AT07 — painéis

    @Test
    void at07_employeeVeOProprioEDeMaisNinguem() throws Exception {
        mvc.perform(as(get("/api/dashboard/me"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.compliance.employeeId").value(279))
                .andExpect(jsonPath("$.obligations").isArray()).andExpect(jsonPath("$.recommendations").isArray())
                .andExpect(jsonPath("$.certifications").isArray()).andExpect(jsonPath("$.platformAccess").isArray())
                .andExpect(jsonPath("$.history").isArray());
        mvc.perform(as(get("/api/dashboard/employees/2301"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/dashboard/team"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/dashboard/company"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
    }

    @Test
    void at07_painelMostraRecomendacoesEObrigacoesSeparadas() throws Exception {
        mvc.perform(as(post("/api/assignments").contentType("application/json").content("{\"courseId\":\"C00200\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}"), MANAGER, "MANAGER"))
                .andExpect(status().isCreated());
        mvc.perform(as(post("/api/assignments").contentType("application/json").content("{\"courseId\":\"C00201\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-01-31\",\"employeeIds\":[279]}"), TRAINING, "TRAINING"))
                .andExpect(status().isCreated());
        String d = body(as(get("/api/dashboard/me"), EMPLOYEE, "EMPLOYEE"));
        assertThat(JsonPath.<List<String>>read(d, "$.recommendations[*].courseId")).contains("C00200");
        assertThat(JsonPath.<List<String>>read(d, "$.obligations[*].courseId")).contains("C00201");
        assertThat(JsonPath.<List<String>>read(d, "$.obligations[*].type")).containsOnly("MANDATORY");
        assertThat(JsonPath.<List<String>>read(d, "$.recommendations[*].type")).containsOnly("RECOMMENDATION");
        // a recomendação não entra no denominador de conformidade
        assertThat(JsonPath.<List<String>>read(d, "$.compliance.obligations[*].courseId")).doesNotContain("C00200");
    }

    @Test
    void at07_managerVeSoSubordinadosEPodeLembrarComAuditoria() throws Exception {
        String t = body(as(get("/api/dashboard/team"), MANAGER, "MANAGER"));
        assertThat(num(t, "$.team.directReports")).isEqualTo(78);
        assertThat(JsonPath.<String>read(t, "$.reminderAction")).contains("/api/assignments/reminders");
        Set<Integer> reports = new HashSet<>(jdbc.queryForList("select employee_id::int from employee where manager_id = 1875", Integer.class));
        assertThat(JsonPath.<List<Integer>>read(t, "$.deadlines.overdue[*].employeeId")).isNotEmpty().allMatch(reports::contains);
        assertThat(JsonPath.<List<Integer>>read(t, "$.team.atRisk[*].employeeId")).allMatch(reports::contains);
        mvc.perform(as(get("/api/dashboard/employees/279"), MANAGER, "MANAGER")).andExpect(status().isOk());
        mvc.perform(as(get("/api/dashboard/employees/30"), MANAGER, "MANAGER")).andExpect(status().isForbidden());   // não é subordinado
        mvc.perform(as(get("/api/dashboard/company"), MANAGER, "MANAGER")).andExpect(status().isForbidden());
        // lembrete a um subordinado: visível ao destinatário e auditado
        mvc.perform(as(post("/api/assignments/reminders").contentType("application/json").content("{\"employeeId\":279,\"courseId\":\"C00200\"}"), MANAGER, "MANAGER")).andExpect(status().isOk());
        mvc.perform(as(get("/api/notifications?type=MANAGER_REMINDER"), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.totalElements").value(1));
        String mine = body(as(get("/api/audit/me?action=REMINDER_SENT"), MANAGER, "MANAGER"));
        assertThat(num(mine, "$.totalElements")).isEqualTo(1);
    }

    @Test
    void at07_trainingVeEmpresaBuEPopulacaoEAReconciliacaoFecha() throws Exception {
        String c = body(as(get("/api/dashboard/company"), TRAINING, "TRAINING"));
        assertThat(JsonPath.<Boolean>read(c, "$.reconciled")).isTrue();
        assertThat(JsonPath.<List<Boolean>>read(c, "$.reconciliation[*].ok")).hasSize(3).containsOnly(true);
        assertThat(num(c, "$.population.total")).isEqualTo(num(c, "$.company.activePeople"));
        assertThat(num(c, "$.internal.activePeople") + num(c, "$.external.activePeople")).isEqualTo(num(c, "$.company.activePeople"));
        // a soma das BU (inclui o bucket Unknown) reproduz a empresa; com filtro de BU continua a fechar
        String bu = body(as(get("/api/dashboard/company?businessUnit=CACIB"), TRAINING, "TRAINING"));
        assertThat(JsonPath.<Boolean>read(bu, "$.reconciled")).isTrue();
        mvc.perform(as(get("/api/dashboard/employees/279"), TRAINING, "TRAINING")).andExpect(status().isOk());
    }

    // ============================================================ AT14 — auditoria, rastreio e exportações

    @Test
    void at14_asNotificacoesFicamNoTrilho() throws Exception {
        mvc.perform(as(post("/api/assignments").contentType("application/json").content("{\"courseId\":\"C00200\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}"), MANAGER, "MANAGER"))
                .andExpect(status().isCreated());
        String a = body(as(get("/api/audit?action=NOTIFICATION_CREATED"), TRAINING, "TRAINING"));
        assertThat(num(a, "$.totalElements")).isEqualTo(1);
        assertThat(JsonPath.<String>read(a, "$.items[0].details.type")).isEqualTo("RECOMMENDATION");
        assertThat(num(a, "$.items[0].details.recipientEmployeeId")).isEqualTo(279);
        assertThat(JsonPath.<Object>read(a, "$.items[0].occurredAt")).isNotNull();
        assertThat(num(a, "$.items[0].actorEmployeeId")).isEqualTo(1875);
    }

    @Test
    void at14_filtraPorAtorEntidadePeriodoELote() throws Exception {
        mvc.perform(as(post("/api/assignments").contentType("application/json").content("{\"courseId\":\"C00200\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}"), MANAGER, "MANAGER"));
        String byActor = body(as(get("/api/audit?actorEmployeeId=1875"), TRAINING, "TRAINING"));
        assertThat(JsonPath.<List<Number>>read(byActor, "$.items[*].actorEmployeeId")).isNotEmpty().allMatch(n -> n.longValue() == 1875);
        String byEntity = body(as(get("/api/audit?entityType=notification"), TRAINING, "TRAINING"));
        assertThat(JsonPath.<List<String>>read(byEntity, "$.items[*].entityType")).isNotEmpty().containsOnly("notification");
        long batch = jdbc.queryForObject("select coalesce(min(import_batch_id), 0) from audit_log", Long.class);
        if (batch > 0) {
            assertThat(JsonPath.<List<Number>>read(body(as(get("/api/audit?importBatchId=" + batch), TRAINING, "TRAINING")), "$.items[*].importBatchId")).allMatch(n -> n.longValue() == batch);
        }
        assertThat(num(body(as(get("/api/audit?from=2099-01-01"), TRAINING, "TRAINING")), "$.totalElements")).isZero();
        assertThat(num(body(as(get("/api/audit?from=2000-01-01&to=2099-01-01"), TRAINING, "TRAINING")), "$.totalElements")).isGreaterThan(0);
        mvc.perform(as(get("/api/audit"), MANAGER, "MANAGER")).andExpect(status().isForbidden());   // a consulta geral é da Training
    }

    @Test
    void at14_cadaUmVeSoOSeuHistorico() throws Exception {
        mvc.perform(as(post("/api/assignments/voluntary".replace("/voluntary", "/voluntary")).contentType("application/json").content("{\"courseId\":\"C00200\"}"), EMPLOYEE, "EMPLOYEE"));
        String mine = body(as(get("/api/audit/me"), EMPLOYEE, "EMPLOYEE"));
        assertThat(num(mine, "$.totalElements")).isGreaterThan(0);
        assertThat(JsonPath.<List<Number>>read(mine, "$.items[*].actorEmployeeId")).allMatch(n -> n.longValue() == 279);
        assertThat(num(body(as(get("/api/audit/me"), "diana.ferreira.02301@example.invalid", "EMPLOYEE")), "$.totalElements")).isZero();
    }

    @Test
    void at14_kpiRastreavelAteAoNumeradorEAoDenominador() throws Exception {
        String k = kpis("");
        String rate = body(as(get("/api/kpis/trace?kpi=implementationRate&size=500"), TRAINING, "TRAINING"));
        assertThat(num(rate, "$.numerator")).isEqualTo(num(k, "$.implementationRate.numerator"));
        assertThat(num(rate, "$.denominator")).isEqualTo(num(k, "$.implementationRate.denominator"));
        assertThat(JsonPath.<List<String>>read(rate, "$.items[*].role")).contains("NUMERATOR", "DENOMINATOR");
        // as horas rastreadas somam o total do KPI
        String hrs = body(as(get("/api/kpis/trace?kpi=totalHours&size=500"), TRAINING, "TRAINING"));
        BigDecimal sum = JsonPath.<List<Object>>read(hrs, "$.items[*].record.observedHours").stream().filter(java.util.Objects::nonNull)
                .map(o -> new BigDecimal(o.toString())).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum.doubleValue()).isCloseTo(num(k, "$.totalTrainingHours.total"), org.assertj.core.data.Offset.offset(0.0001));
        // conformidade: as pessoas rastreadas reproduzem o numerador e o denominador da taxa por pessoa
        String comp = body(as(get("/api/kpis/trace?kpi=complianceRate&size=500"), TRAINING, "TRAINING"));
        assertThat(num(comp, "$.numerator")).isEqualTo(num(k, "$.compliance.rates.employee.numerator"));
        assertThat(num(comp, "$.totalElements")).isEqualTo(num(k, "$.compliance.rates.employee.denominator"));
        mvc.perform(as(get("/api/kpis/trace?kpi=inventado"), TRAINING, "TRAINING")).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/kpis/trace?kpi=totalHours"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
    }

    @Test
    void at14_campoIfcamRastreavelAteAoAnteriorAoRhEAoMovimento() throws Exception {
        mvc.perform(as(post("/api/ifcam/sync"), TRAINING, "TRAINING")).andExpect(status().isOk());
        String t = body(as(get("/api/ifcam/trace?externalId=I9000021&field=Structures.Structure.ExternalId"), TRAINING, "TRAINING"));   // M004: LCL → CACIB
        assertThat(JsonPath.<String>read(t, "$.previousValue")).isEqualTo("KLx_LCL");
        assertThat(JsonPath.<String>read(t, "$.exportedValue")).isEqualTo("KLx_CACIB");
        assertThat(JsonPath.<String>read(t, "$.hrSource.primary_bu")).isEqualTo("CACIB");
        assertThat(JsonPath.<List<String>>read(t, "$.movements[*].movementId")).contains("M004");
        assertThat(JsonPath.<List<String>>read(t, "$.changes[*].movementId")).contains("M004");
        // saída (Removed): não está no export, mas o rastreio mostra a linha anterior e o movimento
        String removed = body(as(get("/api/ifcam/trace?externalId=I9000146&field=Mail"), TRAINING, "TRAINING"));
        assertThat(JsonPath.<Boolean>read(removed, "$.inExport")).isFalse();
        assertThat(JsonPath.<String>read(removed, "$.changes[0].action")).isEqualTo("REMOVED");
        assertThat(JsonPath.<List<String>>read(removed, "$.movements[*].scenario")).isNotEmpty();
        mvc.perform(as(get("/api/ifcam/trace?externalId=I9000021&field=Inventado"), TRAINING, "TRAINING")).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/ifcam/trace?externalId=ZZZ&field=Mail"), TRAINING, "TRAINING")).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/ifcam/trace?externalId=I9000021&field=Mail"), MANAGER, "MANAGER")).andExpect(status().isForbidden());
    }

    @Test
    void at14_exportacoesRestritasAoEscopoESemDadosPessoais() throws Exception {
        String csv = new String(mvc.perform(as(get("/api/exports/compliance.csv"), TRAINING, "TRAINING")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿EmployeeId,BusinessUnit,Population,Status,Obligations,Compliant,AtRisk,NonCompliant,NextDeadline\r\n");
        assertThat(csv).doesNotContain("@").doesNotContain("example.invalid");   // sem email nem nome
        assertThat(csv.split("\r\n").length - 1).isEqualTo(1246);
        // manager: só subordinados diretos
        String team = new String(mvc.perform(as(get("/api/exports/compliance.csv"), MANAGER, "MANAGER")).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        Set<String> reports = new HashSet<>(jdbc.queryForList("select employee_id::text from employee where manager_id = 1875", String.class));
        List<String> ids = team.lines().skip(1).map(l -> l.split(",")[0]).toList();
        assertThat(ids).isNotEmpty().allMatch(reports::contains);
        // employee: só o próprio
        String own = new String(mvc.perform(as(get("/api/exports/compliance.csv"), EMPLOYEE, "EMPLOYEE")).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(own.lines().skip(1).map(l -> l.split(",")[0]).toList()).containsExactly("279");
        mvc.perform(as(get("/api/exports/compliance.csv"), FINANCE_EMAIL, "FINANCE")).andExpect(status().isForbidden());
        // aprendizagem
        String learning = new String(mvc.perform(as(get("/api/exports/learning.csv"), TRAINING, "TRAINING")).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(learning).startsWith("﻿ActivityId,EmployeeId,Provider,Course,ActivityDate,ProgressPercent,Completed,ObservedHours,RequestId\r\n").doesNotContain("@");
        assertThat(learning.lines().count() - 1).isEqualTo((long) num(body(as(get("/api/kpis/trace?kpi=totalHours&size=1"), TRAINING, "TRAINING")), "$.totalElements"));
        String ownLearning = new String(mvc.perform(as(get("/api/exports/learning.csv"), EMPLOYEE, "EMPLOYEE")).andReturn().getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(ownLearning.lines().skip(1).map(l -> l.split(",")[1]).distinct().toList()).allMatch(id -> id.equals("279"));
        // cada exportação fica auditada com o escopo e o número de linhas
        String a = body(as(get("/api/audit?action=EXPORT_GENERATED"), TRAINING, "TRAINING"));
        assertThat(num(a, "$.totalElements")).isEqualTo(5);
        assertThat(JsonPath.<List<String>>read(a, "$.items[*].details.scopeRole")).contains("TRAINING", "MANAGER", "EMPLOYEE");
        assertThat(JsonPath.<List<Integer>>read(a, "$.items[*].details.rows")).contains(1246, 1);
    }
}
