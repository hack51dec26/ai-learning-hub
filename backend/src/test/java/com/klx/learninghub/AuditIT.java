package com.klx.learninghub;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/** AT14 (base): consulta do trilho de auditoria, com proveniência de ficheiro. */
@Transactional
class AuditIT extends AbstractIntegrationTest {

    @Test
    void cargaInicialEstaAuditadaComLoteDeOrigem() throws Exception {
        mvc.perform(get("/api/audit?action=INITIAL_LOAD&size=100", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(17))
                .andExpect(jsonPath("$.items[0].importBatchId").isNumber())
                .andExpect(jsonPath("$.items[0].entityType").value("import_batch"));
    }

    @Test
    void filtrosEPaginacao() throws Exception {
        mvc.perform(get("/api/audit?entityType=nao_existe", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(get("/api/audit?size=3&page=1", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.page").value(1));
        mvc.perform(get("/api/audit?size=100000", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.size", lessThanOrEqualTo(200)));
    }

    @Test
    void soATrainingConsulta() throws Exception {
        mvc.perform(get("/api/audit", EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/audit", MANAGER, "MANAGER")).andExpect(status().isForbidden());
    }
}
