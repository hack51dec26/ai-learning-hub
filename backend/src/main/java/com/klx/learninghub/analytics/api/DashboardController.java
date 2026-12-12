package com.klx.learninghub.analytics.api;

import com.klx.learninghub.analytics.service.DashboardService;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Painéis de pessoas (AT07)")
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboards;
    private final CurrentSession currentSession;

    @Operation(summary = "O painel da própria sessão: obrigações, recomendações, certificações, acessos, pedidos e histórico")
    @GetMapping("/me")
    public DashboardService.EmployeeDashboard me() {
        var s = currentSession.require();
        return dashboards.employee(s, s.employeeId());
    }

    @Operation(summary = "Painel de um colaborador. TRAINING: qualquer; MANAGER: subordinados diretos (outros: 403); os restantes: só o próprio")
    @GetMapping("/employees/{employeeId}")
    public DashboardService.EmployeeDashboard employee(@PathVariable Long employeeId) {
        return dashboards.employee(currentSession.require(), employeeId);
    }

    @Operation(summary = "Painel da equipa: estado, três taxas, em atraso e a vencer. A ação de lembrete é POST /api/assignments/reminders")
    @RequireRole(AppRole.MANAGER)
    @GetMapping("/team")
    public DashboardService.TeamDashboard team(@RequestParam(defaultValue = "30") int windowDays) {
        return dashboards.team(currentSession.require(), windowDays);
    }

    @Operation(summary = "Painel da empresa: por BU, internos/externos e reconciliação (soma das BU = empresa)")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/company")
    public DashboardService.CompanyDashboard company(@RequestParam(required = false) String businessUnit, @RequestParam(required = false) Boolean internal) {
        return dashboards.company(businessUnit, internal);
    }
}
