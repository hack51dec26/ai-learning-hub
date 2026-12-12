package com.klx.learninghub.people.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.security.SessionResolver;
import com.klx.learninghub.people.domain.AppUserRoleId;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.repository.AppUserRoleRepository;
import com.klx.learninghub.people.repository.EmployeeRepository;
import com.klx.learninghub.shared.domain.AppRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regra de sessão: qualquer colaborador ativo pode atuar como EMPLOYEE; MANAGER, TRAINING e FINANCE exigem
 * o role atribuído em app_user_role. Cada sessão tem exatamente um role (nunca combinados).
 */
@Service
@RequiredArgsConstructor
public class PeopleSessionResolver implements SessionResolver {

    private final EmployeeRepository employees;
    private final AppUserRoleRepository roles;

    @Override
    @Transactional(readOnly = true)
    public Session resolve(String email, AppRole role) {
        Employee e = employees.findByPrimaryEmailIgnoreCase(email.trim())
                .orElseThrow(() -> new ApiException.Unauthorized("Utilizador desconhecido."));
        boolean allowed = role == AppRole.EMPLOYEE
                ? e.isActiveFlag()
                : roles.existsById(new AppUserRoleId(e.getEmployeeId(), role));
        if (!allowed) {
            throw new ApiException.Forbidden("O utilizador não detém o role " + role + ".");
        }
        return new Session(e.getEmployeeId(), e.getPrimaryEmail(), e.getFullName(), role);
    }
}
