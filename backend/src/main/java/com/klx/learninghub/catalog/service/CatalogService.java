package com.klx.learninghub.catalog.service;

import com.klx.learninghub.catalog.domain.Course;
import com.klx.learninghub.catalog.repository.CourseRepository;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.CurrentSession;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.shared.domain.Provider;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Catálogo de formações (AT10). Cria-se, edita-se, pesquisa-se e desativa-se, nunca se apaga: o histórico fica visível.
 * Um curso ativo exige fornecedor e URL. Desativar bloqueia NOVAS inscrições e atribuições (via {@link #requireActive}),
 * mas não toca em nada que já exista: as obrigações pendentes mantêm prazos, impacto na conformidade e histórico.
 */
@Service
@RequiredArgsConstructor
public class CatalogService {

    /** Campos editáveis de um curso. {@code provider}/{@code providerContentId} só contam na criação. */
    public record CourseInput(Provider provider, String providerContentId, String title, String description,
                              String category, BigDecimal durationHours, BigDecimal costEur, String externalUrl) {
    }

    public record SearchCriteria(String q, Provider provider, String category, Boolean active, Boolean shortCourse, java.util.List<String> courseIds) {
        public SearchCriteria(String q, Provider provider, String category, Boolean active) {
            this(q, provider, category, active, null, null);
        }
    }

    private static final int MAX_PAGE_SIZE = 100;
    private static final long COURSE_ID_LOCK = 7001L;

    private final CourseRepository courses;
    private final com.klx.learninghub.catalog.repository.PiforCourseMappingRepository piforMappings;
    private final AuditService audit;
    private final CurrentSession currentSession;
    private final EntityManager em;
    private final com.klx.learninghub.core.service.ConfigService config;

    @Transactional(readOnly = true)
    public Page<Course> search(SearchCriteria c, int page, int size) {
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by("title").ascending().and(Sort.by("courseId")));
        Long limit = c.shortCourse() == null ? null : (long) config.getInt(com.klx.learninghub.core.service.ConfigKey.SHORT_COURSE_MAX_HOURS);
        return courses.findAll((root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (c.q() != null && !c.q().isBlank()) {
                String like = "%" + c.q().trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("title")), like, '\\'),
                        cb.like(cb.lower(cb.coalesce(root.<String>get("description"), "")), like, '\\'),
                        cb.like(cb.lower(cb.coalesce(root.<String>get("category"), "")), like, '\\'),
                        cb.like(cb.lower(root.get("providerContentId")), like, '\\')));
            }
            if (c.provider() != null) {
                p.add(cb.equal(root.get("provider"), c.provider()));
            }
            if (c.category() != null && !c.category().isBlank()) {
                p.add(cb.equal(cb.lower(root.get("category")), c.category().trim().toLowerCase(Locale.ROOT)));
            }
            if (c.active() != null) {
                p.add(cb.equal(root.get("active"), c.active()));
            }
            if (limit != null) {
                var duration = root.<BigDecimal>get("durationHours");
                var threshold = BigDecimal.valueOf(limit);
                p.add(c.shortCourse() ? cb.or(cb.isNull(duration), cb.lessThanOrEqualTo(duration, threshold))
                        : cb.greaterThan(duration, threshold));
            }
            if (c.courseIds() != null) {
                p.add(c.courseIds().isEmpty() ? cb.disjunction() : root.get("courseId").in(c.courseIds()));
            }
            return cb.and(p.toArray(Predicate[]::new));
        }, pageable);
    }

    @Transactional(readOnly = true)
    public java.util.Map<String, String> externalLinks(java.util.List<String> courseIds) {
        java.util.Map<String, String> links = new java.util.LinkedHashMap<>();
        for (Course course : courses.findAllById(courseIds)) {
            if (course.getExternalUrl() != null) links.put(course.getCourseId(), course.getExternalUrl());
        }
        return links;
    }

    /** Termo de pesquisa com peso e origem (pergunta, obrigação, percurso) para explicar porque um curso foi sugerido. */
    public record SuggestionTerm(String text, int weight, String origin) {
    }

    /** Curso sugerido: {@code score} soma peso do termo × peso do campo; {@code matches} diz que termos bateram e onde. */
    public record Suggestion(Course course, int score, List<Match> matches) {
    }

    public record Match(SuggestionTerm term, List<String> fields) {
    }

    private static final int TITLE_WEIGHT = 3;
    private static final int CATEGORY_WEIGHT = 2;
    private static final int DESCRIPTION_WEIGHT = 1;
    private static final int SUGGESTION_CANDIDATES_PER_TERM = 50;

    /**
     * Sugestões ancoradas em evidência (AT10): só cursos ATIVOS com fornecedor e URL registados, ordenados por relevância
     * (título &gt; categoria &gt; descrição, vezes o peso do termo), depois gratuitos primeiro, depois título e id: sempre o mesmo resultado
     * para a mesma entrada. Um curso sem nenhum termo a bater nunca aparece, por isso nada é inventado.
     */
    @Transactional(readOnly = true)
    public List<Suggestion> suggest(List<SuggestionTerm> terms, int limit) {
        Map<String, Course> byId = new LinkedHashMap<>();
        Map<String, List<Match>> matches = new LinkedHashMap<>();
        Map<String, Integer> scores = new HashMap<>();
        for (SuggestionTerm t : terms) {
            if (t.text() == null || t.text().isBlank()) {
                continue;
            }
            String needle = t.text().trim().toLowerCase(Locale.ROOT);
            for (Course c : search(new SearchCriteria(needle, null, null, true), 0, SUGGESTION_CANDIDATES_PER_TERM).getContent()) {
                if (!c.isActive() || c.getProvider() == null || c.getExternalUrl() == null || c.getExternalUrl().isBlank()) {
                    continue;
                }
                List<String> fields = new ArrayList<>();
                int fieldScore = 0;
                if (contains(c.getTitle(), needle)) {
                    fields.add("title");
                    fieldScore += TITLE_WEIGHT;
                }
                if (contains(c.getCategory(), needle)) {
                    fields.add("category");
                    fieldScore += CATEGORY_WEIGHT;
                }
                if (contains(c.getDescription(), needle)) {
                    fields.add("description");
                    fieldScore += DESCRIPTION_WEIGHT;
                }
                if (fields.isEmpty()) {
                    fields.add("catalog");   // bateu só no id do conteúdo do fornecedor
                    fieldScore = 1;
                }
                byId.putIfAbsent(c.getCourseId(), c);
                matches.computeIfAbsent(c.getCourseId(), k -> new ArrayList<>()).add(new Match(t, fields));
                scores.merge(c.getCourseId(), Math.max(t.weight(), 1) * fieldScore, Integer::sum);
            }
        }
        return byId.values().stream()
                .map(c -> new Suggestion(c, scores.get(c.getCourseId()), List.copyOf(matches.get(c.getCourseId()))))
                .sorted(java.util.Comparator.comparingInt(Suggestion::score).reversed()
                        .thenComparing((Suggestion s) -> !isFree(s.course()))
                        .thenComparing(s -> s.course().getTitle())
                        .thenComparing(s -> s.course().getCourseId()))
                .limit(Math.max(limit, 0))
                .toList();
    }

    /** Gratuito = custo registado igual a zero (é o que permite a inscrição voluntária sem aprovação). */
    public static boolean isFree(Course c) {
        return c.getCostEur() == null || c.getCostEur().signum() == 0;
    }

    private static boolean contains(String field, String needle) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(needle);
    }

    @Transactional(readOnly = true)
    public Course get(String courseId) {
        return courses.findById(courseId).orElseThrow(() -> new ApiException.NotFound("Course not found: " + courseId));
    }

    @Transactional(readOnly = true)
    public List<String> categories() {
        return courses.findDistinctCategories();
    }

    /** Mapa providerContentId → courseId de um fornecedor (para as importações). */
    @Transactional(readOnly = true)
    public Map<String, String> courseIdsByContentId(Provider provider) {
        Map<String, String> map = new HashMap<>();
        courses.findContentIds(provider).forEach(r -> map.put((String) r[0], (String) r[1]));
        return map;
    }

    public record PiforMapping(String piforCode, String courseId, int initialDeadlineDays) {
    }

    public record CourseFact(String courseId, String title, java.math.BigDecimal durationHours, java.math.BigDecimal costEur, boolean active) {
    }

    /** Mapeamento código PIFOR → curso e prazo inicial (sintético, FD 3.9). */
    @Transactional(readOnly = true)
    public Map<String, PiforMapping> piforMappings() {
        Map<String, PiforMapping> map = new HashMap<>();
        piforMappings.findAll().forEach(m -> map.put(m.getPiforCode(), new PiforMapping(m.getPiforCode(), m.getCourse().getCourseId(), m.getInitialDeadlineDays())));
        return map;
    }

    @Transactional(readOnly = true)
    public Map<String, CourseFact> courseFacts() {
        Map<String, CourseFact> map = new HashMap<>();
        courses.findAll().forEach(c -> map.put(c.getCourseId(), new CourseFact(c.getCourseId(), c.getTitle(), c.getDurationHours(), c.getCostEur(), c.isActive())));
        return map;
    }

    /** Guarda de novas inscrições/atribuições (Fases 4-5): um curso desativado não aceita novas. */
    @Transactional(readOnly = true)
    public Course requireActive(String courseId) {
        Course c = get(courseId);
        if (!c.isActive()) {
            throw new ApiException.BusinessRule("COURSE_INACTIVE",
                    "Course '" + c.getTitle() + "' is inactive and cannot receive new enrolments or assignments.");
        }
        return c;
    }

    /** Como {@link #requireActive} mas devolve um facto simples, para os outros módulos. */
    @Transactional(readOnly = true)
    public CourseFact requireActiveFact(String courseId) {
        Course c = requireActive(courseId);
        return new CourseFact(c.getCourseId(), c.getTitle(), c.getDurationHours(), c.getCostEur(), c.isActive());
    }

    @Transactional
    public Course create(CourseInput in) {
        List<String> errors = validate(in, true, true);
        if (in.provider() == null) {
            errors.add("Provider is required.");
        }
        failIfAny(errors);
        em.createNativeQuery("select pg_advisory_xact_lock(" + COURSE_ID_LOCK + ")").getSingleResult();   // ids sequenciais sem corrida
        int next = ((Number) em.createNativeQuery(
                "select coalesce(max(cast(substring(course_id from 2) as integer)), 0) + 1 from course where course_id ~ '^C[0-9]+$'")
                .getSingleResult()).intValue();
        Course c = new Course();
        c.setCourseId("C%05d".formatted(next));
        c.setProvider(in.provider());
        c.setProviderContentId(blankToNull(in.providerContentId()) != null ? in.providerContentId().trim() : "LOCAL-" + c.getCourseId());
        if (courses.findByProviderAndProviderContentId(c.getProvider(), c.getProviderContentId()).isPresent()) {
            throw new ApiException.BusinessRule("COURSE_DUPLICATE",
                    "A course from " + c.getProvider() + " already exists with content ID '" + c.getProviderContentId() + "'.");
        }
        apply(c, in);
        c.setActive(true);
        c.setUrlProvenance("Entered by Training in the application");
        c = courses.save(c);
        audit.record("COURSE_CREATED", "course", c.getCourseId(), null, snapshot(c), null);
        return c;
    }

    @Transactional
    public Course update(String courseId, CourseInput in) {
        Course c = get(courseId);
        failIfAny(validate(in, c.isActive(), false));
        Map<String, Object> before = snapshot(c);
        apply(c, in);
        Map<String, Object> after = snapshot(c);
        if (!Objects.equals(before, after)) {
            c = courses.save(c);
            audit.record("COURSE_UPDATED", "course", courseId, diff(before, after, true), diff(before, after, false), null);
        }
        return c;
    }

    /** Desativa (idempotente). Não toca em atribuições, pedidos nem atividade existentes. */
    @Transactional
    public Course deactivate(String courseId) {
        Course c = get(courseId);
        if (c.isActive()) {
            c.setActive(false);
            c.setDeactivatedAt(Instant.now());
            c.setDeactivatedBy(currentSession.get().map(Session::employeeId).orElse(null));
            c = courses.save(c);
            audit.record("COURSE_DEACTIVATED", "course", courseId, Map.of("active", true), Map.of("active", false), null);
        }
        return c;
    }

    @Transactional
    public Course reactivate(String courseId) {
        Course c = get(courseId);
        if (!c.isActive()) {
            if (blankToNull(c.getExternalUrl()) == null) {
                throw new ApiException.BusinessRule("COURSE_URL_REQUIRED", "An active course requires an external URL.");
            }
            c.setActive(true);
            c.setDeactivatedAt(null);
            c.setDeactivatedBy(null);
            c = courses.save(c);
            audit.record("COURSE_REACTIVATED", "course", courseId, Map.of("active", false), Map.of("active", true), null);
        }
        return c;
    }

    // ---- validação e auxiliares ----

    private static List<String> validate(CourseInput in, boolean requireUrl, boolean creating) {
        List<String> errors = new ArrayList<>();
        if (blankToNull(in.title()) == null) {
            errors.add("Title is required.");
        } else if (in.title().trim().length() > 300) {
            errors.add("Title must contain up to 300 characters.");
        }
        if (in.durationHours() != null && in.durationHours().signum() < 0) {
            errors.add("Duration must be zero or greater.");
        }
        if (in.costEur() != null && in.costEur().signum() < 0) {
            errors.add("Cost must be zero or greater.");
        }
        String url = blankToNull(in.externalUrl());
        if (url == null) {
            if (requireUrl) {
                errors.add("An external URL is required for active courses.");
            }
        } else if (!isHttpUrl(url)) {
            errors.add("Enter a valid HTTP or HTTPS URL.");
        }
        return errors;
    }

    private static void failIfAny(List<String> errors) {
        if (!errors.isEmpty()) {
            throw new ApiException.BadRequest("VALIDATION_ERROR", String.join("; ", errors));
        }
    }

    private static boolean isHttpUrl(String s) {
        try {
            URI u = URI.create(s);
            return u.getHost() != null && ("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void apply(Course c, CourseInput in) {
        c.setTitle(in.title().trim());
        c.setDescription(blankToNull(in.description()));
        c.setCategory(blankToNull(in.category()));
        c.setDurationHours(in.durationHours());
        c.setCostEur(in.costEur() == null ? BigDecimal.ZERO : in.costEur());
        String url = blankToNull(in.externalUrl());
        if (!Objects.equals(url, c.getExternalUrl())) {
            c.setUrlProvenance("Edited by Training in the application");
        }
        c.setExternalUrl(url);
    }

    private static Map<String, Object> snapshot(Course c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", c.getTitle());
        m.put("description", c.getDescription());
        m.put("category", c.getCategory());
        m.put("durationHours", c.getDurationHours() == null ? null : c.getDurationHours().stripTrailingZeros().toPlainString());
        m.put("costEur", c.getCostEur() == null ? null : c.getCostEur().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
        m.put("externalUrl", c.getExternalUrl());
        m.put("provider", c.getProvider().name());
        return m;
    }

    private static Map<String, Object> diff(Map<String, Object> before, Map<String, Object> after, boolean old) {
        Map<String, Object> out = new LinkedHashMap<>();
        after.forEach((k, v) -> {
            if (!Objects.equals(before.get(k), v)) {
                out.put(k, old ? before.get(k) : v);
            }
        });
        return out;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
