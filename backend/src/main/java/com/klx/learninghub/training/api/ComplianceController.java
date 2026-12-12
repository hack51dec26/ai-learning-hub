package com.klx.learninghub.training.api;

import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import com.klx.learninghub.training.service.compliance.ObligationSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Conformidade (AT04, AT05)")
@RestController
@RequestMapping("/api/compliance")
@RequiredArgsConstructor
public class ComplianceController {

    private final ComplianceQueryService queries;
    private final ObligationSyncService sync;
    private final CurrentSession currentSession;

    @Operation(summary = "Conformidade da própria sessão: estado, elegibilidade e obrigações (qualquer role)")
    @GetMapping("/me")
    public ComplianceQueryService.EmployeeDetail me() {
        var s = currentSession.require();
        return queries.employee(s, s.employeeId());
    }

    @Operation(summary = "Conformidade de um colaborador. TRAINING: qualquer; MANAGER: subordinados diretos; os restantes: só o próprio")
    @GetMapping("/employees/{employeeId}")
    public ComplianceQueryService.EmployeeDetail employee(@PathVariable Long employeeId) {
        return queries.employee(currentSession.require(), employeeId);
    }

    @Operation(summary = "Lista de pessoas com o seu estado, filtrável (TRAINING: toda a organização; MANAGER: subordinados diretos)")
    @RequireRole({AppRole.TRAINING, AppRole.MANAGER})
    @GetMapping("/employees")
    public ComplianceQueryService.Page<ComplianceQueryService.EmployeeLine> employees(@RequestParam(required = false) EmployeeStatus status,
                                                                                      @RequestParam(required = false) String businessUnit,
                                                                                      @RequestParam(required = false) Boolean internal,
                                                                                      @RequestParam(defaultValue = "0") int page,
                                                                                      @RequestParam(defaultValue = "50") int size) {
        return queries.employees(currentSession.require(), status, businessUnit, internal, page, size);
    }

    @Operation(summary = "Painel da equipa do manager: contagens, três taxas, prazos a vencer e pessoas em risco (MANAGER)")
    @RequireRole(AppRole.MANAGER)
    @GetMapping("/team")
    public ComplianceQueryService.TeamView team() {
        return queries.team(currentSession.require());
    }

    @Operation(summary = "Conformidade da empresa e por BU (com bucket Unknown), filtrável por BU e interno/externo (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/summary")
    public ComplianceQueryService.Summary summary(@RequestParam(required = false) String businessUnit, @RequestParam(required = false) Boolean internal) {
        return queries.company(businessUnit, internal);
    }

    @Operation(summary = "Taxa por formação, das menos conformes para as mais (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/trainings")
    public List<ComplianceQueryService.CourseLine> trainings(@RequestParam(defaultValue = "50") int limit) {
        return queries.trainings(limit);
    }

    @Operation(summary = "Recalcula e persiste obrigações e estados, detetando transições para At Risk/Non-Compliant (TRAINING). Idempotente")
    @RequireRole(AppRole.TRAINING)
    @PostMapping("/recalculate")
    public ObligationSyncService.Report recalculate() {
        return sync.recalculate("manual");
    }
}
