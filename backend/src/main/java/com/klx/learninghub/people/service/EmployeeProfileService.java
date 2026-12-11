package com.klx.learninghub.people.service;

import com.klx.learninghub.catalog.service.PiforRuleEngine;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.domain.EmployeeType;
import com.klx.learninghub.people.repository.EmployeeRepository;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Perfil de colaborador com controlo de acesso no servidor (AT07/AT15): TRAINING vê toda a organização, MANAGER só
 * os subordinados diretos válidos, EMPLOYEE só a si próprio, FINANCE nenhum perfil alheio; qualquer sessão vê o próprio perfil. Fora do escopo a
 * resposta é 403 (e o motivo não revela dados da pessoa).
 */
@Service
@RequiredArgsConstructor
public class EmployeeProfileService {

    public record PiforView(boolean matched, Integer rulePriority, String targetGroup, List<String> codes) {
    }

    public record Profile(Long employeeId, String email, String fullName, EmployeeType employeeType, String businessUnit,
                          String team, String jobTitle, String hrRole, String managerEmail, LocalDate entryDate,
                          LocalDate leaveDate, boolean activeOnReferenceDate, String ifcamExternalId, PiforView pifor) {
    }

    public record TeamMember(Long employeeId, String email, String fullName, String businessUnit, String jobTitle,
                             boolean activeOnReferenceDate) {
    }

    private final EmployeeRepository employees;
    private final HierarchyService hierarchy;
    private final PiforRuleEngine pifor;
    private final ConfigService config;

    @Transactional(readOnly = true)
    public Profile profile(Session session, Long employeeId) {
        Employee e = employees.findById(employeeId).orElse(null);
        if (!canView(session, employeeId) || e == null) {
            // 404 e 403 indistinguíveis para não revelar quem existe fora do escopo.
            throw new ApiException.Forbidden("Sem acesso a este colaborador.");
        }
        LocalDate ref = config.referenceDate();
        String bu = e.getPrimaryBu() == null ? null : e.getPrimaryBu().getBuCode();
        var p = pifor.evaluate(e.getEmployeeType() == EmployeeType.INTERNAL, bu, e.getHrRole());
        return new Profile(e.getEmployeeId(), e.getPrimaryEmail(), e.getFullName(), e.getEmployeeType(), bu, e.getTeam(),
                e.getJobTitle(), e.getHrRole(), e.getManager() == null ? null : e.getManager().getPrimaryEmail(),
                e.getEntryDate(), e.getLeaveDate(), ActivePopulationService.isActive(e, ref), e.getIfcamExternalId(),
                new PiforView(p.matched(), p.priority(), p.targetGroup(), p.codes()));
    }

    @Transactional(readOnly = true)
    public List<TeamMember> directReports(Session session, boolean includeInactive) {
        LocalDate ref = config.referenceDate();
        return hierarchy.directReports(session.employeeId(), includeInactive).stream()
                .map(e -> new TeamMember(e.getEmployeeId(), e.getPrimaryEmail(), e.getFullName(),
                        e.getPrimaryBu() == null ? null : e.getPrimaryBu().getBuCode(), e.getJobTitle(),
                        ActivePopulationService.isActive(e, ref)))
                .toList();
    }

    private boolean canView(Session session, Long targetId) {
        if (session.employeeId().equals(targetId)) {
            return true;
        }
        return switch (session.role()) {
            case TRAINING -> true;
            case MANAGER -> hierarchy.isDirectReport(session.employeeId(), targetId);
            default -> false;
        };
    }
}
