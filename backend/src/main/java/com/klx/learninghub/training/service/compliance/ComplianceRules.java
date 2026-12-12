package com.klx.learninghub.training.service.compliance;

import com.klx.learninghub.training.domain.ComplianceStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;

/**
 * Regras de estado e conformidade do FD (3.4 e 3.6), como funções PURAS: sem banco, sem relógio, sem estado.
 * A mesma entrada com a mesma data de referência dá sempre o mesmo resultado (AT04).
 */
public final class ComplianceRules {

    /** Estado de formação, por ordem de prioridade: COMPLETED > NOT_COMPLETED > IN_PROGRESS > NOT_STARTED. */
    public enum TrainingStatus { COMPLETED, NOT_COMPLETED, IN_PROGRESS, NOT_STARTED }

    /** Estado da pessoa: os três da obrigação, mais UNRESOLVED (elegibilidade não estabelecida) e NOT_APPLICABLE. */
    public enum EmployeeStatus { COMPLIANT, AT_RISK, NON_COMPLIANT, UNRESOLVED, NOT_APPLICABLE }

    /**
     * Parâmetros de cálculo (editáveis por Training, AT05).
     * @param shortCourseMaxHours acima disto (estritamente) usa a janela longa
     */
    public record Params(LocalDate referenceDate, int shortWindowDays, int longWindowDays, int shortCourseMaxHours,
                         int certificationWindowDays, boolean atRiskCountsAsCompliant) {
    }

    private ComplianceRules() {
    }

    /**
     * Estado da formação. {@code completedOn} é a evidência de conclusão já limitada à data de referência (nula se não há);
     * a conclusão prevalece sobre o atraso. Sem conclusão: prazo estritamente anterior à data → NOT_COMPLETED;
     * senão progresso positivo → IN_PROGRESS; senão NOT_STARTED. "Vence hoje" NÃO está em atraso.
     */
    public static TrainingStatus trainingStatus(LocalDate completedOn, LocalDate targetDate, BigDecimal maxProgress, LocalDate ref) {
        if (completedOn != null && !completedOn.isAfter(ref)) {
            return TrainingStatus.COMPLETED;
        }
        if (targetDate != null && targetDate.isBefore(ref)) {
            return TrainingStatus.NOT_COMPLETED;
        }
        return maxProgress != null && maxProgress.signum() > 0 ? TrainingStatus.IN_PROGRESS : TrainingStatus.NOT_STARTED;
    }

    /**
     * Conformidade de uma obrigação de formação. Concluída → COMPLIANT (mesmo depois do prazo). Incompleta: depois do prazo
     * NON_COMPLIANT; dentro da janela de aviso (limites inclusivos, vence hoje = 0 dias) AT_RISK; antes dela COMPLIANT.
     * Duração acima do limiar (estritamente) usa a janela longa; igual ou abaixo, ou em falta, a curta. Sem prazo: COMPLIANT.
     */
    public static ComplianceStatus courseCompliance(LocalDate completedOn, LocalDate targetDate, BigDecimal durationHours, Params p) {
        if (completedOn != null && !completedOn.isAfter(p.referenceDate())) {
            return ComplianceStatus.COMPLIANT;
        }
        if (targetDate == null) {
            return ComplianceStatus.COMPLIANT;
        }
        return byDistance(targetDate, windowDays(durationHours, p), p.referenceDate());
    }

    /** Certificação em vigor: COMPLIANT antes da janela, AT_RISK dentro dela (inclusive), NON_COMPLIANT depois de expirar. */
    public static ComplianceStatus certificationCompliance(LocalDate expirationDate, Params p) {
        if (expirationDate == null) {
            return ComplianceStatus.COMPLIANT;
        }
        return byDistance(expirationDate, p.certificationWindowDays(), p.referenceDate());
    }

    public static int windowDays(BigDecimal durationHours, Params p) {
        boolean longCourse = durationHours != null && durationHours.compareTo(BigDecimal.valueOf(p.shortCourseMaxHours())) > 0;
        return longCourse ? p.longWindowDays() : p.shortWindowDays();
    }

    private static ComplianceStatus byDistance(LocalDate target, int windowDays, LocalDate ref) {
        long daysLeft = ChronoUnit.DAYS.between(ref, target);
        if (daysLeft < 0) {
            return ComplianceStatus.NON_COMPLIANT;
        }
        return daysLeft <= windowDays ? ComplianceStatus.AT_RISK : ComplianceStatus.COMPLIANT;
    }

    /**
     * Estado da pessoa: NON_COMPLIANT se alguma obrigação conhecida o for; senão UNRESOLVED se a BU primária falta ou não é
     * suportada (nunca é uma isenção); senão AT_RISK se alguma o for; senão COMPLIANT se há obrigações; senão NOT_APPLICABLE.
     */
    public static EmployeeStatus employeeStatus(Collection<ComplianceStatus> obligations, boolean primaryBuSupported) {
        if (obligations.contains(ComplianceStatus.NON_COMPLIANT)) {
            return EmployeeStatus.NON_COMPLIANT;
        }
        if (!primaryBuSupported) {
            return EmployeeStatus.UNRESOLVED;
        }
        if (obligations.contains(ComplianceStatus.AT_RISK)) {
            return EmployeeStatus.AT_RISK;
        }
        return obligations.isEmpty() ? EmployeeStatus.NOT_APPLICABLE : EmployeeStatus.COMPLIANT;
    }

    /** Entra no numerador das taxas? COMPLIANT sempre; AT_RISK conforme o parâmetro (por defeito sim). */
    public static boolean countsAsCompliant(ComplianceStatus s, Params p) {
        return s == ComplianceStatus.COMPLIANT || (s == ComplianceStatus.AT_RISK && p.atRiskCountsAsCompliant());
    }
}
