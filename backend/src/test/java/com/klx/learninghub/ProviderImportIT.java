package com.klx.learninghub;

import static com.klx.learninghub.support.Uploads.IFCAM_NAME;
import static com.klx.learninghub.support.Uploads.LINKEDIN_NAME;
import static com.klx.learninghub.support.Uploads.PLURALSIGHT_NAME;
import static com.klx.learninghub.support.Uploads.resource;
import static com.klx.learninghub.support.Uploads.text;
import static com.klx.learninghub.support.Uploads.upload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.klx.learninghub.support.AbstractIntegrationTest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/**
 * AT02: importar os três extratos (duas vezes), com os valores esperados calculados à parte (Python) a partir dos
 * ficheiros e do registo de RH. Tudo em transação: nada fica gravado entre testes.
 */
@Transactional
class ProviderImportIT extends AbstractIntegrationTest {

    private void importOk(String provider, String name, byte[] bytes) throws Exception {
        mvc.perform(upload(provider, name, bytes, TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
    }

    private Map<String, Object> summary(String source) {
        return jdbc.queryForMap("""
                select count(*) records,
                       count(*) filter (where identity_status='RESOLVED') resolved,
                       count(*) filter (where identity_status='UNRESOLVED') unresolved,
                       count(*) filter (where identity_status='RESOLVED' and is_completed) completed,
                       count(*) filter (where identity_status='RESOLVED' and observed_hours is null) missing_hours,
                       coalesce(sum(observed_hours) filter (where identity_status='RESOLVED'),0) hours,
                       count(distinct employee_id) employees
                from learning_activity where source = ?::activity_source""", source);
    }

    // ---------- IFCAM ----------

    @Test
    void ifcamImportaE3837DasLinhasCasamEAs33FicamPorResolver() throws Exception {
        mvc.perform(upload("ifcam", IFCAM_NAME, resource("ifcam.csv"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows").value(3870))
                .andExpect(jsonPath("$.inserted").value(3870))
                .andExpect(jsonPath("$.duplicates").value(0))
                .andExpect(jsonPath("$.resolved").value(3837))
                .andExpect(jsonPath("$.unresolved").value(33))
                .andExpect(jsonPath("$.diagnosticsByCode.UNRESOLVED_IDENTITY").value(33))
                .andExpect(jsonPath("$.diagnosticsByCode.COMPLETION_WITHOUT_EVIDENCE").value(5))
                .andExpect(jsonPath("$.fileAlreadyImported").value(false));

        Map<String, Object> s = summary("IFCAM");
        assertThat(s.get("records")).isEqualTo(3870L);
        assertThat(s.get("completed")).isEqualTo(1918L);             // só com data de primeira conclusão
        assertThat(s.get("missing_hours")).isEqualTo(1748L);         // horas em falta ficam NULL (não zero)
        assertThat((BigDecimal) s.get("hours")).isCloseTo(new BigDecimal("2684.9308"), org.assertj.core.data.Offset.offset(new BigDecimal("0.0001")));   // minutos / 60
        assertThat(s.get("employees")).isEqualTo(192L);
    }

    @Test
    void reimportarNaoAlteraNada() throws Exception {
        importOk("ifcam", IFCAM_NAME, resource("ifcam.csv"));
        Map<String, Object> before = summary("IFCAM");
        long diagnostics = jdbc.queryForObject("select count(*) from import_diagnostic", Long.class);

        mvc.perform(upload("ifcam", IFCAM_NAME, resource("ifcam.csv"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(0))
                .andExpect(jsonPath("$.duplicates").value(3870))
                .andExpect(jsonPath("$.fileAlreadyImported").value(true));

        assertThat(summary("IFCAM")).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from import_diagnostic", Long.class)).isEqualTo(diagnostics);   // sem diagnósticos repetidos
        assertThat(jdbc.queryForObject("select count(*) from import_batch where file_kind = 'IFCAM'", Long.class)).isEqualTo(2);   // a tentativa fica registada
    }

    @Test
    void ifcamConclusaoExigeEvidenciaEHorasSaoMinutosSobre60() throws Exception {
        String header = "ExternalId;Email address;ID;Grouping code;Formation;Date de la première complétude;1ère complétude;Success;Progression %;Temps passé (min);Durée estimée (en minutes);Dernier accès;Start of registration\n";
        String csv = header
                // 1: Success + 100% mas SEM evidência -> não concluído, com diagnóstico
                + "H1;" + EMPLOYEE + ";" + EMPLOYEE + ";FOR-5738;A;;;Yes;100.0;90;60;01/12/2026;01/11/2026\n"
                // 2: só "1ère complétude" (alternativa) -> concluído
                + "H1;" + EMPLOYEE + ";" + EMPLOYEE + ";FOR-3194;B;;15/12/2023;;50;30;35;;01/11/2026\n"
                // 3: data/hora de primeira conclusão
                + "H1;" + EMPLOYEE + ";" + EMPLOYEE + ";FOR-3194;C;15/12/2023 15:29;;;100;;;;01/11/2026\n";
        mvc.perform(upload("ifcam", IFCAM_NAME, text(csv), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diagnosticsByCode.COMPLETION_WITHOUT_EVIDENCE").value(1));

        var rows = jdbc.queryForList("select content_name n, is_completed c, observed_hours h, estimated_hours e, activity_date::text d, progress_percent p from learning_activity where source='IFCAM' order by source_row");
        assertThat(rows.get(0)).containsEntry("c", false);
        assertThat((BigDecimal) rows.get(0).get("h")).isEqualByComparingTo("1.5");        // 90 min
        assertThat((BigDecimal) rows.get(0).get("e")).isEqualByComparingTo("1");          // estimativa à parte
        assertThat(rows.get(0)).containsEntry("d", "2026-12-01");                          // último acesso
        assertThat(rows.get(1)).containsEntry("c", true).containsEntry("d", "2023-12-15"); // sem acesso: data de conclusão
        assertThat(rows.get(2)).containsEntry("c", true).containsEntry("h", null);          // horas em falta: NULL
        assertThat(rows.get(2)).containsEntry("d", "2023-12-15");
    }

    @Test
    void registosGenuinosIdenticosMantemSeEReimportarNaoOsMultiplica() throws Exception {
        String row = "H1;" + EMPLOYEE + ";" + EMPLOYEE + ";FOR-5738;A;;;;;10;;01/12/2026;01/11/2026\n";
        String csv = "ExternalId;Email address;ID;Grouping code;Formation;Date de la première complétude;1ère complétude;Success;Progression %;Temps passé (min);Durée estimée (en minutes);Dernier accès;Start of registration\n" + row + row;
        mvc.perform(upload("ifcam", IFCAM_NAME, text(csv), TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.inserted").value(2));
        mvc.perform(upload("ifcam", IFCAM_NAME, text(csv), TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.inserted").value(0)).andExpect(jsonPath("$.duplicates").value(2));
        assertThat(jdbc.queryForObject("select count(*) from learning_activity where source = 'IFCAM'", Long.class)).isEqualTo(2);
    }

    @Test
    void externalIdEmConflitoComOEmailDeixaALinhaAmbigua() throws Exception {
        Long other = jdbc.queryForObject("select employee_id from employee where ifcam_external_id is not null and primary_email <> ? limit 1", Long.class, EMPLOYEE);
        String extOfOther = jdbc.queryForObject("select ifcam_external_id from employee where employee_id = ?", String.class, other);
        String csv = "ExternalId;Email address;ID;Grouping code;Formation;Date de la première complétude;Progression %;Temps passé (min);Dernier accès\n"
                + extOfOther + ";" + EMPLOYEE + ";" + EMPLOYEE + ";FOR-5738;A;;;10;01/12/2026\n";
        mvc.perform(upload("ifcam", IFCAM_NAME, text(csv), TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.ambiguous").value(1)).andExpect(jsonPath("$.diagnosticsByCode.IDENTITY_CONFLICT").value(1));
        assertThat(jdbc.queryForObject("select employee_id from learning_activity where source = 'IFCAM'", Long.class)).isNull();
    }

    // ---------- LinkedIn ----------

    @Test
    void linkedInConclusaoHorasEFusoDoPacifico() throws Exception {
        mvc.perform(upload("linkedin", LINKEDIN_NAME, resource("linkedin.csv"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows").value(603)).andExpect(jsonPath("$.inserted").value(603))
                .andExpect(jsonPath("$.resolved").value(603)).andExpect(jsonPath("$.unresolved").value(0));

        Map<String, Object> s = summary("LINKEDIN");
        assertThat(s.get("completed")).isEqualTo(431L);
        assertThat(s.get("missing_hours")).isEqualTo(262L);
        assertThat((BigDecimal) s.get("hours")).isCloseTo(new BigDecimal("204.6858"), org.assertj.core.data.Offset.offset(new BigDecimal("0.0001")));     // hh:mm:ss -> horas decimais
        assertThat(s.get("employees")).isEqualTo(87L);

        // "10/29/26, 1:36 AM" em hora do Pacífico (PDT, UTC-7) = 08:36 UTC; "01:04:47" = 1.0797 h
        Map<String, Object> row = jdbc.queryForMap("""
                select completed_at at time zone 'UTC' as utc, observed_hours h, period_label from learning_activity
                where source = 'LINKEDIN' and provider_content_id = '774893' and raw_record->>'Email' = 'bruno.neves.00736@example.invalid'
                  and raw_record->>'Completed At (PST/PDT)' = '10/29/26, 1:36 AM'""");
        assertThat(row.get("utc").toString()).startsWith("2026-10-29 08:36");
        assertThat((BigDecimal) row.get("h")).isEqualByComparingTo("1.0797222222");
        assertThat(row.get("period_label")).isEqualTo("30Sep2026-31Oct2026");
    }

    @Test
    void linkedInSemPercentagemNemHorasMantemEmFaltaENaoZero() throws Exception {
        String h = "Name,Email,Unique User ID,Content Name,Content Type,Content ID,Hours Viewed (LinkedIn Learning and Organization Content Only),Percent Completed,Started (PST/PDT),Last Viewed During Time Range (PST/PDT),Completed At (PST/PDT)\n";
        String csv = h
                + "A," + EMPLOYEE + ",U1,Curso A,Course,774893,,100%,\"11/2/26, 9:00 AM\",\"11/2/26, 10:00 AM\",\n"          // 100% sem Completed At -> concluído
                + "A," + EMPLOYEE + ",U1,Curso B,Course,127628121,0.75,40%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\n"      // horas decimais
                + "A," + EMPLOYEE + ",U1,Curso C,Course,127628121,xx,10%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\n";       // horas inválidas
        mvc.perform(upload("linkedin", LINKEDIN_NAME, text(csv), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diagnosticsByCode.INVALID_VALUE").value(1));
        var rows = jdbc.queryForList("select is_completed c, observed_hours h, progress_percent p from learning_activity where source = 'LINKEDIN' order by source_row");
        assertThat(rows.get(0)).containsEntry("c", true).containsEntry("h", null);
        assertThat(rows.get(1)).containsEntry("c", false);
        assertThat((BigDecimal) rows.get(1).get("h")).isEqualByComparingTo("0.75");
        assertThat(rows.get(2)).containsEntry("h", null);   // inválido rejeitado, nunca zero
    }

    // ---------- Pluralsight ----------

    @Test
    void pluralsightEscala01TotalHoursEDuracaoEstimadaNuncaContam() throws Exception {
        mvc.perform(upload("pluralsight", PLURALSIGHT_NAME, resource("pluralsight.csv"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows").value(67)).andExpect(jsonPath("$.inserted").value(67));
        Map<String, Object> s = summary("PLURALSIGHT");
        assertThat(s.get("completed")).isEqualTo(54L);                                 // só raw == 1
        assertThat((BigDecimal) s.get("hours")).isCloseTo(new BigDecimal("41.4267"), org.assertj.core.data.Offset.offset(new BigDecimal("0.0001")));       // TotalHours, nunca ContentDuration
        assertThat(jdbc.queryForObject("select count(*) from learning_activity where source = 'PLURALSIGHT' and not is_completed and progress_percent between 0.01 and 99.99", Long.class)).isEqualTo(13L);
        // 0.205552 -> 20.56 (parcial, não concluído); 1 -> 100 concluído com LastViewDate como data de conclusão
        Map<String, Object> partial = jdbc.queryForMap("select progress_percent p, is_completed c, estimated_hours e, observed_hours h from learning_activity where raw_record->>'CompletionPercentage' = '0.205552'");
        assertThat((BigDecimal) partial.get("p")).isEqualByComparingTo("20.56");
        assertThat(partial).containsEntry("c", false);
        assertThat((BigDecimal) partial.get("e")).isEqualByComparingTo("3.80227783");
        assertThat((BigDecimal) partial.get("h")).isEqualByComparingTo("0.04222222");
        Map<String, Object> done = jdbc.queryForMap("select progress_percent p, completed_at::date::text d, activity_date::text a from learning_activity where source='PLURALSIGHT' and is_completed limit 1");
        assertThat((BigDecimal) done.get("p")).isEqualByComparingTo("100");
        assertThat(done.get("d")).isEqualTo(done.get("a"));
    }

    @Test
    void pluralsightValoresForaDaEscalaSaoRejeitadosComDiagnosticoSemInventarConclusao() throws Exception {
        String h = "AccountName,TeamName,FirstName,LastName,Email,Note,StartDate,ContentType,ContentId,ContentName,ContentDuration,LastViewDate,Year,Month,TotalHours,CompletionPercentage,Subjects,UserType,RoleType\n";
        String csv = h
                + "K,T,A,B," + EMPLOYEE + ",,2026-06-01,Video,c1,Curso,1,2026-10-01,2026,10,0.5,1.5,,Licensed,Learner\n"
                + "K,T,A,B," + EMPLOYEE + ",,2026-06-01,Video,c2,Curso,1,2026-10-01,2026,10,0.5,-0.1,,Licensed,Learner\n"
                + "K,T,A,B," + EMPLOYEE + ",,2026-06-01,Video,c3,Curso,1,2026-10-01,2026,10,,abc,,Licensed,Learner\n"
                + "K,T,A,B," + EMPLOYEE + ",,2026-06-01,Video,c4,Curso,1,2026-10-01,2026,10,0.5,0.5,,Licensed,Learner\n";
        mvc.perform(upload("pluralsight", PLURALSIGHT_NAME, text(csv), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.diagnosticsByCode.PROGRESS_OUT_OF_RANGE").value(2))
                .andExpect(jsonPath("$.diagnosticsByCode.INVALID_VALUE").value(1));
        var rows = jdbc.queryForList("select progress_percent p, is_completed c, observed_hours h, period_label l from learning_activity where source='PLURALSIGHT' order by source_row");
        assertThat(rows).hasSize(4);   // as linhas ficam; só o valor é rejeitado
        assertThat(rows.get(0)).containsEntry("p", null).containsEntry("c", false);
        assertThat(rows.get(1)).containsEntry("p", null);
        assertThat(rows.get(2)).containsEntry("p", null).containsEntry("h", null);   // horas em falta = NULL
        assertThat((BigDecimal) rows.get(3).get("p")).isEqualByComparingTo("50");     // raw 0.5 = 50%, NÃO concluído
        assertThat(rows.get(3)).containsEntry("c", false).containsEntry("l", "2026-10");
    }

    // ---------- identidade, re-resolução e diagnósticos ----------

    @Test
    void identidadeSoPorEmail_naoPorNome_eAmbiguoNaoSeAdivinha() throws Exception {
        jdbc.update("update employee set client_email = ? where primary_email = ?", MANAGER, EMPLOYEE);   // MANAGER passa a identificar 2 pessoas
        String h = "Name,Email,Unique User ID,Content Name,Content Type,Content ID,Hours Viewed (LinkedIn Learning and Organization Content Only),Percent Completed,Started (PST/PDT),Last Viewed During Time Range (PST/PDT),Completed At (PST/PDT)\n";
        String csv = h
                + "Adriana Esteves,nao.existe@example.invalid,U1,X,Course,774893,,50%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\n"   // nome igual ao de um colaborador, email desconhecido
                + "Adriana Ramos," + MANAGER + ",U2,X,Course,774893,,50%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\n"               // email ambíguo
                + "Sem email,,U3,X,Course,774893,,50%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\n";
        mvc.perform(upload("linkedin", LINKEDIN_NAME, text(csv), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.unresolved").value(2)).andExpect(jsonPath("$.ambiguous").value(1));
        assertThat(jdbc.queryForObject("select count(*) from learning_activity where source = 'LINKEDIN' and employee_id is not null", Long.class)).isZero();
        assertThat(jdbc.queryForList("select identity_status::text from learning_activity where source = 'LINKEDIN' order by source_row", String.class))
                .containsExactly("UNRESOLVED", "AMBIGUOUS", "UNRESOLVED");
    }

    @Test
    void reimportarReResolveLinhasQueEntretantoPassaramAIdentificarSe() throws Exception {
        String h = "Name,Email,Unique User ID,Content Name,Content Type,Content ID,Hours Viewed (LinkedIn Learning and Organization Content Only),Percent Completed,Started (PST/PDT),Last Viewed During Time Range (PST/PDT),Completed At (PST/PDT)\n";
        String csv = h + "Novo,novo.colaborador@example.invalid,U1,X,Course,774893,,50%,\"10/2/26, 9:00 AM\",\"10/3/26, 10:00 AM\",\n";
        mvc.perform(upload("linkedin", LINKEDIN_NAME, text(csv), TRAINING_FINANCE, "TRAINING")).andExpect(jsonPath("$.unresolved").value(1));
        assertThat(jdbc.queryForObject("select count(*) from import_diagnostic where code = 'UNRESOLVED_IDENTITY' and not resolved", Long.class)).isOne();

        jdbc.update("""
                insert into employee (primary_email, full_name, employee_type, email_klx) values
                ('novo.colaborador@example.invalid', 'Novo Colaborador', 'INTERNAL', 'novo.colaborador@example.invalid')""");
        mvc.perform(upload("linkedin", LINKEDIN_NAME, text(csv), TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.inserted").value(0)).andExpect(jsonPath("$.reResolved").value(1));

        assertThat(jdbc.queryForObject("select identity_status::text from learning_activity where source = 'LINKEDIN'", String.class)).isEqualTo("RESOLVED");
        assertThat(jdbc.queryForObject("select employee_id is not null from learning_activity where source = 'LINKEDIN'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select resolved from import_diagnostic where code = 'UNRESOLVED_IDENTITY'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from learning_activity where source = 'LINKEDIN'", Long.class)).isOne();   // sem duplicar
    }

    @Test
    void diagnosticosListamAsLinhasRejeitadasComFicheiroELinha() throws Exception {
        mvc.perform(upload("ifcam", IFCAM_NAME, resource("ifcam.csv"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk());
        mvc.perform(get("/api/imports/diagnostics?code=UNRESOLVED_IDENTITY&size=100", TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(33))
                .andExpect(jsonPath("$.items[0].fileName").value(IFCAM_NAME))
                .andExpect(jsonPath("$.items[0].sourceRow").isNumber())
                .andExpect(jsonPath("$.items[0].rawRecord['Email address']").isNotEmpty())
                .andExpect(jsonPath("$.items[0].resolved").value(false));
        mvc.perform(get("/api/imports", TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].fileKind").value("IFCAM"))
                .andExpect(jsonPath("$.items[0].diagnosticsByCode.UNRESOLVED_IDENTITY").value(33));
        // a auditoria regista a importação com o lote
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'IMPORT_COMPLETED' and import_batch_id is not null", Long.class)).isOne();
    }

    // ---------- validação e permissões ----------

    @Test
    void ficheiroDeOutroFornecedorOuVazioERecusado() throws Exception {
        mvc.perform(upload("ifcam", LINKEDIN_NAME, resource("linkedin.csv"), TRAINING_FINANCE, "TRAINING"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IMPORT_BAD_FORMAT"));
        mvc.perform(upload("linkedin", "x.csv", text("Name,Email\n"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isBadRequest());
        mvc.perform(upload("ifcam", "x.csv", new byte[0], TRAINING_FINANCE, "TRAINING")).andExpect(status().isBadRequest());
        mvc.perform(upload("coursera", "x.csv", text("a\n"), TRAINING_FINANCE, "TRAINING")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from import_batch where file_kind in ('IFCAM','LINKEDIN')", Long.class)).isZero();   // nada fica gravado
    }

    @Test
    void soATrainingImporta() throws Exception {
        for (String[] s : new String[][] {{EMPLOYEE, "EMPLOYEE"}, {MANAGER, "MANAGER"}, {TRAINING_FINANCE, "FINANCE"}}) {
            mvc.perform(upload("ifcam", IFCAM_NAME, resource("ifcam.csv"), s[0], s[1])).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/imports", EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/activity/summary", MANAGER, "MANAGER")).andExpect(status().isForbidden());
    }

    @Test
    void consultaDeAtividadeRespeitaOEscopo() throws Exception {
        importOk("ifcam", IFCAM_NAME, resource("ifcam.csv"));
        importOk("pluralsight", PLURALSIGHT_NAME, resource("pluralsight.csv"));
        mvc.perform(get("/api/activity/summary", TRAINING_FINANCE, "TRAINING")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.source=='IFCAM')].records").value(3870))
                .andExpect(jsonPath("$[?(@.source=='IFCAM')].resolved").value(3837))
                .andExpect(jsonPath("$[?(@.source=='IFCAM')].recordsMissingHours").value(1748));

        // um colaborador com atividade vê só a sua; um manager vê a dos subordinados; ninguém vê a alheia
        String who = jdbc.queryForObject("""
                select e.primary_email from learning_activity a join employee e on e.employee_id = a.employee_id
                join employee m on m.employee_id = e.manager_id where m.primary_email = ? and e.is_active_flag limit 1""", String.class, MANAGER);
        Long whoId = jdbc.queryForObject("select employee_id from employee where primary_email = ?", Long.class, who);
        mvc.perform(get("/api/activity?size=5", who, "EMPLOYEE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].employeeId").value(whoId)).andExpect(jsonPath("$.items[0].rawEmail").doesNotExist());
        mvc.perform(get("/api/activity?employeeId=" + whoId, MANAGER, "MANAGER")).andExpect(status().isOk());
        mvc.perform(get("/api/activity?employeeId=" + whoId, EMPLOYEE, "EMPLOYEE")).andExpect(status().isForbidden());
        mvc.perform(get("/api/activity?identityStatus=UNRESOLVED&size=3", TRAINING_FINANCE, "TRAINING"))
                .andExpect(jsonPath("$.items", hasSize(3))).andExpect(jsonPath("$.items[0].employeeId").doesNotExist());
        // linhas por resolver não são visíveis a quem não é Training
        mvc.perform(get("/api/activity?identityStatus=UNRESOLVED", who, "EMPLOYEE")).andExpect(jsonPath("$.items[?(@.identityStatus!='RESOLVED')]", hasSize(0)));
    }
}
