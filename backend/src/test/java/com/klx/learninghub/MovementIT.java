package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.catalog.service.PiforRuleEngine;
import com.klx.learninghub.people.service.IdentityResolver;
import com.klx.learninghub.people.service.IdentityResolver.Status;
import com.klx.learninghub.people.service.MovementService;
import com.klx.learninghub.people.service.MovementService.Result;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Aplicação dos 9 movimentos de RH (AT03/FD 3.3). Cada teste parte de uma base recém-criada pelo Flyway,
 * porque os movimentos são confirmados em transações próprias.
 */
class MovementIT extends IsolatedDatabaseIT {

    private static final String TRAINING = "pedro.almeida.luar.00030@example.invalid";

    @Autowired
    MovementService movements;
    @Autowired
    IdentityResolver identity;
    @Autowired
    PiforRuleEngine pifor;

    private Map<String, Object> row(String sql, Object... args) {
        return jdbc.queryForMap(sql, args);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private String field(Long employeeId, String column) {
        return jdbc.queryForObject("select " + column + "::text from employee where employee_id = ?", String.class, employeeId);
    }

    @Test
    void baselineTemOsNoveMovimentosPorAplicar() {
        assertThat(movements.list()).hasSize(9).allMatch(m -> m.state().equals("PENDING"));
        assertThat(count("select count(*) from employee")).isEqualTo(2360);
    }

    @Test
    void aplicaOsNoveMovimentos() {
        List<Result> results = movements.applyAll();
        assertThat(results).hasSize(9).allMatch(r -> r.status() == MovementService.Status.APPLIED, results.toString());

        // M000 Novo ingresso: cria pessoa nova, ligada ao gestor por email
        Long aurora = identity.resolve("aurora.vale.99999@example.invalid").employeeId();
        assertThat(aurora).isNotNull();
        assertThat(count("select count(*) from employee")).isEqualTo(2361);
        assertThat(field(aurora, "employee_type")).isEqualTo("INTERNAL");
        assertThat(field(aurora, "primary_bu")).isEqualTo("AZQORE");
        assertThat(field(aurora, "manager_id")).isEqualTo(String.valueOf(idOf(TRAINING)));
        assertThat(count("select count(*) from employee_movement where movement_id='M000' and employee_id = ?", aurora)).isOne();

        // M001 Saída: deixa de estar ativa na data de referência
        Long tiago = idOf("tiago.almeida.00002@example.invalid");
        assertThat(field(tiago, "leave_date")).isEqualTo("2026-12-02");
        assertThat(field(tiago, "is_active_flag")).isEqualTo("false");

        // M003 Mudança de gestor
        assertThat(field(8L, "manager_id")).isEqualTo(String.valueOf(idOf(TRAINING)));
        // M004 Mudança de BU
        assertThat(field(10L, "primary_bu")).isEqualTo("CACIB");
        // M005 Alteração de dados
        assertThat(field(12L, "job_title")).isEqualTo("Senior Synthetic Specialist");
        // M006 Mobilidade interna (BU, gestor, cargo, equipa)
        assertThat(field(13L, "primary_bu")).isEqualTo("CACIB");
        assertThat(field(13L, "manager_id")).isEqualTo(String.valueOf(idOf(TRAINING)));
        assertThat(field(13L, "job_title")).isEqualTo("Synthetic Mobility Lead");
        assertThat(field(13L, "team")).isEqualTo("Synthetic Mobility Team");
        // M008 Inalterado: aplicado, mas sem diferenças de negócio
        assertThat(count("select count(*) from employee_movement where applied_at is not null")).isEqualTo(9);
        assertThat(row("select before_value::text b, after_value::text a from audit_log where entity_id='M008' and action='MOVEMENT_APPLIED'"))
                .containsEntry("b", "{}").containsEntry("a", "{}");
    }

    @Test
    void internalizacaoPreservaAIdentidadeEMantemOAliasDoEmailAntigo() {
        String antigo = "catarina.almeida.00045@example.invalid";
        String novo = "catarina.almeida.00045.int@example.invalid";
        assertThat(pifor.evaluate(false, "LCL", "Consultant").priority()).isEqualTo(80);   // externa antes

        movements.apply("M002");

        // mesma pessoa (employee_id, ID IFCAM), identificada pelos dois emails
        assertThat(identity.resolve(antigo)).extracting(IdentityResolver.Resolution::status, IdentityResolver.Resolution::employeeId)
                .containsExactly(Status.FOUND, 45L);
        assertThat(identity.resolve(novo)).extracting(IdentityResolver.Resolution::status, IdentityResolver.Resolution::employeeId)
                .containsExactly(Status.FOUND, 45L);
        assertThat(row("select employee_type::text t, internal_klx_code i, external_klx_code x, ifcam_external_id f, internalization_date::text d, primary_email e from employee where employee_id = 45"))
                .containsEntry("t", "INTERNAL").containsEntry("i", "K000045").containsEntry("x", null)
                .containsEntry("f", "I9000278").containsEntry("d", "2026-12-02").containsEntry("e", novo);
        assertThat(row("select origin, employee_id from employee_email_alias where email = ?", antigo))
                .containsEntry("origin", "MOVEMENT:M002").containsEntry("employee_id", 45L);
        assertThat(count("select count(*) from employee where primary_email = ?", antigo)).isZero();
        // PIFOR recalculado: passa de KLx-ext (80) a Operacional interno (60)
        assertThat(pifor.evaluate(true, "LCL", "Consultant").priority()).isEqualTo(60);
        // a data de entrada com hora no movimento não aparece como alteração falsa na auditoria
        assertThat(row("select after_value::text a from audit_log where entity_id='M002'").get("a").toString()).doesNotContain("Entry Date");
    }

    @Test
    void reaplicarNaoAlteraNada() {
        movements.applyAll();
        long employees = count("select count(*) from employee");
        long audits = count("select count(*) from audit_log where action = 'MOVEMENT_APPLIED'");
        long aliases = count("select count(*) from employee_email_alias");
        String snapshot = jdbc.queryForObject("select md5(string_agg(e::text, '|' order by employee_id)) from employee e", String.class);

        List<Result> again = movements.applyAll();

        assertThat(again).hasSize(9).allMatch(r -> r.status() == MovementService.Status.ALREADY_APPLIED);
        assertThat(count("select count(*) from employee")).isEqualTo(employees);
        assertThat(count("select count(*) from audit_log where action = 'MOVEMENT_APPLIED'")).isEqualTo(audits).isEqualTo(9);
        assertThat(count("select count(*) from employee_email_alias")).isEqualTo(aliases);
        assertThat(jdbc.queryForObject("select md5(string_agg(e::text, '|' order by employee_id)) from employee e", String.class)).isEqualTo(snapshot);
    }

    @Test
    void doisPedidosSimultaneosAplicamOMovimentoUmaUnicaVez() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        List<Future<Result>> futures = List.of(
                pool.submit(() -> { start.await(); return movements.apply("M003"); }),
                pool.submit(() -> { start.await(); return movements.apply("M003"); }));
        start.countDown();
        List<MovementService.Status> statuses = List.of(futures.get(0).get().status(), futures.get(1).get().status());
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(MovementService.Status.APPLIED, MovementService.Status.ALREADY_APPLIED);
        assertThat(count("select count(*) from audit_log where action = 'MOVEMENT_APPLIED' and entity_id = 'M003'")).isOne();
    }

    @Test
    void movimentoPosteriorADataDeReferenciaNaoSeAplica() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/config/reference_date")
                        .header("X-Session-Email", TRAINING).header("X-Session-Role", "TRAINING")
                        .contentType("application/json").content("{\"value\":\"2026-12-01\"}"))
                .andExpect(status().isOk());

        assertThat(movements.applyAll()).hasSize(9).allMatch(r -> r.status() == MovementService.Status.NOT_YET_EFFECTIVE);
        assertThat(count("select count(*) from employee_movement where applied_at is not null")).isZero();
        assertThat(count("select count(*) from employee")).isEqualTo(2360);

        // ao avançar a data, passam a aplicar-se
        jdbc.update("update app_config set value = '\"2026-12-02\"'::jsonb where key = 'reference_date'");
        assertThat(movements.applyAll()).allMatch(r -> r.status() == MovementService.Status.APPLIED);
    }

    @Test
    void movimentoRejeitadoNaoGravaNadaENaoBloqueiaOsRestantes() {
        Long ramos = idOf("adriana.ramos.01875@example.invalid");
        // T1: Adriana Ramos passaria a ter como gestor um subordinado seu -> ciclo
        insertMovement("T1", "adriana.ramos.01875@example.invalid", "{\"Job Title\": \"Nova\", \"Manager Email\": \"tiago.almeida.00002@example.invalid\"}");
        // T2: BU desconhecida
        insertMovement("T2", "clara.almeida.00019@example.invalid", "{\"Business Unit\": \"NAO-EXISTE\"}");
        // T3: email já pertence a outra pessoa
        insertMovement("T3", "tomas.almeida.00010@example.invalid", "{\"Email K Lx\": \"catarina.almeida.00045@example.invalid\"}");
        // T4: identidade "antes" inexistente
        insertMovement("T4", "fantasma@example.invalid", "{\"Job Title\": \"X\"}");

        Map<String, Result> byId = new java.util.HashMap<>();
        movements.applyAll().forEach(r -> byId.put(r.movementId(), r));

        assertThat(byId.get("T1").status()).isEqualTo(MovementService.Status.REJECTED);
        assertThat(byId.get("T1").detail()).contains("reporting cycle");
        assertThat(byId.get("T2").status()).isEqualTo(MovementService.Status.REJECTED);
        assertThat(byId.get("T3").status()).isEqualTo(MovementService.Status.REJECTED);
        assertThat(byId.get("T4").status()).isEqualTo(MovementService.Status.REJECTED);
        assertThat(byId.get("M003").status()).isEqualTo(MovementService.Status.APPLIED);   // os restantes seguem

        // nada do T1 ficou gravado, nem a parte válida (Job Title) — é tudo ou nada
        assertThat(field(ramos, "job_title")).isNotEqualTo("Nova");
        assertThat(field(ramos, "manager_id")).isNull();
        assertThat(field(19L, "primary_bu")).isEqualTo("LCL");
        assertThat(field(10L, "primary_email")).isEqualTo("tomas.almeida.00010@example.invalid");
        assertThat(count("select count(*) from employee_movement where movement_id in ('T1','T2','T3','T4') and applied_at is not null")).isZero();
        assertThat(count("select count(*) from audit_log where entity_id in ('T1','T2','T3','T4')")).isZero();
        assertThat(count("select count(*) from employee_email_alias")).isEqualTo(count("select count(*) from employee_email_alias where origin = 'MOVEMENT:M002'"));
    }

    @Test
    void apiExigeTrainingEExpoeOEstado() throws Exception {
        mvc.perform(get("/api/people/movements").header("X-Session-Email", "adriana.esteves.00279@example.invalid").header("X-Session-Role", "EMPLOYEE"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/people/movements/apply").header("X-Session-Email", "adriana.ramos.01875@example.invalid").header("X-Session-Role", "MANAGER"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/people/movements").header("X-Session-Email", TRAINING).header("X-Session-Role", "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(9)))
                .andExpect(jsonPath("$[0].movementId").value("M000")).andExpect(jsonPath("$[0].state").value("PENDING"));
        mvc.perform(post("/api/people/movements/apply").header("X-Session-Email", TRAINING).header("X-Session-Role", "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.status=='APPLIED')]", hasSize(9)));
        mvc.perform(post("/api/people/movements/apply").header("X-Session-Email", TRAINING).header("X-Session-Role", "TRAINING"))
                .andExpect(jsonPath("$[?(@.status=='ALREADY_APPLIED')]", hasSize(9)));
        mvc.perform(post("/api/people/movements/NAO_EXISTE/apply").header("X-Session-Email", TRAINING).header("X-Session-Role", "TRAINING"))
                .andExpect(status().isNotFound());
        // a auditoria regista quem aplicou (ator e role da sessão)
        assertThat(row("select actor_role::text r from audit_log where entity_id = 'M003' and action = 'MOVEMENT_APPLIED'")).containsEntry("r", "TRAINING");
    }

    private void insertMovement(String id, String emailBefore, String afterJson) {
        jdbc.update("""
                insert into employee_movement (movement_id, scenario, effective_date, employee_email_before, before_json, after_json)
                values (?, 'Teste', '2026-12-02', ?, '{}'::jsonb, ?::jsonb)""", id, emailBefore, afterJson);
    }
}
