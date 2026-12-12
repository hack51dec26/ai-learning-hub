package com.klx.learninghub.training.service.compliance;

import com.klx.learninghub.activity.service.CourseActivityFacts;
import com.klx.learninghub.activity.service.CourseActivityFacts.Fact;
import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.catalog.service.CatalogService.CourseFact;
import com.klx.learninghub.catalog.service.CatalogService.PiforMapping;
import com.klx.learninghub.catalog.service.PiforRuleEngine;
import com.klx.learninghub.core.service.ConfigKey;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.ActivePopulationService.PersonFact;
import com.klx.learninghub.training.domain.Certification;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.domain.ObligationSource;
import com.klx.learninghub.training.domain.TrainingAssignment;
import com.klx.learninghub.training.domain.ValidationState;
import com.klx.learninghub.training.repository.CertificationRepository;
import com.klx.learninghub.training.repository.TrainingAssignmentRepository;
import com.klx.learninghub.training.service.compliance.ComplianceModel.EmployeeResult;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Evaluation;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.training.service.compliance.ComplianceRules.Params;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Motor de conformidade (AT04). Gera as obrigações de cada pessoa ativa na data de referência a partir de três fontes e aplica
 * as regras puras de {@link ComplianceRules}:
 * <ul>
 *   <li><b>PIFOR:</b> categoria + BU primária + HR Role → códigos → curso pelo mapeamento. Prazo = menor "End of registration"
 *       IFCAM das inscrições da pessoa nesse curso; senão (internalização, ou entrada) + dias iniciais. Só com BU primária.</li>
 *   <li><b>Atribuições obrigatórias</b> já feitas até à data. Recomendações e voluntárias nunca criam obrigação.</li>
 *   <li><b>Certificações</b> validadas até à data e relevantes para o cargo; uma renovação validada substitui a anterior
 *       (a pendente ou rejeitada deixa a anterior em vigor, mesmo expirada).</li>
 * </ul>
 * Obrigações repetidas para a mesma pessoa e curso fundem-se (menor prazo). Tudo é calculado na leitura: nunca fica desatualizado.
 */
@Service
@RequiredArgsConstructor
public class ComplianceEngine {

    private final ConfigService config;
    private final ActivePopulationService population;
    private final PiforRuleEngine pifor;
    private final CatalogService catalog;
    private final CourseActivityFacts activity;
    private final TrainingAssignmentRepository assignments;
    private final CertificationRepository certifications;

    @Transactional(readOnly = true)
    public Params params() {
        return new Params(config.referenceDate(), config.getInt(ConfigKey.WARNING_WINDOW_SHORT_DAYS),
                config.getInt(ConfigKey.WARNING_WINDOW_LONG_DAYS), config.getInt(ConfigKey.SHORT_COURSE_MAX_HOURS),
                config.getInt(ConfigKey.CERTIFICATION_WARNING_DAYS), config.getBool(ConfigKey.AT_RISK_COUNTS_AS_COMPLIANT));
    }

    @Transactional(readOnly = true)
    public Evaluation evaluate() {
        return evaluate(p -> true);
    }

    @Transactional(readOnly = true)
    public Evaluation evaluate(Predicate<PersonFact> filter) {
        Params p = params();
        LocalDate ref = p.referenceDate();
        List<PersonFact> people = population.activeFacts().stream().filter(filter).toList();
        Map<String, PiforMapping> mappings = catalog.piforMappings();
        Map<String, CourseFact> courses = catalog.courseFacts();
        var evaluator = pifor.load();
        Map<CourseActivityFacts.Key, Fact> facts = activity.factsUpTo(ref);
        boolean overrideDays = config.isModified(ConfigKey.PIFOR_INITIAL_DEADLINE_DAYS);
        int configuredDays = config.getInt(ConfigKey.PIFOR_INITIAL_DEADLINE_DAYS);

        Set<Long> ids = new HashSet<>();
        people.forEach(x -> ids.add(x.employeeId()));
        Map<Long, List<TrainingAssignment>> mandatory = new HashMap<>();
        assignments.findMandatoryUpTo(ref).stream().filter(a -> ids.contains(a.getEmployeeId()))
                .forEach(a -> mandatory.computeIfAbsent(a.getEmployeeId(), k -> new ArrayList<>()).add(a));
        Map<Long, List<Certification>> certsByEmployee = new HashMap<>();
        certifications.findAll().stream().filter(c -> ids.contains(c.getEmployeeId()))
                .forEach(c -> certsByEmployee.computeIfAbsent(c.getEmployeeId(), k -> new ArrayList<>()).add(c));

        int unmapped = 0;
        List<EmployeeResult> results = new ArrayList<>();
        for (PersonFact person : people) {
            Map<String, Builder> byCourse = new LinkedHashMap<>();
            boolean buSupported = person.businessUnit() != null;
            if (buSupported) {
                var applicable = evaluator.evaluate(person.internal(), person.businessUnit(), person.hrRole());
                for (String code : applicable.codes()) {
                    PiforMapping m = mappings.get(code);
                    if (m == null) {
                        unmapped++;
                        continue;
                    }
                    Fact f = facts.get(new CourseActivityFacts.Key(person.employeeId(), m.courseId()));
                    LocalDate target = f != null && f.earliestRegistrationEnd() != null ? f.earliestRegistrationEnd()
                            : initialTarget(person, overrideDays ? configuredDays : m.initialDeadlineDays());
                    byCourse.computeIfAbsent(m.courseId(), Builder::new).addPifor(code, target);
                }
            }
            for (TrainingAssignment a : mandatory.getOrDefault(person.employeeId(), List.of())) {
                byCourse.computeIfAbsent(a.getCourseId(), Builder::new).addAssignment(a.getAssignmentId(), a.getTargetDate());
            }

            List<Obligation> obligations = new ArrayList<>();
            for (Builder b : byCourse.values()) {
                Fact f = facts.get(new CourseActivityFacts.Key(person.employeeId(), b.courseId));
                CourseFact course = courses.get(b.courseId);
                LocalDate completedOn = f == null ? null : f.completedOn();
                var duration = course == null ? null : course.durationHours();
                var status = ComplianceRules.courseCompliance(completedOn, b.target, duration, p);
                var progress = f == null ? null : f.maxProgress();
                obligations.add(new Obligation(person.employeeId(), b.courseId, null, course == null ? b.courseId : course.title(),
                        b.sources(), b.piforCode, b.assignmentId, b.target, completedOn,
                        completedOn != null && b.target != null && completedOn.isAfter(b.target), progress,
                        ComplianceRules.trainingStatus(completedOn, b.target, progress, ref), status, duration,
                        b.target == null ? null : ChronoUnit.DAYS.between(ref, b.target)));
            }
            obligations.addAll(certificationObligations(person.employeeId(), certsByEmployee.getOrDefault(person.employeeId(), List.of()), p));
            obligations.sort(Comparator.comparing((Obligation o) -> o.targetDate() == null ? LocalDate.MAX : o.targetDate())
                    .thenComparing(o -> o.courseId() == null ? o.certificationId() : o.courseId()));

            var statuses = obligations.stream().map(Obligation::compliance).toList();
            results.add(new EmployeeResult(person, ComplianceRules.employeeStatus(statuses, buSupported), List.copyOf(obligations)));
        }
        return new Evaluation(p, results, unmapped);
    }

    /** Internalização, ou entrada, + dias iniciais; sem nenhuma das datas não há prazo calculável. */
    private static LocalDate initialTarget(PersonFact person, int days) {
        LocalDate base = person.internalizationDate() != null ? person.internalizationDate() : person.entryDate();
        return base == null ? null : base.plusDays(days);
    }

    /** Certificações em vigor: validadas até à data e relevantes; as já substituídas por uma renovação validada saem. */
    private List<Obligation> certificationObligations(Long employeeId, List<Certification> certs, Params p) {
        LocalDate ref = p.referenceDate();
        List<Certification> inForce = certs.stream()
                .filter(c -> c.getValidationState() == ValidationState.VALIDATED && c.isRoleRelevant()
                        && c.getValidatedAt() != null && !c.getValidatedAt().isAfter(ref))
                .toList();
        Set<String> replaced = new HashSet<>();
        inForce.forEach(c -> {
            if (c.getReplacesCertification() != null) {
                replaced.add(c.getReplacesCertification().getCertificationId());
            }
        });
        List<Obligation> out = new ArrayList<>();
        for (Certification c : inForce) {
            if (replaced.contains(c.getCertificationId())) {
                continue;
            }
            out.add(new Obligation(employeeId, null, c.getCertificationId(), c.getName(), List.of(ObligationSource.CERTIFICATION), null, null,
                    c.getExpirationDate(), null, false, null, null, ComplianceRules.certificationCompliance(c.getExpirationDate(), p), null,
                    c.getExpirationDate() == null ? null : ChronoUnit.DAYS.between(ref, c.getExpirationDate())));
        }
        return out;
    }

    /** Acumula as fontes de uma obrigação de formação e fica com o menor prazo. */
    private static final class Builder {
        final String courseId;
        LocalDate target;
        String piforCode;
        String assignmentId;
        final TreeSet<ObligationSource> sources = new TreeSet<>();

        Builder(String courseId) {
            this.courseId = courseId;
        }

        void addPifor(String code, LocalDate t) {
            sources.add(ObligationSource.PIFOR);
            if (piforCode == null || code.compareTo(piforCode) < 0) {
                piforCode = code;
            }
            earliest(t);
        }

        void addAssignment(String id, LocalDate t) {
            sources.add(ObligationSource.ASSIGNMENT);
            if (assignmentId == null || id.compareTo(assignmentId) < 0) {
                assignmentId = id;
            }
            earliest(t);
        }

        private void earliest(LocalDate t) {
            if (t != null && (target == null || t.isBefore(target))) {
                target = t;
            }
        }

        List<ObligationSource> sources() {
            return List.copyOf(sources);
        }
    }
}
