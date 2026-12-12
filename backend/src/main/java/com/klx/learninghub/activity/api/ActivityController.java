package com.klx.learninghub.activity.api;

import com.klx.learninghub.activity.service.ActivityImportService;
import com.klx.learninghub.activity.service.ActivityQueryService;
import com.klx.learninghub.activity.service.PlatformAccessService;
import com.klx.learninghub.core.api.PageResponse;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.shared.domain.AppRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Atividade de aprendizagem e plataformas (AT02, AT11)")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityImportService importer;
    private final ActivityQueryService queries;
    private final PlatformAccessService platforms;
    private final EmployeeAccess access;
    private final CurrentSession currentSession;

    @Operation(summary = "Importa o extrato de um fornecedor (ifcam, linkedin ou pluralsight; CSV). Idempotente (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @PostMapping(value = "/imports/{provider}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ActivityImportService.Report importFile(@PathVariable String provider, @RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new ApiException.BadRequest("IMPORT_EMPTY", "The file is empty.");
        }
        return importer.importFile(provider, file.getOriginalFilename() == null ? "upload.csv" : file.getOriginalFilename(), file.getBytes());
    }

    @Operation(summary = "Totais da atividade por fornecedor: registos, identificados, concluídos, horas observadas e linhas sem horas (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/activity/summary")
    public List<ActivityQueryService.SourceSummary> summary() {
        return queries.summary();
    }

    @Operation(summary = "Registos de atividade normalizados. TRAINING: qualquer filtro (incl. por resolver); MANAGER: subordinados; EMPLOYEE: os próprios")
    @GetMapping("/activity")
    public PageResponse<ActivityQueryService.ActivityView> list(@RequestParam(required = false) Long employeeId,
                                                                @RequestParam(required = false) String source,
                                                                @RequestParam(required = false) String identityStatus,
                                                                @RequestParam(defaultValue = "0") int page,
                                                                @RequestParam(defaultValue = "50") int size) {
        Session s = currentSession.require();
        boolean training = s.role() == AppRole.TRAINING;
        Long target = employeeId;
        if (!training) {
            target = target == null ? s.employeeId() : target;
            access.requireView(s, target);
            identityStatus = "RESOLVED";   // linhas por resolver não pertencem a ninguém: só o Training as vê
        }
        return queries.list(target, source, identityStatus, training, page, size);
    }

    @Operation(summary = "Plataformas de um colaborador: associação por atividade vs. direito de acesso (Active/Inactive/Unknown)")
    @GetMapping("/platform-access/employees/{employeeId}")
    public List<PlatformAccessService.ProviderView> forEmployee(@PathVariable Long employeeId) {
        access.requireView(currentSession.require(), employeeId);
        return platforms.forEmployee(employeeId);
    }

    @Operation(summary = "Plataformas da própria sessão")
    @GetMapping("/platform-access/me")
    public List<PlatformAccessService.ProviderView> mine() {
        return platforms.forEmployee(currentSession.require().employeeId());
    }

    @Operation(summary = "Visão da organização por fornecedor, entre os ativos (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @GetMapping("/platform-access")
    public List<PlatformAccessService.ProviderTotals> overview() {
        return platforms.overview();
    }
}
