package com.klx.learninghub;

import static com.klx.learninghub.training.domain.ComplianceStatus.AT_RISK;
import static com.klx.learninghub.training.domain.ComplianceStatus.COMPLIANT;
import static com.klx.learninghub.training.domain.ComplianceStatus.NON_COMPLIANT;
import static com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import static com.klx.learninghub.training.service.compliance.ComplianceRules.TrainingStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.service.compliance.ComplianceRules;
import com.klx.learninghub.training.service.compliance.ComplianceRules.Params;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AT04: tabela de casos de limite das regras puras (sem banco, sem Spring). Janelas por defeito: 15 / 30 dias, limiar 20 h, certificações 60. */
class ComplianceRulesTest {

    private static final LocalDate REF = LocalDate.of(2026, 12, 10);
    private static final Params P = new Params(REF, 15, 30, 20, 60, true);

    private static LocalDate due(long daysFromRef) {
        return REF.plusDays(daysFromRef);
    }

    private static BigDecimal h(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private ComplianceStatus course(LocalDate completedOn, LocalDate target, String hours) {
        return ComplianceRules.courseCompliance(completedOn, target, h(hours), P);
    }

    @Test
    void cursoCurtoFronteirasDaJanelaDe15Dias() {
        assertThat(course(null, due(16), "1")).isEqualTo(COMPLIANT);     // D-16: fora da janela
        assertThat(course(null, due(15), "1")).isEqualTo(AT_RISK);       // D-15: limite inclusivo
        assertThat(course(null, due(1), "1")).isEqualTo(AT_RISK);
        assertThat(course(null, due(0), "1")).isEqualTo(AT_RISK);        // vence hoje = At Risk
        assertThat(course(null, due(-1), "1")).isEqualTo(NON_COMPLIANT); // D+1: amanhã já é Non-Compliant
    }

    @Test
    void cursoLongoUsaJanelaDe30Dias_eOLimiarDe20HorasEEstrito() {
        assertThat(course(null, due(30), "20.01")).isEqualTo(AT_RISK);     // > 20 h: janela longa
        assertThat(course(null, due(31), "20.01")).isEqualTo(COMPLIANT);
        assertThat(course(null, due(16), "20.01")).isEqualTo(AT_RISK);     // fora da curta mas dentro da longa
        assertThat(course(null, due(16), "20")).isEqualTo(COMPLIANT);      // exatamente 20 h: janela curta
        assertThat(course(null, due(15), "20")).isEqualTo(AT_RISK);
        assertThat(course(null, due(16), "20.00")).isEqualTo(COMPLIANT);
        assertThat(course(null, due(16), null)).isEqualTo(COMPLIANT);      // duração em falta: janela curta
        assertThat(course(null, due(15), null)).isEqualTo(AT_RISK);
    }

    @Test
    void conclusaoPrevaleceSobreOAtraso() {
        assertThat(course(due(-40), due(-30), "1")).isEqualTo(COMPLIANT);   // concluída (mesmo tarde) depois do prazo
        assertThat(course(due(-5), due(0), "1")).isEqualTo(COMPLIANT);      // concluída: nem At Risk
        assertThat(course(due(0), due(-1), "1")).isEqualTo(COMPLIANT);      // concluída hoje
        assertThat(course(due(1), due(-1), "1")).isEqualTo(NON_COMPLIANT);  // evidência futura (depois da data) não conta
    }

    @Test
    void semPrazoNaoPodeEstarEmAtraso() {
        assertThat(course(null, null, "1")).isEqualTo(COMPLIANT);
    }

    @Test
    void janelasEDefinicoesVemDosParametros() {
        Params wide = new Params(REF, 30, 60, 10, 60, true);
        assertThat(ComplianceRules.courseCompliance(null, due(25), h("5"), wide)).isEqualTo(AT_RISK);       // janela curta passou a 30
        assertThat(ComplianceRules.courseCompliance(null, due(45), h("10.5"), wide)).isEqualTo(AT_RISK);    // 10,5 h > 10 h: janela longa de 60
        assertThat(ComplianceRules.courseCompliance(null, due(45), h("10"), wide)).isEqualTo(COMPLIANT);    // 10 h: curta (30)
        assertThat(ComplianceRules.windowDays(h("11"), wide)).isEqualTo(60);
    }

    @Test
    void certificacoesJanelaDe60DiasInclusivaEExpiradaNaoConforme() {
        assertThat(ComplianceRules.certificationCompliance(due(61), P)).isEqualTo(COMPLIANT);
        assertThat(ComplianceRules.certificationCompliance(due(60), P)).isEqualTo(AT_RISK);
        assertThat(ComplianceRules.certificationCompliance(due(0), P)).isEqualTo(AT_RISK);       // expira hoje: ainda em vigor
        assertThat(ComplianceRules.certificationCompliance(due(-1), P)).isEqualTo(NON_COMPLIANT);
        assertThat(ComplianceRules.certificationCompliance(null, P)).isEqualTo(COMPLIANT);       // sem expiração
    }

    @Test
    void estadoDeFormacaoPorPrioridade() {
        BigDecimal half = h("50");
        assertThat(ComplianceRules.trainingStatus(due(-1), due(-30), half, REF)).isEqualTo(TrainingStatus.COMPLETED);     // concluída vence o atraso
        assertThat(ComplianceRules.trainingStatus(null, due(-1), half, REF)).isEqualTo(TrainingStatus.NOT_COMPLETED);     // atrasada vence o progresso
        assertThat(ComplianceRules.trainingStatus(null, due(0), half, REF)).isEqualTo(TrainingStatus.IN_PROGRESS);        // vence hoje: não está em atraso
        assertThat(ComplianceRules.trainingStatus(null, due(0), h("0"), REF)).isEqualTo(TrainingStatus.NOT_STARTED);
        assertThat(ComplianceRules.trainingStatus(null, due(0), null, REF)).isEqualTo(TrainingStatus.NOT_STARTED);
        assertThat(ComplianceRules.trainingStatus(null, due(10), h("0.01"), REF)).isEqualTo(TrainingStatus.IN_PROGRESS);
        assertThat(ComplianceRules.trainingStatus(null, null, null, REF)).isEqualTo(TrainingStatus.NOT_STARTED);
        assertThat(ComplianceRules.trainingStatus(due(1), due(-1), null, REF)).isEqualTo(TrainingStatus.NOT_COMPLETED);   // conclusão futura não conta
    }

    @Test
    void vencerHojeEAtRiskMasOEstadoDeFormacaoContinuaEmCursoOuPorIniciar() {
        assertThat(course(null, due(0), "1")).isEqualTo(AT_RISK);
        assertThat(ComplianceRules.trainingStatus(null, due(0), h("30"), REF)).isEqualTo(TrainingStatus.IN_PROGRESS);
        assertThat(ComplianceRules.trainingStatus(null, due(0), null, REF)).isEqualTo(TrainingStatus.NOT_STARTED);
    }

    @Test
    void estadoDaPessoaPrecedencia() {
        assertThat(ComplianceRules.employeeStatus(List.of(COMPLIANT, AT_RISK, NON_COMPLIANT), true)).isEqualTo(EmployeeStatus.NON_COMPLIANT);
        assertThat(ComplianceRules.employeeStatus(List.of(AT_RISK, COMPLIANT), true)).isEqualTo(EmployeeStatus.AT_RISK);
        assertThat(ComplianceRules.employeeStatus(List.of(COMPLIANT, COMPLIANT), true)).isEqualTo(EmployeeStatus.COMPLIANT);
        assertThat(ComplianceRules.employeeStatus(List.of(), true)).isEqualTo(EmployeeStatus.NOT_APPLICABLE);   // elegibilidade conhecida, sem obrigações
        // BU em falta: Unresolved, mas uma obrigação vencida conhecida continua a mandar
        assertThat(ComplianceRules.employeeStatus(List.of(), false)).isEqualTo(EmployeeStatus.UNRESOLVED);
        assertThat(ComplianceRules.employeeStatus(List.of(COMPLIANT), false)).isEqualTo(EmployeeStatus.UNRESOLVED);
        assertThat(ComplianceRules.employeeStatus(List.of(AT_RISK), false)).isEqualTo(EmployeeStatus.UNRESOLVED);       // Unresolved antes de At Risk
        assertThat(ComplianceRules.employeeStatus(List.of(NON_COMPLIANT), false)).isEqualTo(EmployeeStatus.NON_COMPLIANT);
    }

    @Test
    void atRiskNoNumeradorDependeDoParametro() {
        Params strict = new Params(REF, 15, 30, 20, 60, false);
        assertThat(ComplianceRules.countsAsCompliant(AT_RISK, P)).isTrue();
        assertThat(ComplianceRules.countsAsCompliant(AT_RISK, strict)).isFalse();
        assertThat(ComplianceRules.countsAsCompliant(COMPLIANT, strict)).isTrue();
        assertThat(ComplianceRules.countsAsCompliant(NON_COMPLIANT, P)).isFalse();
    }
}
