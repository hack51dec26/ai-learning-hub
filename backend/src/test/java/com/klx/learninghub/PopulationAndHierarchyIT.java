package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.people.service.HierarchyService.IssueType;
import com.klx.learninghub.support.AbstractIntegrationTest;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** População ativa (AT04 base) e hierarquia/acesso a subordinados diretos (AT07/AT15). */
@Transactional
class PopulationAndHierarchyIT extends AbstractIntegrationTest {

    @Autowired
    ActivePopulationService population;
    @Autowired
    HierarchyService hierarchy;

    private Long id(String email) {
        return jdbc.queryForObject("select employee_id from employee where primary_email = ?", Long.class, email);
    }

    /** Contagem independente da implementação (SQL puro, sem JPQL). */
    private long activeOn(String date) {
        return jdbc.queryForObject("""
                select count(*) from employee where is_active_flag
                  and coalesce(entry_date, date '0001-01-01') <= ?::date and coalesce(leave_date, date '9999-12-31') > ?::date""",
                Long.class, date, date);
    }

    @Test
    void populacaoAtivaNaDataDeReferenciaBateComSqlIndependente() {
        var p = population.population();
        assertThat(p.referenceDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(p.total()).isEqualTo(activeOn("2026-12-10")).isEqualTo(1246);
        assertThat(p.internal() + p.external()).isEqualTo(p.total());
        assertThat(p.byBusinessUnit().stream().mapToLong(ActivePopulationService.BuCount::total).sum()).isEqualTo(p.total());
    }

    @Test
    void pessoasSemBuAparecemNumBucketUnknownExplicito() {
        long semBu = jdbc.queryForObject("select count(*) from employee where is_active_flag and primary_bu is null", Long.class);
        var unknown = population.population().byBusinessUnit().stream()
                .filter(b -> b.businessUnit().equals(ActivePopulationService.UNKNOWN_BU)).findFirst().orElseThrow();
        assertThat(unknown.total()).isEqualTo(semBu).isEqualTo(2);
    }

    @Test
    void saidasDatadasEEntradasFuturasPrevalecemSobreAFlag() {
        Employee any = population.activeOnReferenceDate().get(0);
        jdbc.update("update employee set leave_date = '2026-12-10' where employee_id = ?", any.getEmployeeId());   // saída NA data: já não está ativa
        assertThat(population.population().total()).isEqualTo(1245);
        jdbc.update("update employee set leave_date = '2026-12-11' where employee_id = ?", any.getEmployeeId());   // sai amanhã: ainda ativa
        assertThat(population.population().total()).isEqualTo(1246);
        jdbc.update("update employee set leave_date = null, entry_date = '2026-12-11' where employee_id = ?", any.getEmployeeId());  // entra amanhã
        assertThat(population.population().total()).isEqualTo(1245);
    }

    @Test
    void alterarADataDeReferenciaRecalculaAPopulacao() throws Exception {
        mvc.perform(get("/api/people/population", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1246));
        mvc.perform(put("/api/config/reference_date", TRAINING_FINANCE, "TRAINING", "{\"value\":\"2026-01-01\"}")).andExpect(status().isOk());
        long esperado = activeOn("2026-01-01");
        assertThat(esperado).isNotEqualTo(1246);
        mvc.perform(get("/api/people/population", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.referenceDate").value("2026-01-01"))
                .andExpect(jsonPath("$.total").value(esperado));
    }

    @Test
    void adrianaRamosTemExatamente78SubordinadosDiretos() {
        Long ramos = id(MANAGER);
        assertThat(hierarchy.directReports(ramos, true)).hasSize(78);
        assertThat(hierarchy.directReports(ramos, false)).hasSize(57).allSatisfy(e ->
                assertThat(ActivePopulationService.isActive(e, LocalDate.of(2026, 12, 10))).isTrue());
        assertThat(hierarchy.isDirectReport(ramos, id(EMPLOYEE))).isTrue();
        assertThat(hierarchy.isDirectReport(ramos, id(TRAINING_FINANCE))).isFalse();
    }

    @Test
    void baselineSemAutoLigacoesNemCiclos_masCom181GestoresPorResolver() {
        var issues = hierarchy.graph().issues();
        assertThat(issues).noneMatch(i -> i.type() == IssueType.SELF_LINK || i.type() == IssueType.CYCLE
                || i.type() == IssueType.EXTERNAL_MANAGER);
        assertThat(issues.stream().filter(i -> i.type() == IssueType.MANAGER_UNRESOLVED)).hasSize(181);
    }

    @Test
    void autoLigacaoEReportadaERemovida() {
        Long x = id(EMPLOYEE);
        // O banco já recusa auto-ligações (CHECK employee_no_self_manager); aqui provamos também a defesa do código,
        // retirando a constraint só dentro desta transação (o DDL do Postgres é transacional e faz rollback).
        assertThat(jdbc.queryForObject("select count(*) from pg_constraint where conname = 'employee_no_self_manager'", Long.class)).isOne();
        jdbc.execute("alter table employee drop constraint employee_no_self_manager");
        jdbc.update("update employee set manager_id = employee_id where employee_id = ?", x);
        var g = hierarchy.graph();
        assertThat(g.issues()).anyMatch(i -> i.type() == IssueType.SELF_LINK && i.employeeId().equals(x));
        assertThat(hierarchy.isDirectReport(x, x)).isFalse();
        assertThat(hierarchy.directReports(x, true)).isEmpty();
    }

    @Test
    void cicloEReportadoETodasAsSuasLigacoesRemovidas() {
        // duas pessoas internas (um gestor externo nunca conta, e seria reportado como outra anomalia)
        List<Long> two = jdbc.queryForList("select employee_id from employee where employee_type = 'INTERNAL' and is_active_flag order by employee_id limit 2", Long.class);
        Long a = two.get(0);
        Long b = two.get(1);
        jdbc.update("update employee set manager_id = ? where employee_id = ?", b, a);
        jdbc.update("update employee set manager_id = ? where employee_id = ?", a, b);
        var g = hierarchy.graph();
        assertThat(g.issues().stream().filter(i -> i.type() == IssueType.CYCLE)).hasSize(1);
        assertThat(hierarchy.isDirectReport(a, b)).isFalse();
        assertThat(hierarchy.isDirectReport(b, a)).isFalse();
    }

    @Test
    void gestorExternoNuncaDaAcesso() {
        Long externo = jdbc.queryForObject("select employee_id from employee where employee_type = 'EXTERNAL' and is_active_flag limit 1", Long.class);
        Long alvo = id(EMPLOYEE);
        jdbc.update("update employee set manager_id = ? where employee_id = ?", externo, alvo);
        assertThat(hierarchy.isDirectReport(externo, alvo)).isFalse();
        assertThat(hierarchy.directReports(externo, true)).isEmpty();
        assertThat(hierarchy.graph().issues()).anyMatch(i -> i.type() == IssueType.EXTERNAL_MANAGER && i.employeeId().equals(alvo));
    }

    @Test
    void apiDeSubordinadosEPerfisRespeitaOEscopo() throws Exception {
        Long esteves = id(EMPLOYEE);
        Long pedro = id(TRAINING_FINANCE);
        mvc.perform(get("/api/people/me/direct-reports?includeInactive=true", MANAGER, "MANAGER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(78)));
        mvc.perform(get("/api/people/me/direct-reports", MANAGER, "MANAGER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(57)));
        mvc.perform(get("/api/people/me/direct-reports", EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());

        // Manager: subordinado sim (com PIFOR), não-subordinado não.
        mvc.perform(get("/api/people/" + esteves, MANAGER, "MANAGER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMPLOYEE))
                .andExpect(jsonPath("$.pifor.matched").value(true)).andExpect(jsonPath("$.pifor.codes").isNotEmpty());
        mvc.perform(get("/api/people/" + pedro, MANAGER, "MANAGER")).andExpect(status().isForbidden());
        // Employee: só o próprio. Finance: só o próprio. Training: qualquer.
        mvc.perform(get("/api/people/" + esteves, EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk());
        mvc.perform(get("/api/people/" + pedro, EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/people/" + esteves, TRAINING_FINANCE, "FINANCE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/people/" + pedro, TRAINING_FINANCE, "FINANCE")).andExpect(status().isOk());
        mvc.perform(get("/api/people/" + esteves, TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        // Inexistente é indistinguível de fora do escopo
        mvc.perform(get("/api/people/99999999", TRAINING_FINANCE, "TRAINING")).andExpect(status().isForbidden());
    }

    @Test
    void apiDeIdentidadeEAnomalias() throws Exception {
        mvc.perform(get("/api/people/identity?email=ADRIANA.RAMOS.01875@example.invalid", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FOUND"));
        mvc.perform(get("/api/people/identity?email=nao@existe.invalid", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.status").value("NOT_FOUND"));
        mvc.perform(get("/api/people/hierarchy/issues?limit=5", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.countByType.MANAGER_UNRESOLVED").value(181))
                .andExpect(jsonPath("$.items", hasSize(5)));
        mvc.perform(get("/api/people/population", MANAGER, "MANAGER")).andExpect(status().isForbidden());
        mvc.perform(get("/api/people/identity?email=x", EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
    }
}
