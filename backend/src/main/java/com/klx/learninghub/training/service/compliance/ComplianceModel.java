package com.klx.learninghub.training.service.compliance;

import com.klx.learninghub.people.service.ActivePopulationService.PersonFact;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.domain.ObligationSource;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import com.klx.learninghub.training.service.compliance.ComplianceRules.Params;
import com.klx.learninghub.training.service.compliance.ComplianceRules.TrainingStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Resultado de uma avaliação de conformidade (tudo derivado e determinístico). */
public final class ComplianceModel {

    private ComplianceModel() {
    }

    /**
     * Uma obrigação de uma pessoa: de formação ({@code courseId}) ou de certificação ({@code certificationId}), nunca as duas.
     * {@code trainingStatus} só existe nas de formação. {@code daysToTarget} é negativo depois do prazo.
     */
    public record Obligation(Long employeeId, String courseId, String certificationId, String title, List<ObligationSource> sources,
                             String piforCode, String assignmentId, LocalDate targetDate, LocalDate completedOn, boolean late,
                             BigDecimal progressPercent, TrainingStatus trainingStatus, ComplianceStatus compliance,
                             BigDecimal durationHours, Long daysToTarget) {
        public boolean isCertification() {
            return certificationId != null;
        }
    }

    public record EmployeeResult(PersonFact person, EmployeeStatus status, List<Obligation> obligations) {
        public String businessUnitOrUnknown() {
            return person.businessUnit() == null ? "Unknown" : person.businessUnit();
        }
    }

    public record Evaluation(Params params, List<EmployeeResult> employees, int unmappedPiforCodes) {
        public LocalDate referenceDate() {
            return params.referenceDate();
        }
    }
}
