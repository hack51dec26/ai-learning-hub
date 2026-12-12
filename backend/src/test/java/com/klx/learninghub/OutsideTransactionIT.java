package com.klx.learninghub;

import static com.klx.learninghub.support.Uploads.LINKEDIN_NAME;
import static com.klx.learninghub.support.Uploads.text;
import static com.klx.learninghub.support.Uploads.upload;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.support.IsolatedDatabaseIT;
import org.junit.jupiter.api.Test;

/**
 * Os restantes testes correm dentro de uma transação, o que esconde erros de carregamento lazy (LazyInitializationException)
 * que em produção (open-in-view desligado) rebentam. Aqui os endpoints correm SEM transação, como na aplicação real.
 */
class OutsideTransactionIT extends IsolatedDatabaseIT {

    private static final String T = "pedro.almeida.luar.00030@example.invalid";

    @Test
    void endpointsQueMapeiamEntidadesFuncionamForaDeUmaTransacao() throws Exception {
        String csv = "Name,Email,Unique User ID,Content Name,Content Type,Content ID,Hours Viewed (LinkedIn Learning and Organization Content Only),Percent Completed,Started (PST/PDT),Last Viewed During Time Range (PST/PDT),Completed At (PST/PDT)\n"
                + "A,desconhecido@example.invalid,U1,X,Course,774893,00:30:00,100%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\"10/3/26, 10:00 AM\"\n";
        mvc.perform(upload("linkedin", LINKEDIN_NAME, text(csv), T, "TRAINING")).andExpect(status().isOk());

        mvc.perform(get("/api/imports/diagnostics?code=UNRESOLVED_IDENTITY").header("X-Session-Email", T).header("X-Session-Role", "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].fileName").value(LINKEDIN_NAME)).andExpect(jsonPath("$.items[0].sourceRow").value(2));
        for (String url : new String[] {"/api/imports", "/api/imports/1", "/api/audit?action=IMPORT_COMPLETED", "/api/activity?identityStatus=UNRESOLVED",
                "/api/activity/summary", "/api/platform-access", "/api/catalog/courses?size=3", "/api/catalog/categories", "/api/config",
                "/api/people/population", "/api/people/hierarchy/issues", "/api/people/movements", "/api/people/30", "/api/me"}) {
            mvc.perform(get(url).header("X-Session-Email", T).header("X-Session-Role", "TRAINING")).andExpect(status().isOk());
        }
        mvc.perform(get("/api/people/me/direct-reports").header("X-Session-Email", "adriana.ramos.01875@example.invalid").header("X-Session-Role", "MANAGER")).andExpect(status().isOk());
        mvc.perform(get("/api/platform-access/me").header("X-Session-Email", "adriana.esteves.00279@example.invalid").header("X-Session-Role", "EMPLOYEE")).andExpect(status().isOk());
        mvc.perform(post("/api/catalog/courses/C00001/deactivate").header("X-Session-Email", T).header("X-Session-Role", "TRAINING")).andExpect(status().isOk());
        mvc.perform(post("/api/config/reference_date/reset").header("X-Session-Email", T).header("X-Session-Role", "TRAINING")).andExpect(status().isOk());
    }
}
