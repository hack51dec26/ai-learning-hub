package com.klx.learninghub.training.service.compliance;

import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.service.compliance.ComplianceModel.EmployeeResult;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import com.klx.learninghub.training.service.compliance.ComplianceRules.Params;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * As três taxas do FD (3.6), sempre somando numeradores e denominadores (nunca fazendo a média de percentagens):
 * <ul>
 *   <li><b>Obrigação:</b> obrigações conformes (At Risk incluído) / todas as obrigações aplicáveis (formação + certificação).</li>
 *   <li><b>Formação:</b> o mesmo, só com obrigações de formação (por curso: pessoas conformes / pessoas abrangidas pelo curso).</li>
 *   <li><b>Pessoa:</b> pessoas abrangidas sem obrigação em incumprimento / pessoas abrangidas. Unresolved e Not Applicable
 *       ficam fora do numerador e do denominador, mas continuam na população ativa.</li>
 * </ul>
 * Denominador zero devolve {@code Ratio} sem percentagem (N/A), nunca 0%.
 */
public final class ComplianceReports {

    private ComplianceReports() {
    }

    public record Ratio(long numerator, long denominator) {
        /** Percentagem 0-100, ou {@code null} (N/A) com denominador zero. */
        public Double percent() {
            return denominator == 0 ? null : 100.0 * numerator / denominator;
        }
    }

    public record Rates(Ratio obligation, Ratio training, Ratio employee) {
    }

    public record StatusCounts(long compliant, long atRisk, long nonCompliant, long unresolved, long notApplicable, long total) {
    }

    public record CourseRate(String courseId, String title, Ratio rate, long overdue, long atRisk) {
    }

    public static Rates rates(List<EmployeeResult> employees, Params p) {
        long obNum = 0, obDen = 0, trNum = 0, trDen = 0, emNum = 0, emDen = 0;
        for (EmployeeResult e : employees) {
            for (Obligation o : e.obligations()) {
                boolean ok = ComplianceRules.countsAsCompliant(o.compliance(), p);
                obDen++;
                obNum += ok ? 1 : 0;
                if (!o.isCertification()) {
                    trDen++;
                    trNum += ok ? 1 : 0;
                }
            }
            if (e.status() != EmployeeStatus.UNRESOLVED && e.status() != EmployeeStatus.NOT_APPLICABLE) {
                emDen++;
                ComplianceStatus asObligation = ComplianceStatus.valueOf(e.status().name());
                emNum += ComplianceRules.countsAsCompliant(asObligation, p) ? 1 : 0;
            }
        }
        return new Rates(new Ratio(obNum, obDen), new Ratio(trNum, trDen), new Ratio(emNum, emDen));
    }

    public static StatusCounts counts(List<EmployeeResult> employees) {
        Map<EmployeeStatus, Long> m = new EnumMap<>(EmployeeStatus.class);
        employees.forEach(e -> m.merge(e.status(), 1L, Long::sum));
        return new StatusCounts(m.getOrDefault(EmployeeStatus.COMPLIANT, 0L), m.getOrDefault(EmployeeStatus.AT_RISK, 0L),
                m.getOrDefault(EmployeeStatus.NON_COMPLIANT, 0L), m.getOrDefault(EmployeeStatus.UNRESOLVED, 0L),
                m.getOrDefault(EmployeeStatus.NOT_APPLICABLE, 0L), employees.size());
    }

    /** Por BU primária, com um bucket {@code Unknown} explícito. As taxas de cada BU somam-se às da empresa (nunca médias). */
    public static Map<String, Rates> byBusinessUnit(List<EmployeeResult> employees, Params p) {
        Map<String, List<EmployeeResult>> groups = new TreeMap<>();
        employees.forEach(e -> groups.computeIfAbsent(e.businessUnitOrUnknown(), k -> new ArrayList<>()).add(e));
        Map<String, Rates> out = new LinkedHashMap<>();
        groups.forEach((bu, list) -> out.put(bu, rates(list, p)));
        return out;
    }

    /** Por curso (obrigações de formação): menos conformes primeiro. */
    public static List<CourseRate> byCourse(List<EmployeeResult> employees, Params p) {
        Map<String, long[]> acc = new LinkedHashMap<>();   // [conformes, total, atraso, atRisk]
        Map<String, String> titles = new LinkedHashMap<>();
        for (EmployeeResult e : employees) {
            for (Obligation o : e.obligations()) {
                if (o.isCertification()) {
                    continue;
                }
                long[] a = acc.computeIfAbsent(o.courseId(), k -> new long[4]);
                titles.putIfAbsent(o.courseId(), o.title());
                a[1]++;
                a[0] += ComplianceRules.countsAsCompliant(o.compliance(), p) ? 1 : 0;
                a[2] += o.compliance() == ComplianceStatus.NON_COMPLIANT ? 1 : 0;
                a[3] += o.compliance() == ComplianceStatus.AT_RISK ? 1 : 0;
            }
        }
        List<CourseRate> out = new ArrayList<>();
        acc.forEach((id, a) -> out.add(new CourseRate(id, titles.get(id), new Ratio(a[0], a[1]), a[2], a[3])));
        out.sort(Comparator.comparingDouble((CourseRate c) -> c.rate().percent() == null ? 101 : c.rate().percent()).thenComparing(CourseRate::courseId));
        return out;
    }
}
