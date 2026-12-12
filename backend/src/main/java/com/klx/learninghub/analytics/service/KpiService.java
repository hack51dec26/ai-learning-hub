package com.klx.learninghub.analytics.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.ConfigKey;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.ActivePopulationService.PersonFact;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.people.service.HrDirectoryFacts;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * KPIs executivos (AT13, FD 3.7). Um só conjunto de dados por pedido ({@link Dataset}) alimenta os indicadores e o rastreio dos registos
 * que contribuem para cada um: o que se mostra e o que se audita nunca divergem. Data de atividade = {@code learning_activity.activity_date}
 * (já resolvida na importação: último acesso, senão conclusão, senão início de inscrição). Os nomes de ficheiro dos extratos nunca filtram.
 */
@Service
@RequiredArgsConstructor
public class KpiService {

    public record Filter(LocalDate from, LocalDate to, String businessUnit, Boolean internal, Long employeeId, List<String> businessUnits) {
        public Filter(LocalDate from, LocalDate to, String businessUnit, Boolean internal, Long employeeId) {
            this(from, to, businessUnit, internal, employeeId, List.of());
        }

        public boolean includesBusinessUnit(String bu) {
            String name = bu == null ? "Unknown" : bu;
            return (businessUnit == null || businessUnit.equalsIgnoreCase(name))
                    && (businessUnits == null || businessUnits.isEmpty() || businessUnits.stream().anyMatch(name::equalsIgnoreCase));
        }
    }

    public record Rate(Long numerator, Long denominator, Double percent, String display) {
    }

    public record Hours(BigDecimal total, long recordsWithHours, long recordsMissingHours, String note) {
    }

    public record Average(BigDecimal value, String display, long employees) {
    }

    public record Coverage(String provider, long records, LocalDate firstActivity, LocalDate lastActivity, long undated, List<String> periods,
                           boolean coversInterval, String note) {
    }

    public record Kpis(LocalDate referenceDate, LocalDate from, LocalDate to, String scope, long activePeople, long trainingRequests,
                       long approvedRequests, long implementedTrainings, Rate implementationRate, Map<String, Long> trainingStatus,
                       Hours totalTrainingHours, Average averageTrainingHours, long distinctCourses, long individualParticipations,
                       ComplianceQueryService.Summary compliance, List<Coverage> coverage, Map<String, Object> diagnostics) {
    }

    /** Linha de atividade já filtrada (pessoa ativa no escopo, data dentro do intervalo). */
    public record Act(long activityId, String provider, long employeeId, String courseKey, String status, BigDecimal hours, BigDecimal progress,
                      boolean completed, LocalDate activityDate, String requestId) {
    }

    public record Req(String requestId, long employeeId, String state, LocalDate requestDate, String courseId, String certificationId, boolean implemented) {
    }

    /** Dados de um pedido de KPIs: população, atividade e pedidos no mesmo escopo e intervalo. */
    public record Dataset(LocalDate reference, LocalDate from, LocalDate to, String scopeLabel, List<PersonFact> people, List<Act> activity,
                          List<Req> requests, long undated) {
    }

    private final JdbcTemplate jdbc;
    private final ConfigService config;
    private final ActivePopulationService population;
    private final HierarchyService hierarchy;
    private final HrDirectoryFacts hr;
    private final EmployeeAccess access;
    private final ComplianceQueryService compliance;

    @Transactional(readOnly = true)
    public Kpis compute(Session s, Filter f) {
        Dataset d = dataset(s, f);
        Set<Long> ids = new HashSet<>();
        d.people().forEach(p -> ids.add(p.employeeId()));
        List<Req> approved = d.requests().stream().filter(r -> r.state().equals("APPROVED")).toList();
        long implemented = approved.stream().filter(Req::implemented).count();

        Map<String, Long> status = new LinkedHashMap<>();
        for (String k : List.of("COMPLETED", "NOT_COMPLETED", "IN_PROGRESS", "NOT_STARTED")) {
            status.put(k, d.activity().stream().filter(a -> a.status().equals(k)).count());
        }
        BigDecimal total = BigDecimal.ZERO;
        long withHours = 0;
        long missing = 0;
        for (Act a : d.activity()) {
            if (a.hours() == null) {
                missing++;
            } else {
                withHours++;
                total = total.add(a.hours());
            }
        }
        int hd = config.getInt(ConfigKey.HOURS_DECIMALS);
        String na = config.getString(ConfigKey.ZERO_DENOMINATOR_DISPLAY);
        BigDecimal avg = d.people().isEmpty() ? null : total.divide(BigDecimal.valueOf(d.people().size()), 20, RoundingMode.HALF_UP);
        Set<String> courses = new HashSet<>();
        Set<String> participations = new HashSet<>();
        d.activity().forEach(a -> {
            courses.add(a.provider() + "|" + a.courseKey());
            participations.add(a.employeeId() + "|" + a.provider() + "|" + a.courseKey());
        });

        Map<String, Object> diag = new LinkedHashMap<>();
        diag.put("undatedRecordsExcluded", d.undated());
        diag.put("note", "Só contam pessoas ativas na data de referência; as horas são observadas (nunca a duração estimada).");
        return new Kpis(d.reference(), d.from(), d.to(), d.scopeLabel(), d.people().size(), d.requests().size(), approved.size(), implemented,
                rate(implemented, approved.size()), status,
                new Hours(total.setScale(hd, RoundingMode.HALF_UP), withHours, missing,
                        missing == 0 ? null : missing + " registos sem horas observadas: não entram no total (em falta ≠ zero)."),
                new Average(avg == null ? null : avg.setScale(hd, RoundingMode.HALF_UP), avg == null ? na : avg.setScale(hd, RoundingMode.HALF_UP).toPlainString(), d.people().size()),
                courses.size(), participations.size(), compliance.scoped(p -> ids.contains(p.employeeId())), coverage(d.from(), d.to()), diag);
    }

    // ---------------------------------------------------------------- rastreio (AT14)

    public record TraceItem(Map<String, Object> record, String role) {
    }

    /** Registos que contribuem para um KPI. {@code role}: NUMERATOR, DENOMINATOR, ou INCLUDED quando é uma soma/contagem. */
    @Transactional(readOnly = true)
    public Map<String, Object> trace(Session s, Filter f, String kpi, int page, int size) {
        Dataset d = dataset(s, f);
        List<TraceItem> items = new ArrayList<>();
        String definition;
        switch (kpi) {
            case "trainingRequests" -> {
                definition = "Pedidos distintos criados no intervalo, em qualquer estado.";
                d.requests().forEach(r -> items.add(new TraceItem(reqMap(r), "INCLUDED")));
            }
            case "implementedTrainings" -> {
                definition = "Pedidos aprovados com atividade ligada (RequestID) com progresso, conclusão ou horas positivas.";
                d.requests().stream().filter(r -> r.state().equals("APPROVED") && r.implemented()).forEach(r -> items.add(new TraceItem(reqMap(r), "INCLUDED")));
            }
            case "implementationRate" -> {
                definition = "Numerador = aprovados implementados; denominador = todos os aprovados criados no intervalo.";
                d.requests().stream().filter(r -> r.state().equals("APPROVED")).forEach(r -> {
                    items.add(new TraceItem(reqMap(r), r.implemented() ? "NUMERATOR" : "DENOMINATOR"));
                });
            }
            case "totalHours", "averageHours" -> {
                definition = kpi.equals("totalHours") ? "Soma das horas observadas dos registos datados no intervalo."
                        : "Horas observadas ÷ pessoas ativas do escopo (including employees with no recorded activity). The records are the numerator; the people are the denominator.";
                d.activity().forEach(a -> items.add(new TraceItem(actMap(a), "NUMERATOR")));
                if (kpi.equals("averageHours")) {
                    d.people().forEach(p -> items.add(new TraceItem(Map.of("employeeId", p.employeeId(), "businessUnit", p.businessUnit() == null ? "Unknown" : p.businessUnit()), "DENOMINATOR")));
                }
            }
            case "trainingStatus", "distinctCourses", "individualParticipations" -> {
                definition = "Registos de atividade datados no intervalo, de pessoas ativas do escopo.";
                d.activity().forEach(a -> items.add(new TraceItem(actMap(a), "INCLUDED")));
            }
            case "complianceRate" -> {
                definition = "Pessoas abrangidas: numerador = sem obrigações Non-Compliant; denominador = todas as abrangidas (Unresolved e Not Applicable ficam de fora).";
                Set<Long> ids = new HashSet<>();
                d.people().forEach(p -> ids.add(p.employeeId()));
                compliance.lines(s, null, null, null).stream().filter(l -> ids.contains(l.employeeId())).forEach(l -> {
                    String st = l.status().name();
                    if (st.equals("UNRESOLVED") || st.equals("NOT_APPLICABLE")) {
                        return;
                    }
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("employeeId", l.employeeId());
                    m.put("businessUnit", l.businessUnit() == null ? "Unknown" : l.businessUnit());
                    m.put("status", st);
                    m.put("obligations", l.obligations());
                    items.add(new TraceItem(m, st.equals("NON_COMPLIANT") ? "DENOMINATOR" : "NUMERATOR"));
                });
            }
            default -> throw new ApiException.BadRequest("UNKNOWN_KPI", "Unknown KPI: " + kpi + ". Valid values: trainingRequests, implementedTrainings, implementationRate, "
                    + "trainingStatus, totalHours, averageHours, distinctCourses, individualParticipations, complianceRate.");
        }
        int sz = Math.min(Math.max(size, 1), 500);
        int from = (int) Math.min((long) Math.max(page, 0) * sz, items.size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kpi", kpi);
        out.put("definition", definition);
        out.put("referenceDate", d.reference());
        out.put("from", d.from());
        out.put("to", d.to());
        out.put("totalElements", items.size());
        out.put("numerator", items.stream().filter(i -> i.role().equals("NUMERATOR")).count());
        out.put("denominator", items.stream().filter(i -> !i.role().equals("INCLUDED")).count());
        out.put("page", Math.max(page, 0));
        out.put("size", sz);
        out.put("items", items.subList(from, Math.min(from + sz, items.size())));
        return out;
    }

    // ---------------------------------------------------------------- conjunto de dados

    /** Dados do próprio colaborador (exportação pessoal): mesmo cálculo, escopo fixo na pessoa. */
    @Transactional(readOnly = true)
    public Dataset datasetForOwn(Session s, Filter f) {
        return build(s, f, Set.of(s.employeeId()));
    }

    @Transactional(readOnly = true)
    public Dataset dataset(Session s, Filter f) {
        Set<Long> scope = switch (s.role()) {
            case TRAINING -> null;
            case MANAGER -> hierarchy.directReportIds(s.employeeId());
            default -> throw new ApiException.Forbidden("Executive KPIs are available to the Training and Manager roles.");
        };
        return build(s, f, scope);
    }

    private Dataset build(Session s, Filter f, Set<Long> scope) {
        LocalDate ref = config.referenceDate();
        LocalDate from = f.from() != null ? f.from() : LocalDate.of(ref.getYear(), 1, 1);
        LocalDate to = f.to() != null ? f.to() : ref;
        if (to.isBefore(from)) {
            throw new ApiException.BadRequest("INVALID_INTERVAL", "'to' must be on or after 'from'.");
        }
        if (f.employeeId() != null) {
            access.requireView(s, f.employeeId());
        }
        String scopeLabel = (scope == null ? "COMPANY" : s.role() == AppRole.MANAGER ? "TEAM" : "SELF") + (f.employeeId() != null ? ":EMPLOYEE" : "");
        List<PersonFact> people = population.activeFacts().stream().filter(p -> matches(p.employeeId(), p.businessUnit(), p.internal(), scope, f)).toList();
        Set<Long> ids = new HashSet<>();
        people.forEach(p -> ids.add(p.employeeId()));

        // Atividade: pessoa identificada e ativa no escopo, com data dentro do intervalo inclusivo
        long undated = 0;
        List<Act> acts = new ArrayList<>();
        var rows = jdbc.queryForList("""
                select activity_id, provider::text provider, employee_id, coalesce(provider_content_id, course_id, content_name, 'unknown') course_key,
                       is_completed, progress_percent, observed_hours, registration_end, activity_date, request_id
                from learning_activity where identity_status = 'RESOLVED' and employee_id is not null""");
        for (var r : rows) {
            long emp = ((Number) r.get("employee_id")).longValue();
            if (!ids.contains(emp)) {
                continue;
            }
            LocalDate date = r.get("activity_date") == null ? null : ((java.sql.Date) r.get("activity_date")).toLocalDate();
            if (date == null) {
                undated++;
                continue;
            }
            if (date.isBefore(from) || date.isAfter(to)) {
                continue;
            }
            boolean completed = (Boolean) r.get("is_completed");
            BigDecimal progress = (BigDecimal) r.get("progress_percent");
            LocalDate end = r.get("registration_end") == null ? null : ((java.sql.Date) r.get("registration_end")).toLocalDate();
            String status = completed ? "COMPLETED" : end != null && end.isBefore(ref) ? "NOT_COMPLETED"
                    : progress != null && progress.signum() > 0 ? "IN_PROGRESS" : "NOT_STARTED";
            acts.add(new Act(((Number) r.get("activity_id")).longValue(), (String) r.get("provider"), emp, (String) r.get("course_key"), status,
                    (BigDecimal) r.get("observed_hours"), progress, completed, date, (String) r.get("request_id")));
        }

        // Pedidos: criados no intervalo, qualquer estado, de pessoas do escopo (inclui quem entretanto deixou de estar ativo)
        Map<Long, HrDirectoryFacts.HrPerson> everyone = new HashMap<>();
        hr.all().forEach(p -> everyone.put(p.employeeId(), p));
        Set<String> implementedIds = new HashSet<>(jdbc.queryForList("""
                select distinct request_id from learning_activity where request_id is not null
                  and (is_completed or coalesce(progress_percent, 0) > 0 or coalesce(observed_hours, 0) > 0)""", String.class));
        List<Req> reqs = new ArrayList<>();
        jdbc.query("select request_id, employee_id, state::text, request_date, course_id, certification_id from training_request where request_date between ? and ? order by request_id",
                rs -> {
                    long emp = rs.getLong(2);
                    var p = everyone.get(emp);
                    if (p != null && matches(emp, p.primaryBu(), p.internal(), scope, f)) {
                        reqs.add(new Req(rs.getString(1), emp, rs.getString(3), rs.getObject(4, LocalDate.class), rs.getString(5), rs.getString(6), implementedIds.contains(rs.getString(1))));
                    }
                }, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        return new Dataset(ref, from, to, scopeLabel, people, acts, reqs, undated);
    }

    private static boolean matches(long emp, String bu, boolean internal, Set<Long> scope, Filter f) {
        return (scope == null || scope.contains(emp))
                && (f.employeeId() == null || f.employeeId() == emp)
                && (f.internal() == null || f.internal() == internal)
                && f.includesBusinessUnit(bu);
    }

    /** Cobertura dos fornecedores: o que os extratos realmente observam. Nunca se extrapola nem se reparte o mensal do Pluralsight. */
    private List<Coverage> coverage(LocalDate from, LocalDate to) {
        Map<String, List<String>> periods = new TreeMap<>();
        jdbc.query("select provider::text, period_label from learning_activity where period_label is not null group by 1, 2 order by 1, 2",
                rs -> { periods.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(rs.getString(2)); });
        List<Coverage> out = new ArrayList<>();
        jdbc.query("select provider::text, count(*), min(activity_date), max(activity_date), count(*) filter (where activity_date is null) "
                + "from learning_activity group by 1 order by 1", rs -> {
            LocalDate min = rs.getObject(3, LocalDate.class);
            LocalDate max = rs.getObject(4, LocalDate.class);
            boolean covers = min != null && !min.isAfter(from) && !max.isBefore(to);
            out.add(new Coverage(rs.getString(1), rs.getLong(2), min, max, rs.getLong(5), periods.getOrDefault(rs.getString(1), List.of()), covers,
                    covers ? "Observações cobrem o intervalo." : "Observations do not cover the whole interval: totals reflect the recorded activity, with no extrapolation or year-over-year comparisons."));
        });
        return out;
    }

    private Rate rate(long num, long den) {
        if (den == 0) {
            return new Rate(num, den, null, config.getString(ConfigKey.ZERO_DENOMINATOR_DISPLAY));
        }
        int decimals = config.getInt(ConfigKey.RATE_DECIMALS);
        double pct = BigDecimal.valueOf(100.0 * num / den).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
        return new Rate(num, den, pct, String.format(java.util.Locale.ROOT, "%." + decimals + "f%%", pct));
    }

    private static Map<String, Object> reqMap(Req r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", r.requestId());
        m.put("employeeId", r.employeeId());
        m.put("state", r.state());
        m.put("requestDate", r.requestDate());
        m.put("courseId", r.courseId());
        m.put("certificationId", r.certificationId());
        m.put("implemented", r.implemented());
        return m;
    }

    private static Map<String, Object> actMap(Act a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("activityId", a.activityId());
        m.put("employeeId", a.employeeId());
        m.put("provider", a.provider());
        m.put("course", a.courseKey());
        m.put("activityDate", a.activityDate());
        m.put("status", a.status());
        m.put("observedHours", a.hours());
        m.put("requestId", a.requestId());
        return m;
    }

    /** O papel não autorizado a KPIs recebe 403 (o escopo é validado em {@link #dataset}). */
    static boolean allowed(AppRole r) {
        return r == AppRole.TRAINING || r == AppRole.MANAGER;
    }
}
