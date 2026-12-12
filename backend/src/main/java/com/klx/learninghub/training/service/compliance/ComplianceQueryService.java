package com.klx.learninghub.training.service.compliance;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.ConfigKey;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.service.compliance.ComplianceModel.EmployeeResult;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Evaluation;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.training.service.compliance.ComplianceReports.CourseRate;
import com.klx.learninghub.training.service.compliance.ComplianceReports.Rates;
import com.klx.learninghub.training.service.compliance.ComplianceReports.Ratio;
import com.klx.learninghub.training.service.compliance.ComplianceReports.StatusCounts;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import com.klx.learninghub.training.service.compliance.ComplianceRules.TrainingStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Leituras de conformidade com controlo de escopo no servidor: TRAINING vê a organização, MANAGER só os subordinados diretos, cada um vê-se a si. */
@Service
@RequiredArgsConstructor
public class ComplianceQueryService {

    /** Taxa pronta a apresentar: percentagem com as casas decimais configuradas, ou o texto configurado para N/A. */
    public record RateView(long numerator, long denominator, Double percent, String display) {
    }

    public record RatesView(RateView obligation, RateView training, RateView employee) {
    }

    public record Summary(LocalDate referenceDate, int activePeople, StatusCounts employees, RatesView rates, Map<String, RatesView> byBusinessUnit) {
    }

    public record TeamView(LocalDate referenceDate, int directReports, StatusCounts employees, RatesView rates, long upcomingDeadlines, List<EmployeeLine> atRisk) {
    }

    public record CourseLine(String courseId, String title, RateView rate, long overdue, long atRisk) {
    }

    public record EmployeeLine(Long employeeId, String fullName, String email, String businessUnit, boolean internal, EmployeeStatus status,
                               int obligations, long compliant, long atRisk, long nonCompliant, LocalDate nextDeadline) {
    }

    public record EmployeeDetail(Long employeeId, String fullName, String email, String businessUnit, boolean internal, boolean activeOnReferenceDate,
                                 EmployeeStatus status, String eligibility, LocalDate referenceDate, List<Obligation> obligations) {
    }

    public record Page<T>(List<T> items, int page, int size, long totalElements) {
    }

    private final ComplianceEngine engine;
    private final ConfigService config;
    private final HierarchyService hierarchy;
    private final EmployeeAccess access;

    // ---- visões agregadas ----

    @Transactional(readOnly = true)
    public Summary company(String businessUnit, Boolean internal) {
        return scoped(p -> (businessUnit == null || businessUnit.equalsIgnoreCase(p.businessUnit() == null ? "Unknown" : p.businessUnit()))
                && (internal == null || internal == p.internal()));
    }

    /** Mesmo cálculo para qualquer subconjunto da população ativa (painéis e KPIs reutilizam-no: um só motor). */
    @Transactional(readOnly = true)
    public Summary scoped(java.util.function.Predicate<com.klx.learninghub.people.service.ActivePopulationService.PersonFact> filter) {
        Evaluation ev = engine.evaluate(filter);
        Map<String, RatesView> byBu = new LinkedHashMap<>();
        ComplianceReports.byBusinessUnit(ev.employees(), ev.params()).forEach((bu, r) -> byBu.put(bu, view(r)));
        return new Summary(ev.referenceDate(), ev.employees().size(), ComplianceReports.counts(ev.employees()), view(ComplianceReports.rates(ev.employees(), ev.params())), byBu);
    }

    @Transactional(readOnly = true)
    public List<CourseLine> trainings(int limit) {
        Evaluation ev = engine.evaluate();
        return ComplianceReports.byCourse(ev.employees(), ev.params()).stream().limit(Math.max(1, limit)).map(this::line).toList();
    }

    @Transactional(readOnly = true)
    public TeamView team(Session manager) {
        Set<Long> reports = hierarchy.directReportIds(manager.employeeId());
        Evaluation ev = engine.evaluate(p -> reports.contains(p.employeeId()));
        long upcoming = ev.employees().stream().flatMap(e -> e.obligations().stream())
                .filter(o -> o.compliance() == ComplianceStatus.AT_RISK).count();
        List<EmployeeLine> risk = ev.employees().stream().filter(e -> e.status() == EmployeeStatus.AT_RISK || e.status() == EmployeeStatus.NON_COMPLIANT)
                .map(e -> line(e, ev.referenceDate())).sorted(Comparator.comparing((EmployeeLine l) -> l.status()).reversed().thenComparing(EmployeeLine::fullName)).limit(20).toList();
        return new TeamView(ev.referenceDate(), reports.size(), ComplianceReports.counts(ev.employees()), view(ComplianceReports.rates(ev.employees(), ev.params())), upcoming, risk);
    }

    // ---- prazos da equipa ----

    public record DeadlineLine(Long employeeId, String fullName, String courseId, String certificationId, String title, LocalDate targetDate,
                               Long daysToTarget, ComplianceStatus compliance) {
    }

    public record TeamPerson(Long employeeId, String fullName, String businessUnit, EmployeeStatus status,
                             long mandatoryTrainings, long completedTrainings, long overdue, long atRisk, LocalDate nextDeadline) {
    }

    public record TeamDeadlines(LocalDate referenceDate, int windowDays, List<DeadlineLine> overdue, List<DeadlineLine> upcoming,
                               List<TeamPerson> people) {
    }

    /** Obrigações em atraso e a vencer nos próximos {@code windowDays} dias dos subordinados diretos (sem os já concluídos). */
    @Transactional(readOnly = true)
    public TeamDeadlines teamDeadlines(Session manager, int windowDays) {
        Set<Long> reports = hierarchy.directReportIds(manager.employeeId());
        Evaluation ev = engine.evaluate(p -> reports.contains(p.employeeId()));
        LocalDate ref = ev.referenceDate();
        List<DeadlineLine> overdue = new java.util.ArrayList<>();
        List<DeadlineLine> upcoming = new java.util.ArrayList<>();
        for (EmployeeResult e : ev.employees()) {
            for (Obligation o : e.obligations()) {
                if (o.targetDate() == null || (!o.isCertification() && o.trainingStatus() == TrainingStatus.COMPLETED)) {
                    continue;
                }
                DeadlineLine d = new DeadlineLine(e.person().employeeId(), e.person().fullName(), o.courseId(), o.certificationId(), o.title(),
                        o.targetDate(), o.daysToTarget(), o.compliance());
                if (o.compliance() == ComplianceStatus.NON_COMPLIANT) {
                    overdue.add(d);
                } else if (!o.targetDate().isBefore(ref) && !o.targetDate().isAfter(ref.plusDays(Math.max(windowDays, 0)))) {
                    upcoming.add(d);
                }
            }
        }
        Comparator<DeadlineLine> byDate = Comparator.comparing(DeadlineLine::targetDate).thenComparing(DeadlineLine::fullName);
        overdue.sort(byDate);
        upcoming.sort(byDate);
        var people = ev.employees().stream().map(e -> {
            var person = line(e, ref);
            var trainings = e.obligations().stream().filter(o -> !o.isCertification()).toList();
            long completed = trainings.stream().filter(o -> o.trainingStatus() == TrainingStatus.COMPLETED).count();
            return new TeamPerson(person.employeeId(), person.fullName(), person.businessUnit(), person.status(),
                    trainings.size(), completed, person.nonCompliant(), person.atRisk(), person.nextDeadline());
        }).toList();
        return new TeamDeadlines(ref, Math.max(windowDays, 0), overdue, upcoming, people);
    }

    /** Estados por pessoa de um escopo, sem paginar (exportações e rastreio de KPI). */
    @Transactional(readOnly = true)
    public List<EmployeeLine> lines(Session s, EmployeeStatus status, String businessUnit, Boolean internal) {
        return employees(s, status, businessUnit, internal, 0, Integer.MAX_VALUE / 2, true).items();
    }

    // ---- listas e detalhe ----

    @Transactional(readOnly = true)
    public Page<EmployeeLine> employees(Session s, EmployeeStatus status, String businessUnit, Boolean internal, int page, int size) {
        return employees(s, status, businessUnit, internal, page, size, false);
    }

    private Page<EmployeeLine> employees(Session s, EmployeeStatus status, String businessUnit, Boolean internal, int page, int size, boolean ownAllowed) {
        Set<Long> scope = switch (s.role()) {
            case TRAINING -> null;
            case MANAGER -> hierarchy.directReportIds(s.employeeId());
            default -> {
                if (!ownAllowed || s.role() == com.klx.learninghub.shared.domain.AppRole.FINANCE) {
                    throw new ApiException.Forbidden("The role " + s.role() + " cannot list employee compliance.");
                }
                yield Set.of(s.employeeId());
            }
        };
        Evaluation ev = engine.evaluate(p -> scope == null || scope.contains(p.employeeId()));
        List<EmployeeLine> all = ev.employees().stream()
                .filter(e -> status == null || e.status() == status)
                .filter(e -> businessUnit == null || e.businessUnitOrUnknown().equalsIgnoreCase(businessUnit))
                .filter(e -> internal == null || e.person().internal() == internal)
                .map(e -> line(e, ev.referenceDate()))
                .sorted(Comparator.comparing(EmployeeLine::status).reversed().thenComparing(EmployeeLine::fullName).thenComparing(EmployeeLine::employeeId))
                .toList();
        int sz = ownAllowed ? Integer.MAX_VALUE / 2 : Math.min(Math.max(size, 1), 200);
        int from = ownAllowed ? 0 : Math.min(Math.max(page, 0) * sz, all.size());
        return new Page<>(all.subList(from, (int) Math.min((long) from + sz, all.size())), Math.max(page, 0), sz, all.size());
    }

    @Transactional(readOnly = true)
    public EmployeeDetail employee(Session s, Long employeeId) {
        access.requireView(s, employeeId);
        return detail(employeeId);
    }

    /**
     * Detalhe de uma pessoa dentro de um conjunto de ids que o CHAMADOR já determinou como visível (usado pelo assistente, cujo escopo pode ser mais
     * largo ou mais estreito do que {@code EmployeeAccess}). Fora do conjunto é sempre 403: o conjunto é a única autorização.
     */
    @Transactional(readOnly = true)
    public EmployeeDetail employeeIn(Set<Long> allowed, Long employeeId) {
        if (employeeId == null || allowed == null || !allowed.contains(employeeId)) {
            throw new ApiException.Forbidden("Sem acesso a este colaborador.");
        }
        return detail(employeeId);
    }

    /** Estados por pessoa de um conjunto de ids já autorizado pelo chamador (ver {@link #employeeIn}). */
    @Transactional(readOnly = true)
    public List<EmployeeLine> linesIn(Set<Long> allowed) {
        Evaluation ev = engine.evaluate(p -> allowed.contains(p.employeeId()));
        return ev.employees().stream().map(e -> line(e, ev.referenceDate()))
                .sorted(Comparator.comparing(EmployeeLine::status).reversed().thenComparing(EmployeeLine::fullName).thenComparing(EmployeeLine::employeeId)).toList();
    }

    private EmployeeDetail detail(Long employeeId) {
        Evaluation ev = engine.evaluate(p -> p.employeeId().equals(employeeId));
        if (ev.employees().isEmpty()) {
            // Fora da população ativa na data de referência: sem obrigações nem estado (nunca presumido conforme).
            return new EmployeeDetail(employeeId, null, null, null, false, false, EmployeeStatus.NOT_APPLICABLE,
                    "The employee is inactive on the reference date.", ev.referenceDate(), List.of());
        }
        EmployeeResult e = ev.employees().get(0);
        String eligibility = e.person().businessUnit() == null
                ? "The primary business unit is missing, so PIFOR eligibility cannot be established."
                : "Eligible (primary business unit " + e.person().businessUnit() + ").";
        return new EmployeeDetail(employeeId, e.person().fullName(), e.person().email(), e.person().businessUnit(), e.person().internal(), true,
                e.status(), eligibility, ev.referenceDate(), e.obligations());
    }

    // ---- apresentação ----

    private EmployeeLine line(EmployeeResult e, LocalDate ref) {
        long ok = e.obligations().stream().filter(o -> o.compliance() == ComplianceStatus.COMPLIANT).count();
        long risk = e.obligations().stream().filter(o -> o.compliance() == ComplianceStatus.AT_RISK).count();
        long bad = e.obligations().stream().filter(o -> o.compliance() == ComplianceStatus.NON_COMPLIANT).count();
        LocalDate next = e.obligations().stream().filter(o -> o.isCertification() || o.trainingStatus() != TrainingStatus.COMPLETED)
                .map(Obligation::targetDate).filter(d -> d != null && !d.isBefore(ref)).min(LocalDate::compareTo).orElse(null);
        return new EmployeeLine(e.person().employeeId(), e.person().fullName(), e.person().email(), e.person().businessUnit(), e.person().internal(),
                e.status(), e.obligations().size(), ok, risk, bad, next);
    }

    private CourseLine line(CourseRate c) {
        return new CourseLine(c.courseId(), c.title(), view(c.rate()), c.overdue(), c.atRisk());
    }

    private RatesView view(Rates r) {
        return new RatesView(view(r.obligation()), view(r.training()), view(r.employee()));
    }

    /** Casas decimais e texto de N/A vêm dos parâmetros (AT05). */
    private RateView view(Ratio r) {
        int decimals = config.getInt(ConfigKey.RATE_DECIMALS);
        Double pct = r.percent() == null ? null : BigDecimal.valueOf(r.percent()).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
        String display = pct == null ? config.getString(ConfigKey.ZERO_DENOMINATOR_DISPLAY)
                : BigDecimal.valueOf(pct).setScale(decimals, RoundingMode.HALF_UP).toPlainString() + "%";
        return new RateView(r.numerator(), r.denominator(), pct, display);
    }
}
