package com.klx.learninghub.assistant.service;

import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.repository.EmployeeRepository;
import com.klx.learninghub.people.service.HierarchyService;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quem o assistente pode consultar, decidido em CÓDIGO e nunca pelo modelo. Por defeito segue o desenho funcional (FD §3.5: o Manager vê só os
 * subordinados diretos; Training toda a organização; Employee só a si). {@code klx.assistant.manager-scope=subtree} alarga o Manager a toda a árvore
 * de subordinados (diretos e indiretos); é uma decisão de política explícita, porque os painéis continuam a mostrar só os diretos.
 */
@Service
public class AssistantScope {

    /** O conjunto autorizado. {@code all}: toda a organização (TRAINING). */
    public record Scope(Long self, Set<Long> others, boolean all, boolean subtree) {
        public boolean canView(Long id) {
            return id != null && (self.equals(id) || all || others.contains(id));
        }

        /** Ids que a ferramenta pode devolver, incluindo o próprio. {@code null} = toda a organização. */
        public Set<Long> ids() {
            if (all) {
                return null;
            }
            Set<Long> out = new java.util.LinkedHashSet<>(others);
            out.add(self);
            return out;
        }
    }

    private final HierarchyService hierarchy;
    private final EmployeeRepository employees;
    private final boolean subtree;

    public AssistantScope(HierarchyService hierarchy, EmployeeRepository employees, @Value("${klx.assistant.manager-scope:direct}") String managerScope) {
        this.hierarchy = hierarchy;
        this.employees = employees;
        this.subtree = "subtree".equalsIgnoreCase(managerScope == null ? "" : managerScope.trim());
    }

    @Transactional(readOnly = true)
    public Scope of(Session s) {
        return switch (s.role()) {
            case TRAINING -> new Scope(s.employeeId(), Set.of(), true, false);
            case MANAGER -> new Scope(s.employeeId(), subtree ? hierarchy.descendantIds(s.employeeId()) : hierarchy.directReportIds(s.employeeId()), false, subtree);
            default -> new Scope(s.employeeId(), Set.of(), false, false);
        };
    }

    /** As pessoas do escopo (nome e e-mail), para resolver "o João" e para mascarar nomes antes de um modelo externo. */
    @Transactional(readOnly = true)
    public List<Employee> people(Scope scope) {
        if (scope.all()) {
            return employees.findAll();
        }
        return employees.findAllById(scope.ids());
    }

    @Transactional(readOnly = true)
    public Employee find(Long id) {
        return id == null ? null : employees.findById(id).orElse(null);
    }

    @Transactional(readOnly = true)
    public Long managerOf(Long employeeId) {
        return hierarchy.managerIdOf(employeeId);
    }

    @Transactional(readOnly = true)
    public Collection<Long> directReportsOf(Long employeeId) {
        return hierarchy.directReportIds(employeeId);
    }
}
