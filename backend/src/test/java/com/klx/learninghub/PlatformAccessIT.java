package com.klx.learninghub;

import static com.klx.learninghub.support.Uploads.IFCAM_NAME;
import static com.klx.learninghub.support.Uploads.LINKEDIN_NAME;
import static com.klx.learninghub.support.Uploads.PLURALSIGHT_NAME;
import static com.klx.learninghub.support.Uploads.resource;
import static com.klx.learninghub.support.Uploads.upload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.support.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/** AT11: associação por atividade ≠ direito de acesso; sem estado fornecido é Unknown. */
@Transactional
class PlatformAccessIT extends AbstractIntegrationTest {

    private void importAll() throws Exception {
        mvc.perform(upload("ifcam", IFCAM_NAME, resource("ifcam.csv"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        mvc.perform(upload("linkedin", LINKEDIN_NAME, resource("linkedin.csv"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        mvc.perform(upload("pluralsight", PLURALSIGHT_NAME, resource("pluralsight.csv"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
    }

    @Test
    void atividadeSemFixtureDeAcessoFicaUnknown_eEstadosExplicitosMostram() throws Exception {
        importAll();
        // Colaborador com atividade LinkedIn identificada mas SEM linha em platform_access para LinkedIn
        Map<String, Object> noFixture = jdbc.queryForMap("""
                select e.employee_id id, e.primary_email email from learning_activity a join employee e on e.employee_id = a.employee_id
                where a.provider = 'LINKEDIN' and a.identity_status = 'RESOLVED'
                  and not exists (select 1 from platform_access x where x.employee_id = a.employee_id and x.provider = 'LINKEDIN') limit 1""");
        mvc.perform(get("/api/platform-access/employees/" + noFixture.get("id"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].association.evidenced").value(true))
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].association.activityRecords").value(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.greaterThan(0))))
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].entitlement.state").value("UNKNOWN"));

        // Estados explícitos fornecidos
        Map<String, Object> active = jdbc.queryForMap("select employee_id id, provider::text p, renewal_date::text r from platform_access where state = 'ACTIVE' limit 1");
        Map<String, Object> inactive = jdbc.queryForMap("select employee_id id, provider::text p from platform_access where state = 'INACTIVE' limit 1");
        mvc.perform(get("/api/platform-access/employees/" + active.get("id"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$[?(@.provider=='" + active.get("p") + "')].entitlement.state").value("ACTIVE"));
        mvc.perform(get("/api/platform-access/employees/" + inactive.get("id"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$[?(@.provider=='" + inactive.get("p") + "')].entitlement.state").value("INACTIVE"));
    }

    @Test
    void estadoInactiveComAtividadeNaoVirraActiveEAtividadeNuncaConcedeAcesso() throws Exception {
        // Um colaborador com acesso INACTIVE a LinkedIn e atividade LinkedIn importada continua INACTIVE.
        Long id = jdbc.queryForObject("select employee_id from employee where primary_email = ?", Long.class, EMPLOYEE);
        jdbc.update("insert into platform_access (access_id, employee_id, provider, state, provenance) values ('ACC-T1', ?, 'LINKEDIN', 'INACTIVE', 'test')", id);
        String csv = "Name,Email,Unique User ID,Content Name,Content Type,Content ID,Hours Viewed (LinkedIn Learning and Organization Content Only),Percent Completed,Started (PST/PDT),Last Viewed During Time Range (PST/PDT),Completed At (PST/PDT)\n"
                + "A," + EMPLOYEE + ",U1,X,Course,774893,00:30:00,100%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\"10/3/26, 10:00 AM\"\n";
        mvc.perform(upload("linkedin", LINKEDIN_NAME, csv.getBytes(), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        mvc.perform(get("/api/platform-access/me", EMPLOYEE, "EMPLOYEE")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].association.evidenced").value(true))
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].entitlement.state").value("INACTIVE"))
                .andExpect(jsonPath("$[?(@.provider=='PLURALSIGHT')].association.evidenced").value(false))
                .andExpect(jsonPath("$[?(@.provider=='PLURALSIGHT')].entitlement.state").value("UNKNOWN"));
    }

    @Test
    void visaoDaOrganizacaoSomaAtivosInativosEDesconhecidos() throws Exception {
        importAll();
        long activeEmployees = 1246;
        long activeFixtures = jdbc.queryForObject("""
                select count(*) from platform_access x join employee e on e.employee_id = x.employee_id
                where x.provider = 'LINKEDIN' and x.state = 'ACTIVE' and e.is_active_flag
                  and coalesce(e.entry_date,'0001-01-01') <= '2026-12-10' and coalesce(e.leave_date,'9999-12-31') > '2026-12-10'""", Long.class);
        mvc.perform(get("/api/platform-access", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].activeEmployees").value((int) activeEmployees))
                .andExpect(jsonPath("$[?(@.provider=='LINKEDIN')].entitlementActive").value((int) activeFixtures));
        // Active + Inactive + Unknown = pessoas ativas, por fornecedor
        var json = mvc.perform(get("/api/platform-access", TRAINING_FINANCE, "TRAINING")).andReturn().getResponse().getContentAsString();
        List<Integer> sums = com.jayway.jsonpath.JsonPath.read(json, "$[*].entitlementActive");
        List<Integer> inact = com.jayway.jsonpath.JsonPath.read(json, "$[*].entitlementInactive");
        List<Integer> unk = com.jayway.jsonpath.JsonPath.read(json, "$[*].entitlementUnknown");
        for (int i = 0; i < 3; i++) {
            assertThat(sums.get(i) + inact.get(i) + unk.get(i)).isEqualTo(1246);
        }
    }

    @Test
    void escopoDeVisibilidade() throws Exception {
        Long esteves = jdbc.queryForObject("select employee_id from employee where primary_email = ?", Long.class, EMPLOYEE);
        Long pedro = jdbc.queryForObject("select employee_id from employee where primary_email = ?", Long.class, TRAINING_FINANCE);
        mvc.perform(get("/api/platform-access/employees/" + esteves, MANAGER, "MANAGER")).andExpect(status().isOk());       // subordinado
        mvc.perform(get("/api/platform-access/employees/" + pedro, MANAGER, "MANAGER")).andExpect(status().isForbidden());  // não subordinado
        mvc.perform(get("/api/platform-access/employees/" + pedro, EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/platform-access/employees/" + esteves, TRAINING_FINANCE, "FINANCE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/platform-access", EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
    }
}
