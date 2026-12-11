package com.klx.learninghub;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

/** AT15: sessões demo, um único role por sessão, autorização no servidor. */
@Transactional
class SessionIT extends AbstractIntegrationTest {

    @Test
    void semCabecalhosDevolve401() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void utilizadorDesconhecidoDevolve401() throws Exception {
        mvc.perform(get("/api/me", "ninguem@example.invalid", "EMPLOYEE")).andExpect(status().isUnauthorized());
    }

    @Test
    void listaPublicaDeSessoesDemo() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/session/demo-users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[?(@.email=='" + TRAINING_FINANCE + "' && @.role=='TRAINING')]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.email=='" + TRAINING_FINANCE + "' && @.role=='FINANCE')]", hasSize(1)));
    }

    @Test
    void employeeVeOProprioPerfil() throws Exception {
        mvc.perform(get("/api/me", EMPLOYEE, "EMPLOYEE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(EMPLOYEE))
                .andExpect(jsonPath("$.role").value("EMPLOYEE"))
                .andExpect(jsonPath("$.managerEmail").value(MANAGER));
    }

    @Test
    void roleNaoAtribuidoDevolve403() throws Exception {
        mvc.perform(get("/api/me", EMPLOYEE, "TRAINING")).andExpect(status().isForbidden());
        mvc.perform(get("/api/me", EMPLOYEE, "MANAGER")).andExpect(status().isForbidden());
    }

    @Test
    void combinarRolesNaoEPermitido() throws Exception {
        mvc.perform(get("/api/me", TRAINING_FINANCE, "TRAINING,FINANCE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROLE_COMBINATION"));
        mvc.perform(MockMvcRequestBuilders.get("/api/me").header("X-Session-Email", TRAINING_FINANCE)
                        .header("X-Session-Role", "TRAINING").header("X-Session-Role", "FINANCE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROLE_COMBINATION"));
    }

    @Test
    void roleInvalidoDevolve400() throws Exception {
        mvc.perform(get("/api/me", EMPLOYEE, "ADMIN")).andExpect(status().isBadRequest());
    }

    @Test
    void mesmaPessoaComRolesDiferentesNaoCombinaPermissoes() throws Exception {
        // Pedro é Training E Finance, mas cada sessão só tem as permissões do seu role.
        mvc.perform(get("/api/config", TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        mvc.perform(get("/api/config", TRAINING_FINANCE, "FINANCE")).andExpect(status().isForbidden());
    }

    @Test
    void qualquerColaboradorAtivoPodeSerEmployeeMasNaoUmInativo() throws Exception {
        String active = jdbc.queryForObject("select primary_email from employee where is_active_flag limit 1", String.class);
        String inactive = jdbc.queryForObject("select primary_email from employee where not is_active_flag limit 1", String.class);
        mvc.perform(get("/api/me", active, "EMPLOYEE")).andExpect(status().isOk());
        mvc.perform(get("/api/me", inactive, "EMPLOYEE")).andExpect(status().isForbidden());
    }

    @Test
    void emailNaoDistingueMaiusculas() throws Exception {
        mvc.perform(get("/api/me", EMPLOYEE.toUpperCase(), "EMPLOYEE")).andExpect(status().isOk());
    }
}
