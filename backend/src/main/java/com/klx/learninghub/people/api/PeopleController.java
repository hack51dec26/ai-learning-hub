package com.klx.learninghub.people.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.people.service.EmployeeProfileService;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.people.service.IdentityResolver;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Pessoas e hierarquia (Fase 2)")
@RestController
@RequestMapping("/api/people")
@RequiredArgsConstructor
public class PeopleController {

    private final EmployeeProfileService profiles;
    private final ActivePopulationService population;
    private final HierarchyService hierarchy;
    private final IdentityResolver identity;
    private final CurrentSession currentSession;

    public record IdentityResponse(String status, Long employeeId, java.util.Set<Long> candidates) {
    }

    public record HierarchyIssuesResponse(Map<HierarchyService.IssueType, Long> countByType, int shown, List<HierarchyService.Issue> items) {
    }

    @Operation(summary = "Subordinados diretos da sessão (MANAGER). Por omissão só os ativos na data de referência")
    @RequireRole(AppRole.MANAGER)
    @GetMapping("/me/direct-reports")
    public List<EmployeeProfileService.TeamMember> directReports(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return profiles.directReports(currentSession.require(), includeInactive);
    }

    @Operation(summary = "População ativa na data de referência, por BU (TRAINING). BU em falta aparece como 'Unknown'")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/population")
    public ActivePopulationService.Population population() {
        return population.population();
    }

    @Operation(summary = "Resolve um email para uma pessoa (TRAINING): FOUND, AMBIGUOUS ou NOT_FOUND")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/identity")
    public IdentityResponse identity(@RequestParam String email) {
        var r = identity.resolve(email);
        return new IdentityResponse(r.status().name(), r.employeeId(), r.candidates());
    }

    @Operation(summary = "Anomalias da hierarquia (TRAINING): auto-ligações, ciclos, gestores externos ou por resolver")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/hierarchy/issues")
    public HierarchyIssuesResponse issues(@RequestParam(defaultValue = "200") int limit) {
        var issues = hierarchy.graph().issues();
        var counts = issues.stream().collect(Collectors.groupingBy(HierarchyService.Issue::type, Collectors.counting()));
        var items = issues.stream().limit(Math.max(0, Math.min(limit, 1000))).toList();
        return new HierarchyIssuesResponse(counts, items.size(), items);
    }

    @Operation(summary = "Perfil de colaborador com PIFOR aplicável. TRAINING: qualquer; MANAGER: subordinados diretos; EMPLOYEE e FINANCE: só o próprio")
    @GetMapping("/{employeeId}")
    public EmployeeProfileService.Profile profile(@PathVariable Long employeeId) {
        return profiles.profile(currentSession.require(), employeeId);
    }
}
