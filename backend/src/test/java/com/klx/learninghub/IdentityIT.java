package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;

import com.klx.learninghub.people.service.IdentityResolver;
import com.klx.learninghub.people.service.IdentityResolver.Status;
import com.klx.learninghub.support.AbstractIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** FD 3.3: identidade só por email; ambíguo ou ausente nunca é adivinhado. */
@Transactional
class IdentityIT extends AbstractIntegrationTest {

    @Autowired
    IdentityResolver resolver;

    private Long id(String email) {
        return jdbc.queryForObject("select employee_id from employee where primary_email = ?", Long.class, email);
    }

    @Test
    void encontraAparandoEIgnorandoMaiusculas() {
        var r = resolver.resolve("  ADRIANA.Esteves.00279@Example.Invalid ");
        assertThat(r.status()).isEqualTo(Status.FOUND);
        assertThat(r.employeeId()).isEqualTo(id(EMPLOYEE));
    }

    @Test
    void ausenteEmBrancoENuloNaoResolvem() {
        assertThat(resolver.resolve("ninguem@example.invalid").status()).isEqualTo(Status.NOT_FOUND);
        assertThat(resolver.resolve("   ").status()).isEqualTo(Status.NOT_FOUND);
        assertThat(resolver.resolve(null).status()).isEqualTo(Status.NOT_FOUND);
    }

    @Test
    void nomeNuncaIdentificaNinguem() {
        assertThat(resolver.resolve("Adriana Esteves").status()).isEqualTo(Status.NOT_FOUND);
    }

    @Test
    void emailPartilhadoPorDuasPessoasEAmbiguoENaoEscolheUma() {
        Long a = id(EMPLOYEE);
        Long b = id(MANAGER);
        jdbc.update("update employee set client_email = ? where employee_id = ?", MANAGER, a);   // conflito de evidência
        var r = resolver.resolve(MANAGER);
        assertThat(r.status()).isEqualTo(Status.AMBIGUOUS);
        assertThat(r.employeeId()).isNull();
        assertThat(r.candidates()).containsExactlyInAnyOrder(a, b);
    }

    @Test
    void aliasDeMovimentoAplicadoResolveParaAMesmaPessoa() {
        Long a = id(EMPLOYEE);
        jdbc.update("insert into employee_email_alias (email, employee_id, origin) values (?, ?, 'test')", "antigo@example.invalid", a);
        var r = resolver.resolve("ANTIGO@example.invalid");
        assertThat(r.status()).isEqualTo(Status.FOUND);
        assertThat(r.employeeId()).isEqualTo(a);
    }

    @Test
    void aliasHistoricoViaPersonReferenceDoHistoricoContratual() {
        // Pessoa com histórico contratual cuja PersonReference já não é o seu email atual.
        Long id = jdbc.queryForObject("select employee_id from employee_contract_history limit 1", Long.class);
        jdbc.update("update employee_contract_history set person_reference = 'ref.antiga@example.invalid' where contract_history_id = "
                + "(select min(contract_history_id) from employee_contract_history where employee_id = ?)", id);
        var r = resolver.resolve("ref.antiga@example.invalid");
        assertThat(r.status()).isEqualTo(Status.FOUND);
        assertThat(r.employeeId()).isEqualTo(id);
    }

    @Test
    void varioEmailsDaMesmaPessoaConcordam_deDiferentesPessoasConflituam() {
        assertThat(resolver.resolveAll(List.of(EMPLOYEE, EMPLOYEE.toUpperCase())).status()).isEqualTo(Status.FOUND);
        assertThat(resolver.resolveAll(List.of(EMPLOYEE, MANAGER)).status()).isEqualTo(Status.AMBIGUOUS);
        // um email desconhecido não invalida o outro
        assertThat(resolver.resolveAll(List.of("x@example.invalid", EMPLOYEE)).status()).isEqualTo(Status.FOUND);
    }
}
