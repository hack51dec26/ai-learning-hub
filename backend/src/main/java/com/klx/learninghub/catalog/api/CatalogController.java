package com.klx.learninghub.catalog.api;

import com.klx.learninghub.catalog.domain.Course;
import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.catalog.service.CatalogService.CourseInput;
import com.klx.learninghub.core.api.PageResponse;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.RequireRole;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.shared.domain.Provider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Catálogo (AT10)")
@RestController
@RequestMapping("/api/catalog")
@RequiredArgsConstructor
public class CatalogController {

    private final CatalogService service;
    private final CurrentSession currentSession;

    public record CourseResponse(String courseId, Provider provider, String providerContentId, String title,
                                 String description, String category, BigDecimal durationHours, BigDecimal costEur,
                                 boolean active, String externalUrl, String urlProvenance, Instant deactivatedAt) {
        static CourseResponse from(Course c) {
            return new CourseResponse(c.getCourseId(), c.getProvider(), c.getProviderContentId(), c.getTitle(),
                    c.getDescription(), c.getCategory(), c.getDurationHours(), c.getCostEur(), c.isActive(),
                    c.getExternalUrl(), c.getUrlProvenance(), c.getDeactivatedAt());
        }
    }

    public record CourseRequest(Provider provider, String providerContentId, String title, String description,
                                String category, BigDecimal durationHours, BigDecimal costEur, String externalUrl) {
        CourseInput toInput() {
            return new CourseInput(provider, providerContentId, title, description, category, durationHours, costEur, externalUrl);
        }
    }

    @Operation(summary = "Pesquisa e filtra o catálogo. Só TRAINING vê cursos desativados (os restantes veem apenas os ativos)")
    @GetMapping("/courses")
    public PageResponse<CourseResponse> search(@RequestParam(required = false) String q,
                                               @RequestParam(required = false) Provider provider,
                                               @RequestParam(required = false) String category,
                                               @RequestParam(required = false) Boolean active,
                                               @RequestParam(required = false) Boolean shortCourse,
                                               @RequestParam(required = false) java.util.List<String> courseIds,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        boolean training = currentSession.require().role() == AppRole.TRAINING;
        Boolean effectiveActive = training ? active : Boolean.TRUE;
        return PageResponse.from(service.search(new CatalogService.SearchCriteria(q, provider, category, effectiveActive, shortCourse, courseIds), page, size)
                .map(CourseResponse::from));
    }

    @Operation(summary = "Categorias existentes (para o filtro)")
    @GetMapping("/categories")
    public List<String> categories() {
        return service.categories();
    }

    @Operation(summary = "Detalhe de um curso (um curso desativado só é visível para TRAINING)")
    @GetMapping("/courses/{courseId}")
    public CourseResponse get(@PathVariable String courseId) {
        Course c = service.get(courseId);
        if (!c.isActive() && currentSession.require().role() != AppRole.TRAINING) {
            throw new com.klx.learninghub.core.error.ApiException.NotFound("Curso inexistente: " + courseId);
        }
        return CourseResponse.from(c);
    }

    @Operation(summary = "Cria um curso (TRAINING). Obrigatórios: título, fornecedor e URL")
    @RequireRole(AppRole.TRAINING)
    @PostMapping("/courses")
    @ResponseStatus(HttpStatus.CREATED)
    public CourseResponse create(@RequestBody CourseRequest request) {
        return CourseResponse.from(service.create(request.toInput()));
    }

    @Operation(summary = "Edita um curso (TRAINING). Fornecedor e identificador do conteúdo não mudam")
    @RequireRole(AppRole.TRAINING)
    @PutMapping("/courses/{courseId}")
    public CourseResponse update(@PathVariable String courseId, @RequestBody CourseRequest request) {
        return CourseResponse.from(service.update(courseId, request.toInput()));
    }

    @Operation(summary = "Desativa (TRAINING). Bloqueia novas inscrições e atribuições; obrigações existentes mantêm-se")
    @RequireRole(AppRole.TRAINING)
    @PostMapping("/courses/{courseId}/deactivate")
    public CourseResponse deactivate(@PathVariable String courseId) {
        return CourseResponse.from(service.deactivate(courseId));
    }

    @Operation(summary = "Reativa (TRAINING)")
    @RequireRole(AppRole.TRAINING)
    @PostMapping("/courses/{courseId}/reactivate")
    public CourseResponse reactivate(@PathVariable String courseId) {
        return CourseResponse.from(service.reactivate(courseId));
    }
}
