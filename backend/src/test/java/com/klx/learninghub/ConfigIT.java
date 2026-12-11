package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.core.service.ConfigChangedEvent;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.support.AbstractIntegrationTest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** AT05: parâmetros persistidos, validados, auditados e restauráveis para a baseline. */
@Transactional
@RecordApplicationEvents
class ConfigIT extends AbstractIntegrationTest {

    @Autowired
    ConfigService config;

    @Autowired
    ApplicationEvents events;

    private long auditCount(String action) {
        return jdbc.queryForObject("select count(*) from audit_log where action = ?", Long.class, action);
    }

    @Test
    void baselineTem16ParametrosNaoModificados() throws Exception {
        mvc.perform(get("/api/config", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(16)))
                .andExpect(jsonPath("$[?(@.modified==true)]", hasSize(0)))
                .andExpect(jsonPath("$[?(@.key=='reference_date')].value").value("2026-12-10"));
        assertThat(config.referenceDate()).isEqualTo(LocalDate.of(2026, 12, 10));
    }

    @Test
    void alterarDataDeReferenciaPersisteAuditaEPublicaEvento() throws Exception {
        mvc.perform(put("/api/config/reference_date", TRAINING_FINANCE, "TRAINING", "{\"value\":\"2026-12-20\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value("2026-12-20"))
                .andExpect(jsonPath("$.defaultValue").value("2026-12-10"))
                .andExpect(jsonPath("$.modified").value(true));

        assertThat(config.referenceDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        Map<String, Object> row = jdbc.queryForMap("""
                select actor_role::text role, entity_id, before_value::text b, after_value::text a, a.actor_employee_id
                from audit_log a where action = 'CONFIG_UPDATED' and entity_id = 'reference_date'""");
        assertThat(row.get("role")).isEqualTo("TRAINING");
        assertThat((String) row.get("b")).contains("2026-12-10");
        assertThat((String) row.get("a")).contains("2026-12-20");
        assertThat(row.get("actor_employee_id")).isNotNull();
        assertThat(events.stream(ConfigChangedEvent.class).count()).isEqualTo(1);
    }

    @Test
    void valoresInvalidosSaoRejeitadosENadaEGravado() throws Exception {
        for (String body : List.of("{\"value\":\"20/12/2026\"}", "{\"value\":20261220}", "{\"value\":null}", "{}")) {
            mvc.perform(put("/api/config/reference_date", TRAINING_FINANCE, "TRAINING", body)).andExpect(status().isBadRequest());
        }
        mvc.perform(put("/api/config/warning_window_short_days", TRAINING_FINANCE, "TRAINING", "{\"value\":-1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONFIG_VALUE"));
        mvc.perform(put("/api/config/warning_window_short_days", TRAINING_FINANCE, "TRAINING", "{\"value\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/config/at_risk_counts_as_compliant", TRAINING_FINANCE, "TRAINING", "{\"value\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/config/reporting_interval", TRAINING_FINANCE, "TRAINING",
                "{\"value\":{\"start\":\"2026-12-10\",\"end\":\"2026-01-01\"}}")).andExpect(status().isBadRequest());
        assertThat(config.referenceDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(auditCount("CONFIG_UPDATED")).isZero();
    }

    @Test
    void chaveDesconhecidaDevolve404() throws Exception {
        mvc.perform(put("/api/config/nao_existe", TRAINING_FINANCE, "TRAINING", "{\"value\":1}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/config/nao_existe", TRAINING_FINANCE, "TRAINING")).andExpect(status().isNotFound());
    }

    @Test
    void mesmoValorNaoAudita() throws Exception {
        mvc.perform(put("/api/config/reference_date", TRAINING_FINANCE, "TRAINING", "{\"value\":\"2026-12-10\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.modified").value(false));
        assertThat(auditCount("CONFIG_UPDATED")).isZero();
    }

    @Test
    void restaurarDefeitosReproduzAbaseline() throws Exception {
        mvc.perform(put("/api/config/warning_window_short_days", TRAINING_FINANCE, "TRAINING", "{\"value\":5}")).andExpect(status().isOk());
        mvc.perform(post("/api/config/warning_window_short_days/reset", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(15))
                .andExpect(jsonPath("$.modified").value(false));
        // o histórico anterior é preservado: alteração + restauro
        assertThat(auditCount("CONFIG_UPDATED")).isEqualTo(1);
        assertThat(auditCount("CONFIG_RESET")).isEqualTo(1);
        // restaurar o que já está nos defeitos é no-op
        mvc.perform(post("/api/config/warning_window_short_days/reset", TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        assertThat(auditCount("CONFIG_RESET")).isEqualTo(1);
    }

    @Test
    void soATrainingConfigura() throws Exception {
        for (String role : List.of("EMPLOYEE", "MANAGER", "FINANCE")) {
            String email = role.equals("EMPLOYEE") ? EMPLOYEE : role.equals("MANAGER") ? MANAGER : TRAINING_FINANCE;
            mvc.perform(put("/api/config/reference_date", email, role, "{\"value\":\"2026-12-20\"}")).andExpect(status().isForbidden());
            mvc.perform(get("/api/config", email, role)).andExpect(status().isForbidden());
        }
        assertThat(config.referenceDate()).isEqualTo(LocalDate.of(2026, 12, 10));
    }
}
