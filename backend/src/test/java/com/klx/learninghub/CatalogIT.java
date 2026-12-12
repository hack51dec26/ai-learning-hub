package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** AT10: criar, validar, pesquisar, editar e desativar cursos sem tocar nas obrigações existentes. */
@Transactional
class CatalogIT extends AbstractIntegrationTest {

    @Autowired
    CatalogService catalog;

    private static final String VALID = """
            {"provider":"LINKEDIN","title":"Liderança prática","description":"Curso de gestão de equipas","category":"Leadership",
             "durationHours":2.5,"costEur":0,"externalUrl":"https://learning.example.invalid/linkedin/lead-1"}""";

    private String create(String json) throws Exception {
        var res = mvc.perform(post("/api/catalog/courses", TRAINING_FINANCE, "TRAINING").contentType("application/json").content(json))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(res.getResponse().getContentAsString(), "$.courseId");
    }

    @Test
    void baselineTem385CursosAtivosComCategorias() throws Exception {
        mvc.perform(get("/api/catalog/courses?size=1", TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(385));
        assertThat(catalog.categories()).isNotEmpty().contains("Compliance");
    }

    @Test
    void criaCursoComIdSequencialEAuditoria() throws Exception {
        String id = create(VALID);
        long max = jdbc.queryForObject("select max(substring(course_id from 2)::int) from course where course_id <> ?", Long.class, id);
        assertThat(id).isEqualTo("C%05d".formatted(max + 1));
        mvc.perform(get("/api/catalog/courses/" + id, TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.provider").value("LINKEDIN"))
                .andExpect(jsonPath("$.providerContentId").value("LOCAL-" + id)).andExpect(jsonPath("$.durationHours").value(2.5));
        assertThat(jdbc.queryForObject("select actor_role::text from audit_log where action='COURSE_CREATED' and entity_id = ?", String.class, id)).isEqualTo("TRAINING");
    }

    @Test
    void validaCamposObrigatoriosEFormatos() throws Exception {
        String[] invalid = {
                "{\"provider\":\"LINKEDIN\",\"externalUrl\":\"https://x.example.invalid/a\"}",                                  // sem título
                "{\"provider\":\"LINKEDIN\",\"title\":\"  \",\"externalUrl\":\"https://x.example.invalid/a\"}",                 // título em branco
                "{\"title\":\"T\",\"externalUrl\":\"https://x.example.invalid/a\"}",                                           // sem fornecedor
                "{\"provider\":\"LINKEDIN\",\"title\":\"T\"}",                                                                // ativo sem URL
                "{\"provider\":\"LINKEDIN\",\"title\":\"T\",\"externalUrl\":\"ftp://x.example.invalid/a\"}",                  // URL não http(s)
                "{\"provider\":\"LINKEDIN\",\"title\":\"T\",\"externalUrl\":\"não é url\"}",
                "{\"provider\":\"LINKEDIN\",\"title\":\"T\",\"externalUrl\":\"https://x.example.invalid/a\",\"costEur\":-1}",   // custo negativo
                "{\"provider\":\"LINKEDIN\",\"title\":\"T\",\"externalUrl\":\"https://x.example.invalid/a\",\"durationHours\":-2}"};
        for (String body : invalid) {
            mvc.perform(post("/api/catalog/courses", TRAINING_FINANCE, "TRAINING").contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        mvc.perform(post("/api/catalog/courses", TRAINING_FINANCE, "TRAINING").contentType("application/json").content("{\"provider\":\"COURSERA\"}"))
                .andExpect(status().isBadRequest());   // fornecedor desconhecido
        assertThat(jdbc.queryForObject("select count(*) from course", Long.class)).isEqualTo(385);
    }

    @Test
    void naoPermiteDoisCursosComOMesmoConteudoDoMesmoFornecedor() throws Exception {
        String body = VALID.replace("\"title\"", "\"providerContentId\":\"LI-777\",\"title\"");
        create(body);
        mvc.perform(post("/api/catalog/courses", TRAINING_FINANCE, "TRAINING").contentType("application/json").content(body))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COURSE_DUPLICATE"));
    }

    @Test
    void pesquisaEFiltros() throws Exception {
        String id = create(VALID);
        mvc.perform(get("/api/catalog/courses?q=liderança", TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].courseId").value(id));
        mvc.perform(get("/api/catalog/courses?q=GESTÃO DE EQUIPAS", TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.totalElements").value(1));   // também na descrição
        mvc.perform(get("/api/catalog/courses?q=%25", TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.totalElements").value(0));              // % é literal, não curinga
        mvc.perform(get("/api/catalog/courses?category=leadership&provider=LINKEDIN", TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/catalog/courses?provider=IFCAM&category=Compliance&size=5", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.items[0].provider").value("IFCAM")).andExpect(jsonPath("$.items", hasSize(5)));
        mvc.perform(get("/api/catalog/courses?provider=IFCAM", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.totalElements").value(jdbc.queryForObject("select count(*) from course where provider='IFCAM'", Long.class)));
    }

    @Test
    void editaRegistandoSoOQueMudou() throws Exception {
        String id = create(VALID);
        String edited = VALID.replace("Liderança prática", "Liderança avançada").replace("\"costEur\":0", "\"costEur\":49.9");
        mvc.perform(put("/api/catalog/courses/" + id, TRAINING_FINANCE, "TRAINING", edited)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Liderança avançada")).andExpect(jsonPath("$.costEur").value(49.9))
                .andExpect(jsonPath("$.urlProvenance").value(startsWith("Entered")));
        var audit = jdbc.queryForMap("select before_value::text b, after_value::text a from audit_log where action='COURSE_UPDATED' and entity_id = ?", id);
        assertThat(audit.get("b").toString()).contains("Liderança prática").doesNotContain("category");
        assertThat(audit.get("a").toString()).contains("Liderança avançada").contains("49.90");
        // editar sem alterar nada não audita
        mvc.perform(put("/api/catalog/courses/" + id, TRAINING_FINANCE, "TRAINING", edited)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action='COURSE_UPDATED' and entity_id = ?", Long.class, id)).isOne();
        // um curso ativo não pode ficar sem URL
        mvc.perform(put("/api/catalog/courses/" + id, TRAINING_FINANCE, "TRAINING", edited.replaceAll(",\\s*\"externalUrl\":\"[^\"]*\"", "")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void desativarBloqueiaNovasAtribuicoesMasPreservaAsObrigacoesExistentes() throws Exception {
        // curso com atribuição pendente na baseline
        String courseId = jdbc.queryForObject("select course_id from training_assignment where type = 'MANDATORY' and target_date is not null group by course_id order by count(*) desc limit 1", String.class);
        var before = jdbc.queryForMap("select count(*) n, min(target_date)::text d from training_assignment where type = 'MANDATORY' and course_id = ?", courseId);
        assertThat((Long) before.get("n")).isPositive();
        String hash = jdbc.queryForObject("select md5(string_agg(a::text, '|' order by assignment_id)) from training_assignment a where course_id = ?", String.class, courseId);

        mvc.perform(post("/api/catalog/courses/" + courseId + "/deactivate", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.deactivatedAt").isNotEmpty());

        // novas inscrições/atribuições passam a ser recusadas (guarda usada pelas fases seguintes)
        assertThatThrownBy(() -> catalog.requireActive(courseId)).isInstanceOf(ApiException.BusinessRule.class).hasMessageContaining("desativado");
        // as obrigações existentes ficam exatamente iguais (prazos, estados, tudo)
        assertThat(jdbc.queryForObject("select md5(string_agg(a::text, '|' order by assignment_id)) from training_assignment a where course_id = ?", String.class, courseId)).isEqualTo(hash);
        // o curso continua a existir e visível para Training; não para os restantes
        mvc.perform(get("/api/catalog/courses/" + courseId, TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(get("/api/catalog/courses/" + courseId, EMPLOYEE, "EMPLOYEE")).andExpect(status().isNotFound());
        mvc.perform(get("/api/catalog/courses?q=" + courseId.toLowerCase() + "&size=1", EMPLOYEE, "EMPLOYEE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/catalog/courses?active=false&size=1", TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.totalElements").value(1));
        // idempotente e auditado uma vez; reativar repõe
        mvc.perform(post("/api/catalog/courses/" + courseId + "/deactivate", TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action='COURSE_DEACTIVATED' and entity_id = ?", Long.class, courseId)).isOne();
        mvc.perform(post("/api/catalog/courses/" + courseId + "/reactivate", TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.active").value(true));
        assertThat(catalog.requireActive(courseId).getCourseId()).isEqualTo(courseId);
    }

    @Test
    void soTrainingAlteraOCatalogo() throws Exception {
        for (String[] s : new String[][] {{EMPLOYEE, "EMPLOYEE"}, {MANAGER, "MANAGER"}, {TRAINING_FINANCE, "FINANCE"}}) {
            mvc.perform(post("/api/catalog/courses", s[0], s[1]).contentType("application/json").content(VALID)).andExpect(status().isForbidden());
            mvc.perform(post("/api/catalog/courses/C00001/deactivate", s[0], s[1])).andExpect(status().isForbidden());
            mvc.perform(put("/api/catalog/courses/C00001", s[0], s[1], VALID)).andExpect(status().isForbidden());
            mvc.perform(get("/api/catalog/courses?size=1", s[0], s[1])).andExpect(status().isOk());   // consultar é para todos
        }
        mvc.perform(get("/api/catalog/courses/NAO_EXISTE", TRAINING_FINANCE, "TRAINING")).andExpect(status().isNotFound());
    }
}
