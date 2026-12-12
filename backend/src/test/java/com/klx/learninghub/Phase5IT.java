package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import com.klx.learninghub.training.service.compliance.ObligationSyncService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** AT01, AT06, AT08, AT09 e AT17 de ponta a ponta. Cada teste começa numa base recém-criada (Flyway clean + migrate). */
class Phase5IT extends IsolatedDatabaseIT {

    private static final String TRAINING = "pedro.almeida.luar.00030@example.invalid";
    private static final String MANAGER = "adriana.ramos.01875@example.invalid";
    private static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";   // id 279, gestor 1875
    private static final String OTHER_EMPLOYEE = "diana.ferreira.02301@example.invalid";   // id 2301, também de 1875
    private static final long EMP = 279;
    private static final String COURSE = "C00200";
    private static final String PAID = "C00201";

    @Autowired
    ObligationSyncService sync;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String email, String role) {
        return b.header("X-Session-Email", email).header("X-Session-Role", role);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String email, String role, String body) {
        return as(b, email, role).contentType("application/json").content(body);
    }

    private String body(MockHttpServletRequestBuilder b) throws Exception {
        return mvc.perform(b).andReturn().getResponse().getContentAsString();
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private void paid(String course, int cost) {
        jdbc.update("update course set cost_eur = ? where course_id = ?", cost, course);
    }

    private String assign(String email, String role, String json) throws Exception {
        return body(json(post("/api/assignments"), email, role, json));
    }

    // ============================================================ AT01

    @Test
    void at01_trainingAtribuiEmLoteObrigatoriaComPrazoEGeraNotificacoes() throws Exception {
        mvc.perform(json(post("/api/assignments"), TRAINING, "TRAINING",
                        "{\"courseId\":\"" + COURSE + "\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-01-31\",\"employeeIds\":[279,2301,2216]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.created.length()").value(3)).andExpect(jsonPath("$.skipped.length()").value(0))
                .andExpect(jsonPath("$.created[0].targetDate").value("2027-01-31")).andExpect(jsonPath("$.created[0].assignedDate").value("2026-12-10"));
        assertThat(count("select count(*) from training_assignment where course_id = ? and type = 'MANDATORY' and bulk_batch_id is not null", COURSE)).isEqualTo(3);
        assertThat(count("select count(*) from notification where type = 'MANDATORY_ASSIGNMENT'")).isEqualTo(3);
        // uma obrigação datada por pessoa/curso
        mvc.perform(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"))
                .andExpect(jsonPath("$.obligations[?(@.courseId=='" + COURSE + "')].targetDate").value(org.hamcrest.Matchers.hasItem("2027-01-31")));
        // repetir não duplica nem cria histórico duplicado
        mvc.perform(json(post("/api/assignments"), TRAINING, "TRAINING",
                        "{\"courseId\":\"" + COURSE + "\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-01-31\",\"employeeIds\":[279]}"))
                .andExpect(jsonPath("$.created.length()").value(0)).andExpect(jsonPath("$.skipped[0].reason").value("ALREADY_MANDATORY"));
        assertThat(count("select count(*) from training_assignment where course_id = ? and type = 'MANDATORY'", COURSE)).isEqualTo(3);
    }

    @Test
    void at01_obrigatoriaExigePrazoEOCursoTemDeEstarAtivo() throws Exception {
        mvc.perform(json(post("/api/assignments"), TRAINING, "TRAINING", "{\"courseId\":\"" + COURSE + "\",\"type\":\"MANDATORY\",\"employeeIds\":[279]}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("TARGET_DATE_REQUIRED"));
        jdbc.update("update course set active = false where course_id = ?", COURSE);
        mvc.perform(json(post("/api/assignments"), TRAINING, "TRAINING", "{\"courseId\":\"" + COURSE + "\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-01-31\",\"employeeIds\":[279]}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COURSE_INACTIVE"));
        mvc.perform(json(post("/api/assignments"), TRAINING, "TRAINING", "{\"courseId\":\"C00201\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-01-31\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NO_SELECTION"));
        assertThat(count("select count(*) from training_assignment where assignment_id > 'A0300'")).isZero();
    }

    @Test
    void at01_trainingSelecionaPorBuECargo() throws Exception {
        long expected = count("select count(*) from employee where is_active_flag and primary_bu = 'LCL' and entry_date <= date '2026-12-10' and (leave_date is null or leave_date > date '2026-12-10')");
        String r = assign(TRAINING, "TRAINING", "{\"courseId\":\"" + COURSE + "\",\"type\":\"RECOMMENDATION\",\"businessUnit\":\"LCL\"}");
        assertThat(JsonPath.<List<Object>>read(r, "$.created")).hasSize((int) expected);
        assertThat(expected).isPositive();
        mvc.perform(json(post("/api/assignments"), TRAINING, "TRAINING", "{\"courseId\":\"C00202\",\"type\":\"RECOMMENDATION\",\"hrRoleRegex\":\"(\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REGEX"));
    }

    @Test
    void at01_managerRecomendaEAtribuiSoASubordinadosDiretos() throws Exception {
        mvc.perform(json(post("/api/assignments"), MANAGER, "MANAGER", "{\"courseId\":\"" + COURSE + "\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.created[0].type").value("RECOMMENDATION")).andExpect(jsonPath("$.created[0].targetDate").doesNotExist());
        mvc.perform(json(post("/api/assignments"), MANAGER, "MANAGER", "{\"courseId\":\"C00202\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-02-01\",\"employeeIds\":[279]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.created[0].type").value("MANDATORY"));
        // 30 não é subordinado direto do manager 1875; filtros só se aplicam à própria equipa
        mvc.perform(json(post("/api/assignments"), MANAGER, "MANAGER", "{\"courseId\":\"C00203\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-02-01\",\"employeeIds\":[30]}"))
                .andExpect(status().isForbidden());
        String r = assign(MANAGER, "MANAGER", "{\"courseId\":\"C00204\",\"type\":\"RECOMMENDATION\",\"businessUnit\":\"LCL\"}");
        assertThat(count("select count(*) from training_assignment a join employee e using (employee_id) where a.course_id = 'C00204' and e.manager_id <> 1875")).isZero();
        mvc.perform(json(post("/api/assignments"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"C00205\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}")).andExpect(status().isForbidden());
        assertThat(count("select count(*) from notification where type = 'RECOMMENDATION' and recipient_employee_id = 279")).isGreaterThanOrEqualTo(1);
    }

    @Test
    void at01_empregadoAceitaUmaOuTodasEInscreveSeNumCursoGratuito_semAumentarODenominador() throws Exception {
        sync.recalculate("test");   // primeira carga
        String obligationsBefore = body(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"));
        String r1 = assign(MANAGER, "MANAGER", "{\"courseId\":\"C00202\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}");
        String r2 = assign(MANAGER, "MANAGER", "{\"courseId\":\"C00203\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}");
        String r3 = assign(MANAGER, "MANAGER", "{\"courseId\":\"C00204\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}");
        String id1 = JsonPath.read(r1, "$.created[0].assignmentId");
        mvc.perform(as(post("/api/assignments/" + id1 + "/accept"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk()).andExpect(jsonPath("$.acceptedAt").exists());
        mvc.perform(as(post("/api/assignments/" + id1 + "/accept"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk());   // idempotente
        mvc.perform(as(post("/api/assignments/" + id1 + "/accept"), OTHER_EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/assignments/accept-all"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(2));
        mvc.perform(json(post("/api/assignments/voluntary"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"C00206\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.type").value("VOLUNTARY")).andExpect(jsonPath("$.acceptedAt").exists());
        // tudo continua visível…
        String mine = body(as(get("/api/assignments/me"), EMPLOYEE, "EMPLOYEE"));
        assertThat(JsonPath.<List<String>>read(mine, "$[?(@.type=='RECOMMENDATION')].assignmentId")).hasSize(3);
        assertThat(JsonPath.<List<String>>read(mine, "$[?(@.type=='VOLUNTARY')].assignmentId")).hasSize(1);
        // …mas sem criar obrigações nem mexer nas taxas
        sync.recalculate("test");
        assertThat(body(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"))).isEqualTo(obligationsBefore);
        assertThat(count("select count(*) from training_obligation where employee_id = 279 and course_id in ('C00202','C00203','C00204','C00206')")).isZero();
    }

    @Test
    void at01_inscricaoVoluntariaSoEmCursosGratuitosEAtivos() throws Exception {
        paid(PAID, 120);
        mvc.perform(json(post("/api/assignments/voluntary"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"" + PAID + "\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAID_COURSE_REQUIRES_REQUEST"));
        jdbc.update("update course set active = false where course_id = ?", COURSE);
        mvc.perform(json(post("/api/assignments/voluntary"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"" + COURSE + "\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COURSE_INACTIVE"));
        // gratuita não passa por aprovação: nenhum pedido criado
        mvc.perform(json(post("/api/assignments/voluntary"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"C00202\"}")).andExpect(status().isCreated());
        assertThat(count("select count(*) from training_request")).isEqualTo(100);
    }

    // ============================================================ AT06

    @Test
    void at06_primeiraCargaNaoNotificaMasPendentesContinuamVisiveis() throws Exception {
        assertThat(count("select count(*) from notification")).isZero();
        sync.recalculate("initial");
        assertThat(count("select count(*) from notification")).isZero();
        // os 40 pedidos pendentes existentes continuam visíveis
        mvc.perform(as(get("/api/requests?state=PENDING&size=200"), TRAINING, "TRAINING")).andExpect(jsonPath("$.totalElements").value(40));
    }

    @Test
    void at06_novoEventoNotificaEReprocessarNaoDuplica() throws Exception {
        sync.recalculate("initial");
        assign(TRAINING, "TRAINING", "{\"courseId\":\"" + COURSE + "\",\"type\":\"MANDATORY\",\"targetDate\":\"2026-12-20\",\"employeeIds\":[279]}");
        mvc.perform(as(get("/api/notifications?type=MANDATORY_ASSIGNMENT"), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.totalElements").value(1));
        // prazo em 10 dias: a obrigação já está At Risk; avançar a data torna-a Non-Compliant → transição
        mvc.perform(json(put("/api/config/reference_date"), TRAINING, "TRAINING", "{\"value\":\"2026-12-21\"}")).andExpect(status().isOk());
        long first = count("select count(*) from notification n join training_obligation o on o.obligation_id::text = n.entity_id "
                + "where n.type = 'NON_COMPLIANT' and n.recipient_employee_id = 279 and o.course_id = ?", COURSE);
        assertThat(first).isEqualTo(1);
        // a gestora também é avisada, com o seu role
        assertThat(count("select count(*) from notification where type = 'NON_COMPLIANT' and recipient_employee_id = 1875 and recipient_role = 'MANAGER'")).isPositive();
        long total = count("select count(*) from notification");
        sync.recalculate("again");
        sync.recalculate("again");
        assertThat(count("select count(*) from notification")).isEqualTo(total);   // evento inalterado não duplica
        mvc.perform(as(get("/api/notifications?unreadOnly=true"), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.unread").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));
    }

    @Test
    void at06_riscoNotificaAoEntrarEmAtRisk() throws Exception {
        assign(TRAINING, "TRAINING", "{\"courseId\":\"" + COURSE + "\",\"type\":\"MANDATORY\",\"targetDate\":\"2027-01-20\",\"employeeIds\":[279]}");
        sync.recalculate("initial");   // 41 dias: Compliant
        assertThat(count("select count(*) from notification where type = 'AT_RISK'")).isZero();
        mvc.perform(json(put("/api/config/reference_date"), TRAINING, "TRAINING", "{\"value\":\"2027-01-10\"}")).andExpect(status().isOk());   // a 10 dias do prazo
        assertThat(count("select count(*) from notification where type = 'AT_RISK' and recipient_employee_id = 279")).isEqualTo(1);
        mvc.perform(as(get("/api/notifications"), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.items[?(@.type=='AT_RISK')].message").exists());
    }

    @Test
    void at06_lembreteDoManagerEVisivelAuditadoENaoDuplica() throws Exception {
        mvc.perform(json(post("/api/assignments/reminders"), MANAGER, "MANAGER", "{\"employeeId\":279,\"courseId\":\"" + COURSE + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(true));
        mvc.perform(json(post("/api/assignments/reminders"), MANAGER, "MANAGER", "{\"employeeId\":279,\"courseId\":\"" + COURSE + "\"}"))
                .andExpect(jsonPath("$.created").value(false));
        mvc.perform(as(get("/api/notifications?type=MANAGER_REMINDER"), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.totalElements").value(1));
        assertThat(count("select count(*) from audit_log where action = 'REMINDER_SENT'")).isEqualTo(1);
        mvc.perform(json(post("/api/assignments/reminders"), MANAGER, "MANAGER", "{\"employeeId\":30}")).andExpect(status().isForbidden());   // não é subordinado
        mvc.perform(json(post("/api/assignments/reminders"), EMPLOYEE, "EMPLOYEE", "{\"employeeId\":279}")).andExpect(status().isForbidden());
    }

    @Test
    void at06_cadaUmSoVeAsSuasNotificacoes() throws Exception {
        assign(MANAGER, "MANAGER", "{\"courseId\":\"" + COURSE + "\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}");
        long id = count("select notification_id from notification where recipient_employee_id = 279");
        mvc.perform(as(get("/api/notifications"), OTHER_EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(as(post("/api/notifications/" + id + "/read"), OTHER_EMPLOYEE, "EMPLOYEE")).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/notifications/" + id + "/read"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk()).andExpect(jsonPath("$.readAt").exists());
        mvc.perform(as(get("/api/notifications/unread-count"), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.unread").value(0));
    }

    // ============================================================ AT09

    @Test
    void at09_estadoDerivadoCoincideComOHistoricoSemeado() throws Exception {
        String all = body(as(get("/api/requests?size=200"), TRAINING, "TRAINING"));
        assertThat(JsonPath.<Integer>read(all, "$.totalElements")).isEqualTo(100);
        List<String> ids = JsonPath.read(all, "$.items[*].requestId");
        List<String> derived = JsonPath.read(all, "$.items[*].state");
        for (int i = 0; i < ids.size(); i++) {
            assertThat(derived.get(i)).as(ids.get(i)).isEqualTo(jdbc.queryForObject("select state::text from training_request where request_id = ?", String.class, ids.get(i)));
        }
        assertThat(derived.stream().filter("PENDING"::equals)).hasSize(40);
        assertThat(derived.stream().filter("APPROVED"::equals)).hasSize(40);
        assertThat(derived.stream().filter("REJECTED"::equals)).hasSize(20);
    }

    @Test
    void at09_sequenciaPagaManagerTrainingFinanceEFinanceNaoAgeAntes() throws Exception {
        paid(PAID, 200);
        String created = body(json(post("/api/requests"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"" + PAID + "\",\"justification\":\"Preciso para o projeto\",\"costCentre\":\"CC1\"}"));
        String id = JsonPath.read(created, "$.requestId");
        assertThat((String) JsonPath.read(created, "$.state")).isEqualTo("PENDING");
        assertThat(JsonPath.<List<String>>read(created, "$.stages")).containsExactly("MANAGER", "TRAINING", "FINANCE");
        assertThat(((Number) JsonPath.read(created, "$.costEur")).intValue()).isEqualTo(200);   // o custo vem do catálogo
        String approve = "{\"decision\":\"APPROVED\"}";
        // Finance e Training antes da vez
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "FINANCE", approve)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("STAGE_NOT_CURRENT"));
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "TRAINING", approve)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("STAGE_NOT_CURRENT"));
        // notificação ao gestor
        assertThat(count("select count(*) from notification where type = 'APPROVAL_PENDING' and recipient_employee_id = 1875 and recipient_role = 'MANAGER' and entity_id = ?", id)).isEqualTo(1);
        mvc.perform(as(get("/api/requests/pending-for-me"), MANAGER, "MANAGER")).andExpect(jsonPath("$[?(@.requestId=='" + id + "')]").exists());
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), MANAGER, "MANAGER", approve)).andExpect(status().isOk()).andExpect(jsonPath("$.currentStage").value("TRAINING"));
        assertThat(count("select count(*) from notification where type = 'APPROVAL_PENDING' and recipient_role = 'TRAINING' and entity_id = ?", id)).isEqualTo(1);
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "FINANCE", approve)).andExpect(status().isUnprocessableEntity());   // ainda não
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "TRAINING", approve)).andExpect(status().isOk()).andExpect(jsonPath("$.currentStage").value("FINANCE"))
                .andExpect(jsonPath("$.state").value("PENDING"));
        assertThat(count("select count(*) from notification where type = 'APPROVAL_PENDING' and recipient_role = 'FINANCE' and entity_id = ?", id)).isEqualTo(1);
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "FINANCE", approve)).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("APPROVED")).andExpect(jsonPath("$.resultingAssignmentId").exists()).andExpect(jsonPath("$.approvals.length()").value(3));
        assertThat(count("select count(*) from notification where type = 'APPROVAL_APPROVED' and recipient_employee_id = 279 and entity_id = ?", id)).isEqualTo(1);
        assertThat(count("select count(*) from training_assignment where employee_id = 279 and course_id = ? and type = 'VOLUNTARY' and provenance = ?", PAID, "request:" + id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select state::text from training_request where request_id = ?", String.class, id)).isEqualTo("APPROVED");
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), MANAGER, "MANAGER", approve)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REQUEST_CLOSED"));
    }

    @Test
    void at09_pedidoGratuitoSoTemManagerETraining() throws Exception {
        String id = JsonPath.read(body(json(post("/api/requests"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"" + COURSE + "\",\"justification\":\"x\"}")), "$.requestId");
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), MANAGER, "MANAGER", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "TRAINING", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("APPROVED"));
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "FINANCE", "{\"decision\":\"APPROVED\"}")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void at09_rejeicaoTerminaESemAtribuicao() throws Exception {
        paid(PAID, 200);
        String id = JsonPath.read(body(json(post("/api/requests"), EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"" + PAID + "\",\"justification\":\"x\"}")), "$.requestId");
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), MANAGER, "MANAGER", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "TRAINING", "{\"decision\":\"REJECTED\",\"comment\":\"sem orçamento\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REJECTED")).andExpect(jsonPath("$.resultingAssignmentId").doesNotExist());
        assertThat(count("select count(*) from training_assignment where provenance = ?", "request:" + id)).isZero();
        assertThat(count("select count(*) from notification where type = 'APPROVAL_REJECTED' and recipient_employee_id = 279")).isEqualTo(1);
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "FINANCE", "{\"decision\":\"APPROVED\"}")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("REQUEST_CLOSED"));
        assertThat(count("select count(*) from training_approval where request_id = ?", id)).isEqualTo(2);   // o histórico é imutável
    }

    @Test
    void at09_soOGestorDiretoEOsAprovadoresConfiguradosAgem() throws Exception {
        String id = JsonPath.read(body(json(post("/api/requests"), OTHER_EMPLOYEE, "EMPLOYEE", "{\"courseId\":\"" + COURSE + "\",\"justification\":\"x\"}")), "$.requestId");
        String approve = "{\"decision\":\"APPROVED\"}";
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), EMPLOYEE, "EMPLOYEE", approve)).andExpect(status().isForbidden());   // role que não aprova
        // um manager que não é o gestor direto
        long other = count("select manager_id from employee where manager_id is not null and manager_id not in (1875, 30) limit 1");
        String otherEmail = jdbc.queryForObject("select primary_email from employee where employee_id = ?", String.class, other);
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), otherEmail, "MANAGER", approve)).andExpect(status().isForbidden());
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), MANAGER, "MANAGER", approve)).andExpect(status().isOk());
        // só a Training configura aprovadores; o do Manager não se configura
        mvc.perform(json(put("/api/approvers/TRAINING"), MANAGER, "MANAGER", "{\"employeeIds\":[2301]}")).andExpect(status().isForbidden());
        mvc.perform(json(put("/api/approvers/MANAGER"), TRAINING, "TRAINING", "{\"employeeIds\":[2301]}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MANAGER_NOT_CONFIGURABLE"));
        mvc.perform(json(put("/api/approvers/TRAINING"), TRAINING, "TRAINING", "{\"employeeIds\":[1992]}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "TRAINING", approve)).andExpect(status().isForbidden());   // Pedro já não é aprovador
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), "andre.tavares.01992@example.invalid", "TRAINING", approve)).andExpect(status().isForbidden());   // sem o role TRAINING na sessão
        assertThat(count("select count(*) from audit_log where action = 'APPROVERS_CONFIGURED'")).isEqualTo(1);
        mvc.perform(json(put("/api/approvers/TRAINING"), TRAINING, "TRAINING", "{\"employeeIds\":[]}")).andExpect(status().isBadRequest());
    }

    @Test
    void at09_ninguemAprovaOProprioPedidoEAImplementacaoExigeAtividadeLigada() throws Exception {
        // os aprovados semeados com atividade ligada por RequestID estão implementados; os outros não
        String approved = body(as(get("/api/requests?state=APPROVED&size=200"), TRAINING, "TRAINING"));
        List<String> ids = JsonPath.read(approved, "$.items[?(@.implemented==true)].requestId");
        assertThat(ids).isNotEmpty();
        for (String id : ids) {
            assertThat(count("select count(*) from learning_activity where request_id = ? and (coalesce(progress_percent,0) > 0 or is_completed or coalesce(observed_hours,0) > 0)", id)).isPositive();
        }
        List<String> notImpl = JsonPath.read(approved, "$.items[?(@.implemented==false)].requestId");
        for (String id : notImpl) {
            assertThat(count("select count(*) from learning_activity where request_id = ? and (coalesce(progress_percent,0) > 0 or is_completed or coalesce(observed_hours,0) > 0)", id)).isZero();
        }
        // Pedro (Training+Finance) não aprova o pedido que ele próprio submeteu
        String id = JsonPath.read(body(json(post("/api/requests"), TRAINING, "TRAINING", "{\"courseId\":\"" + COURSE + "\",\"justification\":\"x\"}")), "$.requestId");
        jdbc.update("update employee set manager_id = ? where employee_id = 30", 1875L);
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), MANAGER, "MANAGER", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/requests/" + id + "/decisions"), TRAINING, "TRAINING", "{\"decision\":\"APPROVED\"}")).andExpect(status().isForbidden());
    }

    @Test
    void at09_escopoDeLeituraDosPedidos() throws Exception {
        mvc.perform(as(get("/api/requests/R055"), EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk());   // o seu
        mvc.perform(as(get("/api/requests/R055"), OTHER_EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/requests/R055"), MANAGER, "MANAGER")).andExpect(status().isOk());   // subordinado direto
        String mine = body(as(get("/api/requests?size=200"), EMPLOYEE, "EMPLOYEE"));
        assertThat(JsonPath.<List<Number>>read(mine, "$.items[*].employeeId")).allMatch(n -> n.longValue() == 279L);
        String finance = body(as(get("/api/requests?size=200"), TRAINING, "FINANCE"));
        assertThat(JsonPath.<Integer>read(finance, "$.totalElements")).isEqualTo(50);   // só os pagos
    }

    // ============================================================ AT08

    private String register(String email, String json) throws Exception {
        return body(json(post("/api/certifications"), email, "EMPLOYEE", json));
    }

    private String cert(String name, String expiry, boolean relevant) throws Exception {
        String r = register(EMPLOYEE, "{\"name\":\"" + name + "\",\"issuer\":\"ACME\",\"obtainedDate\":\"2025-01-01\",\"expirationDate\":\"" + expiry
                + "\",\"roleRelevant\":" + relevant + ",\"evidenceReference\":\"doc://" + name + "\"}");
        return JsonPath.read(r, "$.certificationId");
    }

    private List<String> certObligations(long employee) throws Exception {
        return JsonPath.read(body(as(get("/api/compliance/employees/" + employee), TRAINING, "TRAINING")), "$.obligations[*].certificationId");
    }

    private void validate(String id, String decision) throws Exception {
        mvc.perform(json(post("/api/certifications/" + id + "/validation"), TRAINING, "TRAINING", "{\"decision\":\"" + decision + "\"}")).andExpect(status().isOk());
    }

    @Test
    void at08_registoExigeEvidenciaEFicaPendenteSemObrigacao() throws Exception {
        mvc.perform(json(post("/api/certifications"), EMPLOYEE, "EMPLOYEE", "{\"name\":\"X\",\"obtainedDate\":\"2025-01-01\",\"roleRelevant\":true}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Evidence reference is required.")));
        mvc.perform(json(post("/api/certifications"), EMPLOYEE, "EMPLOYEE", "{\"name\":\"X\",\"obtainedDate\":\"2025-01-01\",\"expirationDate\":\"2024-01-01\",\"evidenceReference\":\"e\"}"))
                .andExpect(status().isBadRequest());
        String id = cert("Cert Pendente", "2026-12-09", true);
        assertThat(certObligations(EMP)).doesNotContain(id);   // pendente: sem obrigação, mesmo expirada
        mvc.perform(as(get("/api/certifications/" + id), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.validationState").value("PENDING")).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(json(post("/api/certifications/" + id + "/validation"), EMPLOYEE, "EMPLOYEE", "{\"decision\":\"VALIDATED\"}")).andExpect(status().isForbidden());
    }

    @Test
    void at08_irrelevanteOuRejeitadaNaoCriaObrigacao() throws Exception {
        String irrelevant = cert("Irrelevante", "2026-12-09", false);
        validate(irrelevant, "VALIDATED");
        String rejected = cert("Rejeitada", "2026-12-09", true);
        validate(rejected, "REJECTED");
        assertThat(certObligations(EMP)).doesNotContain(irrelevant, rejected);
        mvc.perform(as(get("/api/certifications/" + irrelevant), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.status").value("NOT_RELEVANT")).andExpect(jsonPath("$.inForce").value(false));
        mvc.perform(json(post("/api/certifications/" + rejected + "/validation"), TRAINING, "TRAINING", "{\"decision\":\"VALIDATED\"}")).andExpect(status().isUnprocessableEntity());   // já decidida
    }

    @Test
    void at08_janelaDe60DiasInclusivaEExpiradaNaoConforme() throws Exception {
        String id = cert("Cert Janela", "2027-03-01", true);
        validate(id, "VALIDATED");
        String[][] cases = {{"2027-02-09", "COMPLIANT"}, {"2027-02-08", "AT_RISK"}, {"2026-12-10", "AT_RISK"}, {"2026-12-09", "NON_COMPLIANT"}};
        for (String[] c : cases) {
            jdbc.update("update certification set expiration_date = ?::date where certification_id = ?", c[0], id);
            mvc.perform(as(get("/api/certifications/" + id), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.compliance").value(c[1]));
            String comp = body(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"));
            assertThat(JsonPath.<List<String>>read(comp, "$.obligations[?(@.certificationId=='" + id + "')].compliance")).containsExactly(c[1]);
        }
    }

    @Test
    void at08_renovacaoPendenteNaoSuspendeAAnteriorEValidadaSubstitui() throws Exception {
        sync.recalculate("initial");
        String old = cert("Cert Antiga", "2026-12-01", true);   // já expirada
        validate(old, "VALIDATED");
        String renewal = JsonPath.read(register(EMPLOYEE, "{\"name\":\"Cert Antiga v2\",\"issuer\":\"ACME\",\"obtainedDate\":\"2026-11-30\",\"expirationDate\":\"2029-01-01\","
                + "\"roleRelevant\":true,\"evidenceReference\":\"doc://v2\",\"replacesCertificationId\":\"" + old + "\"}"), "$.certificationId");
        // pendente: a anterior continua a contar e está Non-Compliant; a renovação ainda não conta
        String before = body(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"));
        assertThat(JsonPath.<List<String>>read(before, "$.obligations[?(@.certificationId=='" + old + "')].compliance")).containsExactly("NON_COMPLIANT");
        assertThat(JsonPath.<List<String>>read(before, "$.obligations[?(@.certificationId=='" + renewal + "')]")).isEmpty();
        // renovação rejeitada não muda nada
        // validada: só a substituta conta, com a nova expiração; ambos os registos e a ligação ficam
        validate(renewal, "VALIDATED");
        String after = body(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING"));
        assertThat(JsonPath.<List<String>>read(after, "$.obligations[?(@.certificationId=='" + old + "')]")).isEmpty();
        assertThat(JsonPath.<List<String>>read(after, "$.obligations[?(@.certificationId=='" + renewal + "')].compliance")).containsExactly("COMPLIANT");
        assertThat(JsonPath.<List<String>>read(after, "$.obligations[?(@.certificationId=='" + renewal + "')].targetDate")).containsExactly("2029-01-01");
        mvc.perform(as(get("/api/certifications/" + old), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.status").value("REPLACED")).andExpect(jsonPath("$.replacedBy").value(renewal));
        assertThat(jdbc.queryForObject("select replaces_certification_id from certification where certification_id = ?", String.class, renewal)).isEqualTo(old);
        assertThat(count("select count(*) from certification where certification_id in (?, ?)", old, renewal)).isEqualTo(2);
        // a mudança de estado da obrigação ficou persistida, sem apagar a anterior do histórico de auditoria
        assertThat(count("select count(*) from audit_log where entity_id in (?, ?) and action like 'CERTIFICATION_%'", old, renewal)).isEqualTo(4);
    }

    @Test
    void at08_renovacaoRejeitadaDeixaAAnteriorEmVigor() throws Exception {
        String old = cert("Cert A", "2026-12-01", true);
        validate(old, "VALIDATED");
        String renewal = JsonPath.read(register(EMPLOYEE, "{\"name\":\"Cert A v2\",\"obtainedDate\":\"2026-11-30\",\"expirationDate\":\"2029-01-01\",\"roleRelevant\":true,"
                + "\"evidenceReference\":\"e\",\"replacesCertificationId\":\"" + old + "\"}"), "$.certificationId");
        validate(renewal, "REJECTED");
        assertThat(JsonPath.<List<String>>read(body(as(get("/api/compliance/employees/" + EMP), TRAINING, "TRAINING")),
                "$.obligations[?(@.certificationId=='" + old + "')].compliance")).containsExactly("NON_COMPLIANT");
        // só se renova a própria certificação
        mvc.perform(json(post("/api/certifications"), OTHER_EMPLOYEE, "EMPLOYEE", "{\"name\":\"x\",\"obtainedDate\":\"2026-01-01\",\"evidenceReference\":\"e\",\"replacesCertificationId\":\"" + old + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void at08_certificacaoPagaSegueAMesmaSequenciaDeAprovacao() throws Exception {
        String r = register(EMPLOYEE, "{\"name\":\"Cert Paga\",\"obtainedDate\":\"2026-11-01\",\"expirationDate\":\"2028-01-01\",\"roleRelevant\":true,\"evidenceReference\":\"e\",\"costEur\":350}");
        String id = JsonPath.read(r, "$.certificationId");
        String requestId = JsonPath.read(r, "$.requestId");
        mvc.perform(as(get("/api/requests/" + requestId), EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.certificationId").value(id))
                .andExpect(jsonPath("$.stages.length()").value(3)).andExpect(jsonPath("$.state").value("PENDING"));
        // a validação espera pela aprovação completa
        mvc.perform(json(post("/api/certifications/" + id + "/validation"), TRAINING, "TRAINING", "{\"decision\":\"VALIDATED\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("APPROVAL_NOT_COMPLETED"));
        mvc.perform(json(post("/api/requests/" + requestId + "/decisions"), MANAGER, "MANAGER", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/requests/" + requestId + "/decisions"), TRAINING, "TRAINING", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/api/requests/" + requestId + "/decisions"), TRAINING, "FINANCE", "{\"decision\":\"APPROVED\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("APPROVED"));
        assertThat(count("select count(*) from training_assignment where provenance = ?", "request:" + requestId)).isZero();   // certificação não gera atribuição de curso
        validate(id, "VALIDATED");
        assertThat(certObligations(EMP)).contains(id);
    }

    // ============================================================ AT17

    private String path(long employee) throws Exception {
        return body(as(get("/api/learning-paths/employees/" + employee), TRAINING, "TRAINING"));
    }

    private void copyCompletion(long employee, String fromCourse, String toCourse, String tag) {
        jdbc.update("insert into learning_activity (source, provider, row_fingerprint, employee_id, identity_status, course_id, is_completed, completed_at, activity_date, progress_percent) "
                + "select source, provider, ?, employee_id, identity_status, ?, is_completed, completed_at, activity_date, progress_percent from learning_activity "
                + "where employee_id = ? and course_id = ?", tag, toCourse, employee, fromCourse);
    }

    @Test
    void at17_tresDeCincoSao60PorCentoECincoDeCincoSao100() throws Exception {
        jdbc.update("delete from learning_activity where employee_id = 30 and course_id in ('C00046','C00047')");
        String p = path(30);
        assertThat(JsonPath.<Integer>read(p, "$[0].mandatoryTotal")).isEqualTo(5);
        assertThat(JsonPath.<Integer>read(p, "$[0].mandatoryCompleted")).isEqualTo(3);
        assertThat(JsonPath.<Double>read(p, "$[0].percent")).isEqualTo(60.0);
        assertThat(JsonPath.<String>read(p, "$[0].status")).isEqualTo("IN_PROGRESS");
        // cada módulo concluído está ligado à sua evidência
        assertThat(JsonPath.<List<Object>>read(p, "$[0].modules[?(@.status=='COMPLETED')].evidence[0].activityId")).hasSize(3);
        copyCompletion(30, "C00045", "C00046", "t-46");
        copyCompletion(30, "C00045", "C00047", "t-47");
        p = path(30);
        assertThat(JsonPath.<Double>read(p, "$[0].percent")).isEqualTo(100.0);
        assertThat(JsonPath.<String>read(p, "$[0].status")).isEqualTo("COMPLETED");
    }

    @Test
    void at17_umModuloContaUmaVezMesmoComEvidenciaDuplicada() throws Exception {
        jdbc.update("delete from learning_activity where employee_id = 30 and course_id in ('C00046','C00047')");
        copyCompletion(30, "C00045", "C00045", "dup-1");
        copyCompletion(30, "C00044", "C00044", "dup-2");
        String p = path(30);
        assertThat(JsonPath.<Integer>read(p, "$[0].mandatoryCompleted")).isEqualTo(3);
        assertThat(JsonPath.<Double>read(p, "$[0].percent")).isEqualTo(60.0);
        assertThat(JsonPath.<List<Object>>read(p, "$[0].modules[?(@.courseId=='C00045')].evidence[*]")).hasSize(2);   // as duas evidências ficam visíveis, o módulo conta uma vez
    }

    @Test
    void at17_modulosOpcionaisNaoMudamODenominador() throws Exception {
        jdbc.update("delete from learning_activity where employee_id = 30 and course_id in ('C00046','C00047')");
        jdbc.update("update learning_path_module set mandatory = false where module_id = 'LM05'");   // C00047 passa a opcional (e sem conclusão)
        String p = path(30);
        assertThat(JsonPath.<Integer>read(p, "$[0].mandatoryTotal")).isEqualTo(4);
        assertThat(JsonPath.<Integer>read(p, "$[0].mandatoryCompleted")).isEqualTo(3);
        assertThat(JsonPath.<Double>read(p, "$[0].percent")).isEqualTo(75.0);
        copyCompletion(30, "C00045", "C00047", "opt");   // concluir o opcional não altera a percentagem
        assertThat(JsonPath.<Double>read(path(30), "$[0].percent")).isEqualTo(75.0);
    }

    @Test
    void at17_naoIniciadoEParcial() throws Exception {
        long idle = 2301;
        mvc.perform(json(post("/api/learning-paths/LP001/assignments"), TRAINING, "TRAINING", "{\"employeeIds\":[2301],\"targetDate\":\"2027-01-01\"}")).andExpect(status().isCreated());
        String p = path(idle);
        assertThat(JsonPath.<String>read(p, "$[0].status")).isEqualTo("NOT_STARTED");
        assertThat(JsonPath.<Double>read(p, "$[0].percent")).isEqualTo(0.0);
        jdbc.update("insert into learning_activity (source, provider, row_fingerprint, employee_id, identity_status, course_id, is_completed, progress_percent) "
                + "values ('SUPPLEMENTARY', 'IFCAM', 'partial-1', ?, 'RESOLVED', 'C00043', false, 40)", idle);
        p = path(idle);
        assertThat(JsonPath.<String>read(p, "$[0].status")).isEqualTo("IN_PROGRESS");
        assertThat(JsonPath.<Double>read(p, "$[0].percent")).isEqualTo(0.0);
    }

    @Test
    void at17_percursoSemModulosObrigatoriosDaNAeErroDeValidacaoNuncaCemPorCento() throws Exception {
        jdbc.update("update learning_path_module set mandatory = false where path_id = 'LP001'");
        String p = path(30);
        assertThat((Object) JsonPath.read(p, "$[0].percent")).isNull();
        assertThat(JsonPath.<String>read(p, "$[0].display")).isEqualTo("N/A");
        assertThat(JsonPath.<String>read(p, "$[0].status")).isEqualTo("INVALID");
        assertThat(JsonPath.<List<String>>read(p, "$[0].validationErrors")).containsExactly("PATH_HAS_NO_MANDATORY_MODULES");
        mvc.perform(as(get("/api/learning-paths/LP001"), TRAINING, "TRAINING")).andExpect(jsonPath("$.validationErrors[0]").value("PATH_HAS_NO_MANDATORY_MODULES"));
        mvc.perform(json(post("/api/learning-paths/LP001/assignments"), TRAINING, "TRAINING", "{\"employeeIds\":[2301],\"targetDate\":\"2027-01-01\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PATH_HAS_NO_MANDATORY_MODULES"));
        jdbc.update("delete from learning_path_module where path_id = 'LP001'");   // zero módulos de todo
        assertThat((Object) JsonPath.read(path(30), "$[0].percent")).isNull();
    }

    @Test
    void at17_atribuirEEscopo() throws Exception {
        mvc.perform(json(post("/api/learning-paths/LP001/assignments"), TRAINING, "TRAINING", "{\"employeeIds\":[2301,2301],\"targetDate\":\"2027-01-01\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].status").value("NOT_STARTED"));
        mvc.perform(json(post("/api/learning-paths/LP001/assignments"), TRAINING, "TRAINING", "{\"employeeIds\":[2301],\"targetDate\":\"2027-01-01\"}")).andExpect(status().isCreated());
        assertThat(count("select count(*) from learning_path_assignment where employee_id = 2301")).isEqualTo(1);   // idempotente
        mvc.perform(json(post("/api/learning-paths/LP001/assignments"), MANAGER, "MANAGER", "{\"employeeIds\":[2301],\"targetDate\":\"2027-01-01\"}")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/learning-paths/employees/30"), OTHER_EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/learning-paths/me"), OTHER_EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        String team = body(as(get("/api/learning-paths/LP001/assignments"), MANAGER, "MANAGER"));
        assertThat(JsonPath.<List<Number>>read(team, "$[*].employeeId")).allMatch(id -> jdbc.queryForObject("select manager_id from employee where employee_id = ?", Long.class, id.longValue()) == 1875L);
    }
}
