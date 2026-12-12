package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;

import com.klx.learninghub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

/** A baseline carregada pelo Flyway tem de bater com o pacote de dados do hackathon. */
class BaselineIT extends AbstractIntegrationTest {

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    @Test
    void todasAsMigracoesAplicadasSemFalhas() {
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where not success", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success", Long.class)).isEqualTo(19L);
    }

    @Test
    void contagensDaCargaInicial() {
        assertThat(count("employee")).isEqualTo(2360);
        assertThat(count("course")).isEqualTo(385);
        assertThat(count("training_assignment")).isEqualTo(300);
        assertThat(count("training_request")).isEqualTo(100);
        assertThat(count("training_approval")).isEqualTo(160);
        assertThat(count("certification")).isEqualTo(60);
        assertThat(count("ifcam_directory_previous")).isEqualTo(1155);
        assertThat(count("app_config")).isEqualTo(16);
    }

    @Test
    void cargaInicialNaoGeraNotificacoesRetroativas() {
        assertThat(count("notification")).isZero();
        assertThat(count("training_obligation")).isZero();
    }

    @Test
    void hierarquiaDemo() {
        Long reports = jdbc.queryForObject("""
                select count(*) from employee e join employee m on m.employee_id = e.manager_id
                where m.primary_email = ?""", Long.class, MANAGER);
        assertThat(reports).isEqualTo(78);
    }
}
