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
        Evaluation ev = engine.evaluate(p -> (businessUnit == null || businessUnit.equalsIgnoreCase(p.businessUnit() == null ? "Unknown" : p.businessUnit()))
                && (internal == null || internal == p.internal()));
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

    // ---- listas e detalhe ----

    @Transactional(readOnly = true)
    public Page<EmployeeLine> employees(Session s, EmployeeStatus status, String businessUnit, Boolean internal, int page, int size) {
        Set<Long> scope = switch (s.role()) {
            case TRAINING -> null;
            case MANAGER -> hierarchy.directReportIds(s.employeeId());
            default -> throw new ApiException.Forbidden("O role " + s.role() + " não lista conformidade de pessoas.");
        };
        Evaluation ev = engine.evaluate(p -> scope == null || scope.contains(p.employeeId()));
        List<EmployeeLine> all = ev.employees().stream()
                .filter(e -> status == null || e.status() == status)
                .filter(e -> businessUnit == null || e.businessUnitOrUnknown().equalsIgnoreCase(businessUnit))
                .filter(e -> internal == null || e.person().internal() == internal)
                .map(e -> line(e, ev.referenceDate()))
                .sorted(Comparator.comparing(EmployeeLine::status).reversed().thenComparing(EmployeeLine::fullName).thenComparing(EmployeeLine::employeeId))
                .toList();
        int sz = Math.min(Math.max(size, 1), 200);
        int from = Math.min(Math.max(page, 0) * sz, all.size());
        return new Page<>(all.subList(from, Math.min(from + sz, all.size())), Math.max(page, 0), sz, all.size());
    }

    @Transactional(readOnly = true)
    public EmployeeDetail employee(Session s, Long employeeId) {
        access.requireView(s, employeeId);
        Evaluation ev = engine.evaluate(p -> p.employeeId().equals(employeeId));
        if (ev.employees().isEmpty()) {
            // Fora da população ativa na data de referência: sem obrigações nem estado (nunca presumido conforme).
            return new EmployeeDetail(employeeId, null, null, null, false, false, EmployeeStatus.NOT_APPLICABLE,
                    "Pessoa inativa na data de referência.", ev.referenceDate(), List.of());
        }
        EmployeeResult e = ev.employees().get(0);
        String eligibility = e.person().businessUnit() == null
                ? "BU primária em falta: a elegibilidade PIFOR não pode ser estabelecida (Unresolved, nunca uma isenção)."
                : "Elegível (BU primária " + e.person().businessUnit() + ").";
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
