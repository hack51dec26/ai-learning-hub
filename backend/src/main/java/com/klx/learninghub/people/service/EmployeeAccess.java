package com.klx.learninghub.people.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Política única de "quem pode ver os dados de quem" (AT07/AT15), reutilizada por todos os módulos:
 * qualquer sessão vê os seus próprios dados; TRAINING vê toda a organização; MANAGER só os subordinados diretos
 * válidos; EMPLOYEE e FINANCE nunca veem dados alheios. Fora do escopo a resposta é sempre 403.
 */
@Service
@RequiredArgsConstructor
public class EmployeeAccess {

    private final HierarchyService hierarchy;

    public boolean canView(Session session, Long targetEmployeeId) {
        if (session.employeeId().equals(targetEmployeeId)) {
            return true;
        }
        return switch (session.role()) {
            case TRAINING -> true;
            case MANAGER -> hierarchy.isDirectReport(session.employeeId(), targetEmployeeId);
            default -> false;
        };
    }

    public void requireView(Session session, Long targetEmployeeId) {
        if (targetEmployeeId == null || !canView(session, targetEmployeeId)) {
            throw new ApiException.Forbidden("You cannot access this employee.");
        }
    }
}
