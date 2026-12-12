package com.klx.learninghub.people.service;

import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.domain.EmployeeType;
import com.klx.learninghub.people.repository.EmployeeRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * População ativa na data de referência (FD 3.3): Is Active verdadeiro, entrada ausente ou não posterior à data e
 * saída ausente ou posterior à data. Saídas datadas e entradas futuras prevalecem sobre uma flag incoerente.
 * Quem não tem inscrições também conta. Nunca usa a data do relógio: a data vem dos parâmetros (AT05).
 */
@Service
@RequiredArgsConstructor
public class ActivePopulationService {

    /** Bucket explícito para pessoas sem BU primária (nunca escondido nem imputado). */
    public static final String UNKNOWN_BU = "Unknown";

    private final EmployeeRepository employees;
    private final ConfigService config;

    public record BuCount(String businessUnit, long total, long internal, long external) {
    }

    /** Facto de uma pessoa ativa, sem expor a entidade (para o motor de conformidade e outros módulos). */
    public record PersonFact(Long employeeId, String fullName, String email, String businessUnit, boolean internal,
                             String hrRole, LocalDate entryDate, LocalDate internalizationDate, Long managerId) {
    }

    public record Population(LocalDate referenceDate, long total, long internal, long external, List<BuCount> byBusinessUnit) {
    }

    public static boolean isActive(Employee e, LocalDate ref) {
        return e.isActiveFlag()
                && (e.getEntryDate() == null || !e.getEntryDate().isAfter(ref))
                && (e.getLeaveDate() == null || e.getLeaveDate().isAfter(ref));
    }

    @Transactional(readOnly = true)
    public LocalDate referenceDate() {
        return config.referenceDate();
    }

    @Transactional(readOnly = true)
    public List<Employee> activeOnReferenceDate() {
        return employees.findActiveOn(config.referenceDate());
    }

    /** Pessoas ativas na data de referência (BU nula = sem BU primária suportada). */
    @Transactional(readOnly = true)
    public List<PersonFact> activeFacts() {
        return employees.findActiveOn(config.referenceDate()).stream().map(e -> new PersonFact(e.getEmployeeId(), e.getFullName(),
                e.getPrimaryEmail(), e.getPrimaryBu() == null ? null : e.getPrimaryBu().getBuCode(),
                e.getEmployeeType() == EmployeeType.INTERNAL, e.getHrRole(), e.getEntryDate(), e.getInternalizationDate(),
                e.getManager() == null ? null : e.getManager().getEmployeeId())).toList();
    }

    /** Ids das pessoas ativas na data de referência (para outros módulos, sem expor a entidade). */
    @Transactional(readOnly = true)
    public java.util.Set<Long> activeEmployeeIds() {
        return employees.findActiveOn(config.referenceDate()).stream().map(Employee::getEmployeeId)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    @Transactional(readOnly = true)
    public Population population() {
        LocalDate ref = config.referenceDate();
        Map<String, long[]> byBu = new LinkedHashMap<>();   // [internal, external]
        for (Object[] row : employees.countActiveByBuAndType(ref)) {
            String bu = row[0] == null ? UNKNOWN_BU : (String) row[0];
            long n = (Long) row[2];
            long[] acc = byBu.computeIfAbsent(bu, k -> new long[2]);
            acc[row[1] == EmployeeType.INTERNAL ? 0 : 1] += n;
        }
        List<BuCount> list = new ArrayList<>();
        byBu.forEach((bu, c) -> list.add(new BuCount(bu, c[0] + c[1], c[0], c[1])));
        list.sort(Comparator.comparingLong(BuCount::total).reversed().thenComparing(BuCount::businessUnit));
        long internal = list.stream().mapToLong(BuCount::internal).sum();
        long external = list.stream().mapToLong(BuCount::external).sum();
        return new Population(ref, internal + external, internal, external, list);
    }
}
