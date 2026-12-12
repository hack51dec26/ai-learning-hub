package com.klx.learninghub.analytics.service;

import com.klx.learninghub.activity.service.ActivityQueryService;
import com.klx.learninghub.activity.service.PlatformAccessService;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.training.domain.AssignmentType;
import com.klx.learninghub.training.service.AssignmentService;
import com.klx.learninghub.training.service.CertificationService;
import com.klx.learninghub.training.service.RequestService;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Painéis de pessoas (AT07). Não calculam nada de novo: compõem os serviços que já têm as regras e o controlo de acesso
 * ({@link EmployeeAccess}), por isso o painel, a API de conformidade e os KPIs mostram sempre os mesmos números.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    public record EmployeeDashboard(ComplianceQueryService.EmployeeDetail compliance, List<AssignmentService.Line> obligations,
                                    List<AssignmentService.Line> recommendations, List<AssignmentService.Line> voluntary,
                                    List<CertificationService.View> certifications, List<PlatformAccessService.ProviderView> platformAccess,
                                    List<RequestService.RequestView> requests, List<ActivityQueryService.ActivityView> history, long historyTotal, Map<String, String> courseUrls) {
    }

    public record TeamDashboard(ComplianceQueryService.TeamView team, ComplianceQueryService.TeamDeadlines deadlines, String reminderAction, List<Long> remindedEmployees) {
    }

    public record Reconciliation(String rate, long companyNumerator, long sumBuNumerator, long companyDenominator, long sumBuDenominator, boolean ok) {
    }

    public record CompanyDashboard(ComplianceQueryService.Summary company, ComplianceQueryService.Summary internal, ComplianceQueryService.Summary external,
                                   ActivePopulationService.Population population, List<Reconciliation> reconciliation, boolean reconciled) {
    }

    private final ComplianceQueryService compliance;
    private final AssignmentService assignments;
    private final CertificationService certifications;
    private final PlatformAccessService platform;
    private final RequestService requests;
    private final ActivityQueryService activity;
    private final ActivePopulationService population;
    private final EmployeeAccess access;
    private final com.klx.learninghub.catalog.service.CatalogService catalog;
    private final com.klx.learninghub.training.service.ReminderService reminders;

    /** Vista individual: a própria pessoa, o seu manager (subordinado direto) ou a Training. Fora do escopo: 403. */
    @Transactional(readOnly = true)
    public EmployeeDashboard employee(Session s, Long employeeId) {
        access.requireView(s, employeeId);
        List<AssignmentService.Line> all = assignments.forEmployee(s, employeeId, null);
        var page = activity.list(employeeId, null, null, false, 0, 50);
        var detail = compliance.employee(s, employeeId);
        var links = catalog.externalLinks(detail.obligations().stream().map(o -> o.courseId()).filter(java.util.Objects::nonNull).distinct().toList());
        return new EmployeeDashboard(detail,
                of(all, AssignmentType.MANDATORY), of(all, AssignmentType.RECOMMENDATION), of(all, AssignmentType.VOLUNTARY),
                certifications.forEmployee(s, employeeId), platform.forEmployee(employeeId), requestsOf(s, employeeId), page.items(), page.totalElements(), links);
    }

    @Transactional(readOnly = true)
    public TeamDashboard team(Session manager, int windowDays) {
        var deadlines = compliance.teamDeadlines(manager, windowDays);
        return new TeamDashboard(compliance.team(manager), deadlines, "POST /api/assignments/reminders",
                reminders.remindedEmployees(manager, deadlines.referenceDate()));
    }

    /** Empresa, internos e externos; as taxas por BU somam-se (numeradores e denominadores) às da empresa. */
    @Transactional(readOnly = true)
    public CompanyDashboard company(String businessUnit, Boolean internal) {
        var company = compliance.company(businessUnit, internal);
        List<Reconciliation> rec = new ArrayList<>();
        Map<String, java.util.function.Function<ComplianceQueryService.RatesView, ComplianceQueryService.RateView>> kinds = new LinkedHashMap<>();
        kinds.put("obligation", ComplianceQueryService.RatesView::obligation);
        kinds.put("training", ComplianceQueryService.RatesView::training);
        kinds.put("employee", ComplianceQueryService.RatesView::employee);
        kinds.forEach((name, get) -> {
            long num = 0;
            long den = 0;
            for (var v : company.byBusinessUnit().values()) {
                num += get.apply(v).numerator();
                den += get.apply(v).denominator();
            }
            var c = get.apply(company.rates());
            rec.add(new Reconciliation(name, c.numerator(), num, c.denominator(), den, c.numerator() == num && c.denominator() == den));
        });
        return new CompanyDashboard(company, compliance.company(businessUnit, true), compliance.company(businessUnit, false), population.population(),
                rec, rec.stream().allMatch(Reconciliation::ok));
    }

    private static List<AssignmentService.Line> of(List<AssignmentService.Line> all, AssignmentType t) {
        return all.stream().filter(l -> l.type() == t).toList();
    }

    private List<RequestService.RequestView> requestsOf(Session s, Long employeeId) {
        try {
            return requests.search(s, null, employeeId, 0, 50).items();
        } catch (ApiException.Forbidden e) {
            return List.of();
        }
    }
}
