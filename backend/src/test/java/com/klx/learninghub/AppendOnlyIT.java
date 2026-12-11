package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.klx.learninghub.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * FD 2.5/2.14: auditoria, decisões de aprovação e notificações nunca são reescritas nem apagadas — garantido no banco.
 * Cada tentativa corre numa transação própria que faz rollback, por isso não suja a baseline.
 */
class AppendOnlyIT extends AbstractIntegrationTest {

    @Autowired
    PlatformTransactionManager tm;

    private void attempt(String sql) {
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> jdbc.update(sql)))
                .hasMessageContaining("append-only");
    }

    @Test
    void auditLogNaoSeAlteraNemApaga() {
        attempt("update audit_log set action = 'X'");
        attempt("delete from audit_log");
    }

    @Test
    void decisoesDeAprovacaoNaoSeAlteramNemApagam() {
        attempt("update training_approval set decision = 'REJECTED'");
        attempt("delete from training_approval");
    }

    @Test
    void notificacoesNaoSeApagamMasPodemSerMarcadasComoLidas() {
        new TransactionTemplate(tm).executeWithoutResult(status -> {
            jdbc.update("""
                    insert into notification (recipient_employee_id, recipient_role, type, message, dedup_key)
                    select employee_id, 'EMPLOYEE', 'MANDATORY_ASSIGNMENT', 'teste', 'it-append-only'
                    from employee where primary_email = ?""", EMPLOYEE);
            assertThat(jdbc.update("update notification set read_at = now() where dedup_key = 'it-append-only'")).isEqualTo(1);
            assertThatThrownBy(() -> jdbc.update("delete from notification where dedup_key = 'it-append-only'"))
                    .hasMessageContaining("append-only");
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("select count(*) from notification", Long.class)).isZero();
    }
}
