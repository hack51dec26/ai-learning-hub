package com.klx.learninghub.people.service;

import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.domain.EmployeeType;
import com.klx.learninghub.people.repository.EmployeeRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hierarquia de gestão e acesso a subordinados diretos (FD 3.3, AT07/AT15).
 * <p>Uma ligação só vale se for válida: auto-ligações e ciclos são reportados e removidos; gestor externo ou
 * não resolvido no RH nunca concede acesso. O grafo efetivo é usado por tudo o que decida "quem é subordinado de quem".
 */
@Service
@RequiredArgsConstructor
public class HierarchyService {

    public enum IssueType { SELF_LINK, CYCLE, EXTERNAL_MANAGER, MANAGER_UNRESOLVED }

    public record Issue(IssueType type, Long employeeId, Long managerId, String detail) {
    }

    /** {@code managerOf}: apenas as ligações válidas (empregado → gestor). */
    public record Graph(Map<Long, Long> managerOf, List<Issue> issues) {
    }

    private final EmployeeRepository employees;
    private final ConfigService config;

    @Transactional(readOnly = true)
    public Graph graph() {
        Map<Long, Long> parent = new HashMap<>();
        List<Issue> issues = new ArrayList<>();
        for (Object[] row : employees.findManagerEdges()) {
            Long id = (Long) row[0];
            Long mgr = (Long) row[1];
            if (mgr == null) {
                continue;
            }
            if (mgr.equals(id)) {
                issues.add(new Issue(IssueType.SELF_LINK, id, mgr, "O colaborador é o seu próprio gestor; ligação removida."));
            } else if (row[2] == EmployeeType.EXTERNAL) {
                issues.add(new Issue(IssueType.EXTERNAL_MANAGER, id, mgr, "Gestor externo nunca concede acesso; ligação removida."));
            } else {
                parent.put(id, mgr);
            }
        }
        removeCycles(parent, issues);
        for (Object[] row : employees.findUnresolvedManagerRefs()) {
            issues.add(new Issue(IssueType.MANAGER_UNRESOLVED, (Long) row[0], null,
                    "O gestor '" + row[1] + "' não existe no registo de RH."));
        }
        return new Graph(parent, issues);
    }

    /** Percorre cada cadeia para cima; ao regressar a um nó da cadeia atual encontrou um ciclo, e remove-lhe todas as arestas. */
    private static void removeCycles(Map<Long, Long> parent, List<Issue> issues) {
        Map<Long, Integer> state = new HashMap<>();   // 1 = na cadeia atual, 2 = concluído
        List<Set<Long>> cycles = new ArrayList<>();
        for (Long start : new ArrayList<>(parent.keySet())) {
            if (state.containsKey(start)) {
                continue;
            }
            List<Long> path = new ArrayList<>();
            Long cur = start;
            while (cur != null && !state.containsKey(cur)) {
                state.put(cur, 1);
                path.add(cur);
                cur = parent.get(cur);
            }
            if (cur != null && state.get(cur) == 1) {
                cycles.add(new HashSet<>(path.subList(path.indexOf(cur), path.size())));
            }
            path.forEach(n -> state.put(n, 2));
        }
        for (Set<Long> cycle : cycles) {
            cycle.forEach(parent::remove);
            Long first = cycle.stream().min(Long::compare).orElseThrow();
            issues.add(new Issue(IssueType.CYCLE, first, parent.get(first),
                    "Ciclo de gestão entre os colaboradores " + cycle.stream().sorted().toList() + "; ligações removidas."));
        }
    }

    /** Subordinados diretos válidos. Por omissão só os ativos na data de referência; com {@code includeInactive} todos. */
    @Transactional(readOnly = true)
    public List<Employee> directReports(Long managerId, boolean includeInactive) {
        Set<Long> ids = new HashSet<>();
        graph().managerOf().forEach((emp, mgr) -> {
            if (mgr.equals(managerId)) {
                ids.add(emp);
            }
        });
        if (ids.isEmpty()) {
            return List.of();
        }
        LocalDate ref = config.referenceDate();
        return employees.findAllWithBuByIdIn(ids).stream()
                .filter(e -> includeInactive || ActivePopulationService.isActive(e, ref))
                .toList();
    }

    /** Gestor direto válido da pessoa, ou nulo (sem gestor, externo, ciclo ou auto-ligação). */
    @Transactional(readOnly = true)
    public Long managerIdOf(Long employeeId) {
        return graph().managerOf().get(employeeId);
    }

    /** Ids dos subordinados diretos válidos (todos, ativos ou não). */
    @Transactional(readOnly = true)
    public Set<Long> directReportIds(Long managerId) {
        Set<Long> ids = new HashSet<>();
        graph().managerOf().forEach((emp, mgr) -> {
            if (mgr.equals(managerId)) {
                ids.add(emp);
            }
        });
        return ids;
    }

    @Transactional(readOnly = true)
    public boolean isDirectReport(Long managerId, Long employeeId) {
        return managerId.equals(graph().managerOf().get(employeeId));
    }

    /** Todos os subordinados, diretos e indiretos (recursivo), sem ciclos. Só a camada do assistente o usa, e só com {@code klx.assistant.manager-scope=subtree}. */
    @Transactional(readOnly = true)
    public Set<Long> descendantIds(Long managerId) {
        java.util.Map<Long, List<Long>> children = new java.util.HashMap<>();
        graph().managerOf().forEach((emp, mgr) -> children.computeIfAbsent(mgr, k -> new java.util.ArrayList<>()).add(emp));
        Set<Long> out = new java.util.LinkedHashSet<>();
        java.util.ArrayDeque<Long> queue = new java.util.ArrayDeque<>(List.of(managerId));
        while (!queue.isEmpty()) {
            for (Long child : children.getOrDefault(queue.poll(), List.of())) {
                if (!child.equals(managerId) && out.add(child)) {
                    queue.add(child);
                }
            }
        }
        return out;
    }
}
