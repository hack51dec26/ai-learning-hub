package com.klx.learninghub.people.service;

import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.people.api.SessionController.DemoSessionResponse;
import com.klx.learninghub.people.api.SessionController.MeResponse;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.repository.AppUserRoleRepository;
import com.klx.learninghub.people.repository.EmployeeRepository;
import com.klx.learninghub.shared.domain.AppRole;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SessionQueryService {

    private final AppUserRoleRepository roles;
    private final EmployeeRepository employees;
    private final com.klx.learninghub.core.service.ConfigService config;

    /** Sessões demo atribuídas (FD 3.9), ordenadas por role. */
    @Transactional(readOnly = true)
    public List<DemoSessionResponse> demoSessions() {
        var assigned = roles.findAll();
        Map<Long, Employee> byId = employees.findAllById(assigned.stream().map(r -> r.getId().getEmployeeId()).toList())
                .stream().collect(Collectors.toMap(Employee::getEmployeeId, Function.identity()));
        return assigned.stream()
                .map(r -> new DemoSessionResponse(byId.get(r.getId().getEmployeeId()).getPrimaryEmail(),
                        byId.get(r.getId().getEmployeeId()).getFullName(), r.getId().getRole()))
                .sorted(Comparator.comparing(DemoSessionResponse::role).thenComparing(DemoSessionResponse::email))
                .toList();
    }

    @Transactional(readOnly = true)
    public MeResponse me(Session session) {
        Employee e = employees.findById(session.employeeId()).orElseThrow();
        return new MeResponse(e.getEmployeeId(), e.getPrimaryEmail(), e.getFullName(), session.role(),
                e.getPrimaryBu() == null ? null : e.getPrimaryBu().getBuCode(), e.getJobTitle(),
                e.getManager() == null ? null : e.getManager().getPrimaryEmail(), config.referenceDate(),
                config.getInt(com.klx.learninghub.core.service.ConfigKey.SHORT_COURSE_MAX_HOURS));
    }
}
