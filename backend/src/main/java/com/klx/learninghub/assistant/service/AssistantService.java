package com.klx.learninghub.assistant.service;

import com.klx.learninghub.analytics.service.KpiService;
import com.klx.learninghub.assistant.service.IntentRouter.Intent;
import com.klx.learninghub.catalog.domain.Course;
import com.klx.learninghub.catalog.service.CatalogService;
import com.klx.learninghub.catalog.service.CatalogService.Suggestion;
import com.klx.learninghub.catalog.service.CatalogService.SuggestionTerm;
import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.core.service.ConfigService;
import com.klx.learninghub.ifcam.service.IfcamSyncService;
import com.klx.learninghub.learningpath.service.LearningPathService;
import com.klx.learninghub.people.service.EmployeeAccess;
import com.klx.learninghub.people.service.HrDirectoryFacts;
import com.klx.learninghub.people.service.IdentityResolver;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.AssignmentType;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.service.AssignmentService;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import com.klx.learninghub.training.service.compliance.ComplianceRules.Params;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Assistente de aprendizagem (AT12) e perceções executivas (AT13). Princípios:
 * <ol>
 *   <li>O escopo decide ANTES de qualquer modelo: os dados vêm dos serviços que já aplicam {@code EmployeeAccess}/role; nada fora do escopo é lido.</li>
 *   <li>A resposta oficial é determinística (mesmos serviços dos painéis): números, pessoas e estados nunca dependem de um modelo.</li>
 *   <li>A pergunta e o texto dos dados são só texto: escolhem uma intenção fechada ou são mostrados como dado; nunca executados.</li>
 *   <li>Dado em falta é dito como "indisponível"; nunca se preenche.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class AssistantService {

    public record Answer(String intent, boolean refused, String answer, Map<String, Object> facts, List<String> unavailable, List<String> warnings,
                         String scope, LocalDate referenceDate, Narrator.Explanation explanation, List<String> sources,
                         List<AssistantGuidance.Action> prioritizedActions, List<String> suggestedFollowUps, String intentSource) {
    }

    /** Como a intenção foi decidida: pelo significado da pergunta (MODEL) ou, sem modelo, pelas palavras-chave (KEYWORD_FALLBACK). */
    public static final String MODEL = "MODEL";
    public static final String KEYWORD_FALLBACK = "KEYWORD_FALLBACK";

    public record Insight(String code, String title, String text, Map<String, Object> evidence, String suggestedAction, Map<String, Object> course) {
    }

    public record Insights(LocalDate referenceDate, String scope, List<Insight> insights, List<String> warnings, Narrator.Explanation explanation,
                           List<AssistantGuidance.Action> prioritizedActions, List<String> suggestedFollowUps) {
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+'-]+@[\\w.-]+\\.[a-z]{2,}", Pattern.CASE_INSENSITIVE);
    /** Uma palavra seguida de um número ("colaborado 2301", "id: 30", "#2301"): a palavra só conta se se parecer com uma referência a pessoa. */
    private static final Pattern WORD_NUMBER = Pattern.compile("([\\p{L}#]+)\\s*[-:#_]?\\s*(\\d{1,12})(?!\\d)");
    /** Um número de 3 a 7 dígitos sozinho: se for o id de alguém conhecido, é uma referência a essa pessoa, com ou sem palavra a explicá-lo. */
    private static final Pattern BARE_NUMBER = Pattern.compile("(?<![\\w.-])(\\d{3,7})(?![\\w.-])");
    private static final List<String> PERSON_WORDS = List.of("colaborador", "employee", "funcionario", "pessoa", "trabalhador");
    private static final Set<String> STOP = Set.of("quero", "curso", "cursos", "sobre", "para", "aprender", "sugira", "sugestao", "sugestoes", "sugerir", "catalogo", "course", "courses",
            "about", "learn", "suggest", "tenho", "alguma", "algum", "qual", "quais", "voce", "gostaria", "preciso", "algo", "tema", "area", "formacao", "uma", "de", "com", "que",
            "training", "mandatory", "obrigatoria", "annual", "anual", "basic", "introducao", "introduction", "level", "nivel", "todos", "with", "from", "that", "this");
    private static final int MAX_ITEMS = 25;

    private final ComplianceQueryService compliance;
    private final LearningPathService paths;
    private final AssignmentService assignments;
    private final CatalogService catalog;
    private final KpiService kpis;
    private final IfcamSyncService ifcam;
    private final EmployeeAccess access;
    private final HrDirectoryFacts hr;
    private final IdentityResolver identity;
    private final ConfigService config;
    private final AuditService audit;
    private final Narrator narrator;
    private final AssistantGuidance guidance;
    private final IntentClassifier classifier;
    private final AgentService agent;
    private final AiModels models;
    private final AssistantScope scopes;

    /** Estado de um pedido: avisos de conteúdo suspeito, fontes usadas e dados em falta. */
    private static final class Ctx {
        final List<String> warnings = new ArrayList<>();
        final List<String> unavailable = new ArrayList<>();
        final List<String> sources = new ArrayList<>();

        String c(String s, String where) {
            return s == null ? null : SafeText.cleanText(s, warnings, where);
        }
    }

    private record Built(String text, Map<String, Object> facts) {
    }

    // ================================================================ perguntas

    /** Sem transação à volta: a chamada ao modelo local demora segundos e não pode prender uma ligação à base de dados. */
    public Answer ask(Session s, String question) {
        if (question == null || question.isBlank()) {
            throw new ApiException.BadRequest("EMPTY_QUESTION", "A pergunta não pode estar vazia.");
        }
        if (question.length() > 500) {
            throw new ApiException.BadRequest("QUESTION_TOO_LONG", "A pergunta tem no máximo 500 caracteres.");
        }
        LocalDate ref = config.referenceDate();
        Ctx ctx = new Ctx();
        Answer a = answer(s, question, ref, ctx);
        // O trilho guarda a intenção e o desfecho, nunca o texto da pergunta (minimização de dados pessoais).
        audit.record("ASSISTANT_QUESTION", "assistant", a.intent(), null, null, Map.of("intent", a.intent(), "refused", a.refused(), "role", s.role().name(),
                "explanation", a.explanation().status(), "intentSource", a.intentSource() == null ? "NONE" : a.intentSource(), "questionLength", question.length()));
        return a;
    }

    private Answer answer(Session s, String question, LocalDate ref, Ctx ctx) {
        if (SafeText.suspicious(question)) {
            ctx.warnings.add("The question appeared to contain instructions and was treated as plain text: it only selects an intent and never changes rules or permissions.");
        }
        // 1) O que a pessoa quer, pelo SIGNIFICADO da pergunta (modelo local, sem dados). O modelo nunca decide permissões: só escolhe uma opção de uma
        //    lista fechada e diz se a pergunta é sobre outra pessoa. Sem modelo (ou com uma resposta inválida) recorre-se às palavras-chave, só como contingência.
        // Com um modelo EXTERNO nada pessoal sai: nomes, e-mails e ids da pergunta viram aliases para o classificador, o narrador e o agente (mesmo mapa no pedido).
        Pseudonyms ps = new Pseudonyms(models.external());
        String modelQuestion = models.external() ? ps.mask(question, scopes.people(scopes.of(s))) : question;
        var classified = classifier.classify(modelQuestion);
        // 2) Pessoas citadas: a política de acesso decide antes de qualquer leitura de dados. Um número solto só conta como pessoa se o modelo não o
        //    afastar (por exemplo "Office 365"); sem modelo conta sempre, porque na dúvida recusa-se.
        PersonRefs refs = personRefs(s, question, classified.isEmpty() || classified.get().otherPerson());
        if (refs.denied) {
            return refusal("NOT_AUTHORIZED_PERSON", "Não posso fornecer informação sobre colaboradores fora do seu escopo. "
                    + "Posso responder sobre si" + (s.role() == AppRole.EMPLOYEE ? "." : " e sobre os seus subordinados diretos."), s, ref, ctx.warnings, null);
        }
        Long target = refs.viewableOther;
        Intent chosen;
        String source;
        if (classified.isPresent()) {
            var c = classified.get();
            chosen = c.intent();
            source = MODEL;
            if (target != null && (chosen == Intent.PENDING_MANDATORY || chosen == Intent.NEXT_DEADLINE || chosen == Intent.MY_COMPLIANCE)) {
                chosen = Intent.PERSON_COMPLIANCE;   // só há um detalhe por pessoa: a conformidade
            }
            // A pergunta é sobre alguém que não se conseguiu identificar com segurança: nunca se responde com os dados de quem pergunta, nem se confirma nada.
            // «otherPerson» só protege as intenções PESSOAIS: as de equipa, BU, KPIs e o agente nunca leem outra pessoa fora do escopo (a ferramenta nega em código),
            // e um modelo pequeno marca «subordinados diretos» como outra pessoa de forma instável.
            if (((c.otherPerson() && isPersonal(chosen)) || chosen == Intent.PERSON_COMPLIANCE) && target == null) {
                return refusal("NOT_AUTHORIZED_PERSON", "Não posso fornecer informação sobre colaboradores fora do seu escopo. "
                        + "Posso responder sobre si" + (s.role() == AppRole.EMPLOYEE ? "." : " e sobre os seus subordinados diretos."), s, ref, ctx.warnings, source);
            }
        } else {
            chosen = IntentRouter.requested(question, target != null);
            source = KEYWORD_FALLBACK;
        }
        Intent requested = IntentRouter.forRole(s.role(), chosen);
        if (!IntentRouter.allowed(s.role(), requested)) {
            return refusal("OUT_OF_SCOPE", "Essa pergunta está fora do que o seu perfil (" + s.role() + ") pode consultar. " + help(s.role()), s, ref, ctx.warnings, source);
        }
        // Pergunta aberta (o modelo diz OPEN) ou que nenhuma regra percebe: modo agente com ferramentas de leitura, se houver modelo. Nunca para perguntas objetivas.
        if ((requested == Intent.OPEN || (requested == Intent.UNKNOWN && target == null)) && agent.enabled()) {
            return openQuestion(s, question, ps, modelQuestion, ref, ctx, source);
        }
        if (requested == Intent.OPEN) {
            requested = Intent.UNKNOWN;
        }
        if (requested == Intent.UNKNOWN) {
            return new Answer("UNKNOWN", false, "Não percebi a pergunta. " + help(s.role()), Map.of(), List.of(), List.of(), scope(s), ref,
                    new Narrator.Explanation(null, narrator.enabled() ? "SKIPPED" : "DISABLED"), List.of(), List.of(), guidance.starters(s.role()), source);
        }
        QuestionSlots slots = QuestionSlots.parse(question);   // quantos / liste N / só em atraso: por regras, validado, nunca pelo modelo
        Built b = switch (requested) {
            case PENDING_MANDATORY, NEXT_DEADLINE, MY_COMPLIANCE -> own(s, s.employeeId(), requested, ctx, true, slots);
            case PERSON_COMPLIANCE -> own(s, target, Intent.MY_COMPLIANCE, ctx, false, QuestionSlots.NONE);
            case MY_RECOMMENDATIONS -> recommendations(s, ctx);
            case TEAM_AT_RISK -> team(s, EmployeeStatus.AT_RISK, ctx, slots);
            case TEAM_NON_COMPLIANT -> team(s, EmployeeStatus.NON_COMPLIANT, ctx, slots);
            case TEAM_COMPLIANCE -> teamCompliance(s, ctx);
            case BU_COMPLIANCE -> buCompliance(question, ctx);
            case OVERDUE_TRAINING -> overdue(ctx, slots);
            case IFCAM_CHANGES -> ifcamChanges(ctx);
            case KPIS -> kpiSummary(s, ctx);
            case COURSE_SUGGESTION -> suggestions(s, question, ctx);
            default -> throw new IllegalStateException();
        };
        // Próximos passos: sempre do escopo da sessão (nunca de "target"), calculados no Java e iguais com ou sem modelo.
        List<AssistantGuidance.Action> actions = guidance.actions(s, ctx.warnings);
        Map<String, Object> forModel = new LinkedHashMap<>(b.facts());
        forModel.put("prioritizedActions", actions.stream().map(AssistantGuidance.Action::toMap).toList());
        Map<String, Object> modelFacts = cleanForModel(stripPersonal(forModel, models.external()), ctx);
        modelFacts.put("dadosIndisponiveis", List.copyOf(ctx.unavailable));   // o modelo só pode dizer "indisponível" se o sistema o marcou
        Narrator.Explanation explanation = restore(narrator.explain(modelQuestion, modelFacts), ps);
        return new Answer(requested == Intent.MY_COMPLIANCE && target != null ? Intent.PERSON_COMPLIANCE.name() : requested.name(), false, b.text(), b.facts(),
                ctx.unavailable, ctx.warnings, scope(s), ref, explanation, ctx.sources, actions, guidance.followUps(s.role(), requested, b.facts(), ctx.unavailable), source);
    }

    private static boolean isPersonal(Intent i) {
        return i == Intent.PENDING_MANDATORY || i == Intent.NEXT_DEADLINE || i == Intent.MY_COMPLIANCE || i == Intent.MY_RECOMMENDATIONS || i == Intent.COURSE_SUGGESTION
                || i == Intent.PERSON_COMPLIANCE;
    }

    private Answer openQuestion(Session s, String question, Pseudonyms ps, String modelQuestion, LocalDate ref, Ctx ctx, String source) {
        var r = agent.answer(s, question, ps, modelQuestion);
        ctx.warnings.addAll(r.warnings());
        if ("OK".equals(r.status())) {
            ctx.warnings.add("Resposta gerada por IA a partir de consultas de leitura ao seu escopo; confira os factos consultados.");
            return new Answer("OPEN_AGENT", false, r.text(), Map.of("consultas", r.data()), List.of(), ctx.warnings, scope(s), ref,
                    new Narrator.Explanation(null, "AGENT"), r.tools(), List.of(), guidance.starters(s.role()), source);
        }
        boolean consulted = !r.tools().isEmpty() && !"UNAVAILABLE".equals(r.status());
        if (!consulted) {
            // o agente não chegou a consultar nada (ou não está de pé): é exatamente o "não percebi" de sempre
            return new Answer("UNKNOWN", false, "Não percebi a pergunta. " + help(s.role()), Map.of(), List.of(), ctx.warnings, scope(s), ref,
                    new Narrator.Explanation(null, "SKIPPED"), List.of(), List.of(), guidance.starters(s.role()), source);
        }
        return new Answer("OPEN_AGENT", false, "Consultei os seus dados mas não consegui validar uma resposta gerada automaticamente. Estes são os factos consultados.",
                Map.of("consultas", r.data()), List.of(), ctx.warnings, scope(s), ref, new Narrator.Explanation(null, "AGENT_" + r.status()), r.tools(), List.of(),
                guidance.starters(s.role()), source);
    }

    // ================================================================ intenções

    private Built own(Session s, Long employeeId, Intent intent, Ctx ctx, boolean self, QuestionSlots sl) {
        var d = compliance.employee(s, employeeId);   // aplica EmployeeAccess: nunca devolve alguém fora do escopo
        ctx.sources.add(self ? "GET /api/compliance/me" : "GET /api/compliance/employees/{id}");
        String who = self ? "You" : ctx.c(d.fullName(), "fullName") == null ? "The person" : ctx.c(d.fullName(), "fullName");
        Params params = guidance.params();
        Set<String> renewals = guidance.pendingRenewals(s, employeeId);   // renovações à espera de validação: a anterior continua em vigor
        List<Obligation> pending = d.obligations().stream().filter(AssistantGuidance::isPending).toList();
        List<Obligation> view = pending.stream().filter(o -> sl.accepts(o.compliance())).toList();   // "só os em atraso"
        int shown = sl.limitOr(MAX_ITEMS);
        List<Map<String, Object>> items = sl.count() ? List.of() : view.stream().limit(shown).map(o -> item(o, params, renewals, ctx)).toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("employeeId", d.employeeId());
        facts.put("status", label(d.status()));
        facts.put("referenceDate", d.referenceDate());
        var why = AssistantGuidance.statusReason(d.status(), d.obligations(), d.eligibility(), params);   // causa do estado (FD 3.4/3.6)
        facts.put("statusReasonCode", why.code());
        facts.put("statusReason", why.text());
        long overdue = pending.stream().filter(o -> o.compliance() == ComplianceStatus.NON_COMPLIANT).count();
        long atRisk = pending.stream().filter(o -> o.compliance() == ComplianceStatus.AT_RISK).count();
        switch (intent) {
            case PENDING_MANDATORY -> {
                facts.put("pendingCount", pending.size());
                facts.put("overdueCount", overdue);
                facts.put("atRiskCount", atRisk);
                facts.put("filter", sl.filter().name());
                facts.put("matchingCount", view.size());
                if (!sl.count()) {
                    facts.put("pending", items);
                }
                if (pending.isEmpty()) {
                    return new Built(who + (self ? " have" : " has") + " no pending mandatory training on the reference date " + fmt(d.referenceDate()) + ".", facts);
                }
                String what = switch (sl.filter()) {
                    case ALL -> "pending requirements";
                    case OVERDUE -> "overdue requirements";
                    case AT_RISK -> "at-risk requirements";
                };
                if (view.isEmpty()) {
                    return new Built(who + (self ? " have no " : " has no ") + what + " (" + pending.size() + " pending in total).", facts);
                }
                String split = sl.filter() == QuestionSlots.Filter.ALL ? " (" + overdue + " overdue, " + atRisk + " at risk)" : "";
                if (sl.count()) {
                    return new Built(who + (self ? " have " : " has ") + view.size() + " " + what + split + ".", facts);
                }
                StringBuilder t = new StringBuilder(who + (self ? " have " : " has ") + view.size() + " " + what + split + (view.size() > items.size() ? "; showing " + items.size() + ": " : ": "));
                t.append(String.join("; ", items.stream().map(i -> i.get("title") + " (due " + (i.get("targetDate") == null ? "unavailable" : fmt((LocalDate) i.get("targetDate"))) + ")").toList())).append('.');
                items.stream().filter(i -> i.get("targetDate") == null).forEach(i -> ctx.unavailable.add("targetDate:" + i.get("title")));
                return new Built(t.toString(), facts);
            }
            case NEXT_DEADLINE -> {
                var next = pending.stream().filter(o -> o.targetDate() != null && !o.targetDate().isBefore(d.referenceDate()))
                        .min(Comparator.comparing(Obligation::targetDate).thenComparing(Obligation::title)).orElse(null);
                facts.put("overdueCount", overdue);
                if (next == null) {
                    ctx.unavailable.add("nextDeadline");
                    facts.put("nextDeadline", null);
                    return new Built("Next deadline: unavailable, there are no pending obligations with a future deadline."
                            + (overdue > 0 ? " " + overdue + " obligation(s) are already overdue." : ""), facts);
                }
                facts.put("nextDeadline", item(next, params, renewals, ctx));
                return new Built("O próximo prazo é " + fmt(next.targetDate()) + ", para «" + ctx.c(next.title(), "title") + "» (" + next.daysToTarget() + " dia(s))."
                        + (overdue > 0 ? " Além disso, há " + overdue + " em atraso." : ""), facts);
            }
            default -> {
                long ok = d.obligations().stream().filter(o -> o.compliance() == ComplianceStatus.COMPLIANT).count();
                facts.put("obligations", d.obligations().size());
                facts.put("compliant", ok);
                facts.put("atRisk", atRisk);
                facts.put("nonCompliant", overdue);
                // o que explica o estado: só as obrigações em atraso ou em risco, cada uma com a sua causa
                facts.put("attention", pending.stream().filter(o -> o.compliance() != ComplianceStatus.COMPLIANT).limit(MAX_ITEMS)
                        .map(o -> item(o, params, renewals, ctx)).toList());
                if (d.status() == EmployeeStatus.UNRESOLVED || d.status() == EmployeeStatus.NOT_APPLICABLE) {
                    ctx.unavailable.add("complianceRate");
                    facts.put("note", d.eligibility());
                    return new Built("Compliance status: " + label(d.status()) + ". Rate unavailable: " + d.eligibility(), facts);
                }
                return new Built(who + (self ? " está" : " está") + " " + label(d.status()) + ": " + d.obligations().size() + " obrigação(ões), " + ok
                        + " conforme(s), " + atRisk + " em risco, " + overdue + " em atraso.", facts);
            }
        }
    }

    private Built recommendations(Session s, Ctx ctx) {
        ctx.sources.add("GET /api/assignments/me");
        var recs = assignments.forEmployee(s, s.employeeId(), AssignmentType.RECOMMENDATION);
        List<Map<String, Object>> items = recs.stream().limit(MAX_ITEMS).map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("courseId", r.courseId());
            m.put("title", ctx.c(r.courseTitle(), "title"));
            m.put("assignedDate", r.assignedDate());
            m.put("accepted", r.acceptedAt() != null);
            return m;
        }).toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("recommendations", items);
        facts.put("count", recs.size());
        facts.put("complianceNote", COMPLIANCE_NOTE);
        if (recs.isEmpty()) {
            ctx.unavailable.add("recommendations");
            return new Built("You have no course recommendations at the moment. Recommendations do not affect compliance.", facts);
        }
        return new Built("Tem " + recs.size() + " recomendação(ões): " + String.join("; ", items.stream().map(i -> i.get("title") + (Boolean.TRUE.equals(i.get("accepted")) ? " (aceite)" : "")).toList())
                + ". Recommendations do not affect compliance.", facts);
    }

    private Built team(Session s, EmployeeStatus status, Ctx ctx, QuestionSlots sl) {
        ctx.sources.add("GET /api/compliance/employees?status=" + status.name());
        var lines = compliance.lines(s, status, null, null);
        List<Map<String, Object>> items = sl.count() ? List.of() : lines.stream().limit(sl.limitOr(MAX_ITEMS)).map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("employeeId", l.employeeId());
            m.put("fullName", ctx.c(l.fullName(), "fullName"));
            m.put("nextDeadline", l.nextDeadline());
            m.put("atRisk", l.atRisk());
            m.put("nonCompliant", l.nonCompliant());
            var why = AssistantGuidance.lineReason(l);
            m.put("reasonCode", why.code());
            m.put("reason", why.text());
            return m;
        }).toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("status", label(status));
        facts.put("statusReason", AssistantGuidance.statusDefinition(status, guidance.params()));
        facts.put("count", lines.size());
        facts.put("people", items);
        String name = status == EmployeeStatus.AT_RISK ? "At Risk" : "Non-Compliant";
        if (lines.isEmpty()) {
            return new Built("Nenhum subordinado direto está " + name + " na data de referência.", facts);
        }
        if (sl.count()) {
            return new Built(lines.size() + " direct report(s) " + name + ".", facts);
        }
        return new Built(lines.size() + " direct report(s) " + name + (lines.size() > items.size() ? "; showing " + items.size() : "") + ": " + String.join("; ", items.stream().map(i -> i.get("fullName") + (i.get("nextDeadline") == null ? "" : " (próximo prazo " + fmt((LocalDate) i.get("nextDeadline")) + ")")).toList()) + ".", facts);
    }

    private Built teamCompliance(Session s, Ctx ctx) {
        ctx.sources.add("GET /api/compliance/team");
        var t = compliance.team(s);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("directReports", t.directReports());
        facts.put("compliant", t.employees().compliant());
        facts.put("atRisk", t.employees().atRisk());
        facts.put("nonCompliant", t.employees().nonCompliant());
        facts.put("unresolved", t.employees().unresolved());
        facts.put("notApplicable", t.employees().notApplicable());
        facts.put("employeeRate", rate(t.rates().employee()));
        facts.put("obligationRate", rate(t.rates().obligation()));
        facts.put("trainingRate", rate(t.rates().training()));
        facts.put("rateReason", AssistantGuidance.rateBasis(guidance.params()));
        facts.put("unresolvedReason", "Unresolved: the primary business unit is missing or unsupported; eligibility is not established and Unresolved is never an exemption.");
        return new Built("A equipa tem " + t.directReports() + " subordinados diretos: " + t.employees().compliant() + " Compliant, " + t.employees().atRisk() + " At Risk, "
                + t.employees().nonCompliant() + " Non-Compliant. Taxa por pessoa: " + t.rates().employee().display() + " (" + t.rates().employee().numerator() + "/" + t.rates().employee().denominator()
                + "); por obrigação: " + t.rates().obligation().display() + "; por formação: " + t.rates().training().display() + ".", facts);
    }

    private Built buCompliance(String question, Ctx ctx) {
        ctx.sources.add("GET /api/compliance/summary");
        String q = IntentRouter.normalize(question);
        String bu = hr.businessUnits().keySet().stream().filter(c -> Pattern.compile("\\b" + Pattern.quote(c.toLowerCase()) + "\\b").matcher(q).find()).findFirst().orElse(null);
        var sum = compliance.company(null, null);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("referenceDate", sum.referenceDate());
        if (bu != null) {
            var r = sum.byBusinessUnit().get(bu);
            if (r == null) {
                ctx.unavailable.add("businessUnit:" + bu);
                facts.put("reason", "Sem pessoas ativas nesta BU na data de referência: não há denominador, por isso a taxa não existe.");
                return new Built("Conformidade da BU " + bu + ": unavailable (no active people in that business unit).", facts);
            }
            facts.put("businessUnit", bu);
            facts.put("employeeRate", rate(r.employee()));
            facts.put("obligationRate", rate(r.obligation()));
            facts.put("trainingRate", rate(r.training()));
            facts.put("rateReason", AssistantGuidance.rateBasis(guidance.params()));
            return new Built("BU " + bu + ": taxa por pessoa " + r.employee().display() + " (" + r.employee().numerator() + "/" + r.employee().denominator() + "); por obrigação "
                    + r.obligation().display() + " (" + r.obligation().numerator() + "/" + r.obligation().denominator() + ").", facts);
        }
        List<Map<String, Object>> list = new ArrayList<>();
        sum.byBusinessUnit().forEach((k, r) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("businessUnit", k);
            m.put("employeeRate", rate(r.employee()));
            m.put("obligationRate", rate(r.obligation()));
            list.add(m);
        });
        facts.put("company", Map.of("employeeRate", rate(sum.rates().employee()), "obligationRate", rate(sum.rates().obligation())));
        facts.put("businessUnits", list);
        facts.put("rateReason", AssistantGuidance.rateBasis(guidance.params()));
        if (sum.byBusinessUnit().containsKey("Unknown")) {
            facts.put("unknownBuReason", "People without a primary business unit (or with an unsupported one) appear under “Unknown” and are Unresolved: eligibility is not established and Unresolved is never an exemption.");
        }
        return new Built("Empresa: taxa por pessoa " + sum.rates().employee().display() + " (" + sum.rates().employee().numerator() + "/" + sum.rates().employee().denominator() + "). "
                + "Por BU (pessoa): " + String.join("; ", sum.byBusinessUnit().entrySet().stream().map(e -> e.getKey() + " " + e.getValue().employee().display()).toList()) + ".", facts);
    }

    private Built overdue(Ctx ctx, QuestionSlots sl) {
        ctx.sources.add("GET /api/compliance/trainings");
        var all = compliance.trainings(1000).stream().filter(c -> c.overdue() > 0).sorted(Comparator.comparingLong(ComplianceQueryService.CourseLine::overdue).reversed()
                .thenComparing(ComplianceQueryService.CourseLine::courseId)).toList();
        long total = all.stream().mapToLong(ComplianceQueryService.CourseLine::overdue).sum();
        List<Map<String, Object>> items = sl.count() ? List.of() : all.stream().limit(sl.limitOr(10)).map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("courseId", c.courseId());
            m.put("title", ctx.c(c.title(), "title"));
            m.put("overdue", c.overdue());
            m.put("atRisk", c.atRisk());
            return m;
        }).toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("overdueObligations", total);
        facts.put("coursesWithOverdue", all.size());
        facts.put("topCourses", items);
        facts.put("overdueReason", "Em atraso = prazo anterior à data de referência e formação ainda não concluída; «vence hoje» não é atraso e uma conclusão prevalece sobre o atraso.");
        if (all.isEmpty()) {
            return new Built("Não há formações em atraso na data de referência.", facts);
        }
        if (sl.count()) {
            return new Built("Há " + total + " obrigações de formação em atraso, em " + all.size() + " curso(s).", facts);
        }
        return new Built("Há " + total + " obrigações de formação em atraso, em " + all.size() + " curso(s). Mais atrasados: "
                + String.join("; ", items.stream().map(i -> i.get("title") + " (" + i.get("overdue") + ")").toList()) + ".", facts);
    }

    @SuppressWarnings("unchecked")
    private Built ifcamChanges(Ctx ctx) {
        ctx.sources.add("GET /api/ifcam/runs");
        var runs = ifcam.runs();
        Map<String, Object> facts = new LinkedHashMap<>();
        if (runs.isEmpty()) {
            ctx.unavailable.add("ifcamRun");
            return new Built("IFCAM changes: unavailable, the directory has not been synchronised yet.", facts);
        }
        var run = ifcam.run(runs.get(0).runId());
        Map<String, Object> counts = (Map<String, Object>) run.summary().get("counts");
        Map<String, Object> exc = (Map<String, Object>) run.summary().get("exceptionsByCode");
        facts.put("runId", run.runId());
        facts.put("referenceDate", run.referenceDate());
        facts.put("counts", counts);
        facts.put("exceptionsByCode", exc);
        return new Built("Última sincronização IFCAM (execução " + run.runId() + ", referência " + fmt(run.referenceDate()) + "): " + counts.get("added") + " adicionados, "
                + counts.get("removed") + " removidos, " + counts.get("modifiedRows") + " linhas modificadas, " + counts.get("quarantined") + " em quarentena e "
                + counts.get("exceptions") + " exceções" + (exc == null || exc.isEmpty() ? "." : " (" + String.join(", ", exc.entrySet().stream().map(e -> e.getKey() + " " + e.getValue()).toList()) + ")."), facts);
    }

    private Built kpiSummary(Session s, Ctx ctx) {
        ctx.sources.add("GET /api/kpis");
        var k = kpis.compute(s, new KpiService.Filter(null, null, null, null, null));
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("scope", k.scope());
        facts.put("from", k.from());
        facts.put("to", k.to());
        facts.put("activePeople", k.activePeople());
        facts.put("trainingRequests", k.trainingRequests());
        facts.put("approvedRequests", k.approvedRequests());
        facts.put("implementedTrainings", k.implementedTrainings());
        facts.put("implementationRate", k.implementationRate().display());
        facts.put("totalTrainingHours", k.totalTrainingHours().total());
        facts.put("averageTrainingHours", k.averageTrainingHours().display());
        facts.put("distinctCourses", k.distinctCourses());
        facts.put("individualParticipations", k.individualParticipations());
        facts.put("employeeComplianceRate", rate(k.compliance().rates().employee()));
        facts.put("rateReason", AssistantGuidance.rateBasis(guidance.params()));
        if (k.coverage().stream().anyMatch(c -> !c.coversInterval())) {
            facts.put("coverageNote", "The extracts do not cover the whole interval: totals reflect the recorded activity, with no extrapolation.");
        }
        return new Built("Entre " + fmt(k.from()) + " e " + fmt(k.to()) + " (" + k.scope() + "): " + k.trainingRequests() + " pedidos, " + k.approvedRequests() + " aprovados, "
                + k.implementedTrainings() + " implementados (taxa " + k.implementationRate().display() + "); " + k.totalTrainingHours().total().toPlainString() + " h observadas, média "
                + k.averageTrainingHours().display() + " h por pessoa; " + k.distinctCourses() + " cursos distintos e " + k.individualParticipations() + " participações; "
                + "conformidade por pessoa " + k.compliance().rates().employee().display() + "." + (facts.containsKey("coverageNote") ? " " + facts.get("coverageNote") : ""), facts);
    }

    /**
     * Sugestões do catálogo (AT10), ancoradas em evidência: só cursos ATIVOS com fornecedor e URL registados, ordenados por relevância para os termos
     * da pergunta e, em segundo lugar, para os temas das obrigações pendentes e dos learning paths do próprio utilizador. Cada curso diz porque foi escolhido,
     * quanto custa (gratuitos destacados) e que nada disto altera a conformidade. Sem correspondência válida, é "indisponível": nunca se inventa.
     */
    private Built suggestions(Session s, String question, Ctx ctx) {
        ctx.sources.add("GET /api/catalog/courses");
        List<String> terms = themes(question);
        List<SuggestionTerm> asked = terms.stream().map(t -> new SuggestionTerm(t, QUESTION_WEIGHT, "QUESTION")).toList();
        var own = compliance.employee(s, s.employeeId());   // só o próprio perfil: nunca dados de outra pessoa
        Set<String> ownCourses = new HashSet<>();
        List<SuggestionTerm> profile = new ArrayList<>();
        own.obligations().stream().filter(o -> o.courseId() != null).forEach(o -> ownCourses.add(o.courseId()));
        own.obligations().stream().filter(AssistantGuidance::isPending).filter(o -> o.title() != null && !SafeText.suspicious(o.title()))
                .sorted(Comparator.comparing((Obligation o) -> o.targetDate() == null ? LocalDate.MAX : o.targetDate()).thenComparing(Obligation::title)).limit(4)
                .forEach(o -> themes(o.title()).stream().limit(3).forEach(t -> profile.add(new SuggestionTerm(t, 1, "obrigação pendente «" + o.title() + "»"))));
        try {
            paths.forEmployee(s, s.employeeId()).stream().filter(p -> p.pathName() != null && !SafeText.suspicious(p.pathName())).limit(2)
                    .forEach(p -> themes(p.pathName()).stream().limit(2).forEach(t -> profile.add(new SuggestionTerm(t, 1, "learning path «" + p.pathName() + "»"))));
        } catch (RuntimeException e) {
            // o perfil de aprendizagem é um reforço opcional: sem ele, a pergunta continua a bastar
        }
        Map<String, Suggestion> byProfile = new LinkedHashMap<>();
        catalog.suggest(profile, 100).forEach(sg -> byProfile.put(sg.course().getCourseId(), sg));
        List<Suggestion> ranked;
        if (!asked.isEmpty()) {
            // a pergunta manda: um curso só entra se bater num termo dela; o perfil só desempata
            ranked = catalog.suggest(asked, 100).stream().sorted(Comparator
                    .comparingInt((Suggestion sg) -> -(sg.score() * 10 + (byProfile.containsKey(sg.course().getCourseId()) ? byProfile.get(sg.course().getCourseId()).score() : 0)))
                    .thenComparing((Suggestion sg) -> !CatalogService.isFree(sg.course())).thenComparing(sg -> sg.course().getTitle()).thenComparing(sg -> sg.course().getCourseId()))
                    .limit(5).toList();
        } else {
            ranked = byProfile.values().stream().limit(5).toList();
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("basis", asked.isEmpty() ? (ranked.isEmpty() ? "NONE" : "PROFILE") : "QUESTION");
        facts.put("terms", terms);
        facts.put("courses", ranked.stream().map(sg -> suggestionFact(sg, byProfile.get(sg.course().getCourseId()), ownCourses, ctx)).toList());
        facts.put("complianceNote", COMPLIANCE_NOTE);
        if (ranked.isEmpty()) {
            ctx.unavailable.add("catalogMatch");
            return new Built(terms.isEmpty() ? "Enter a topic (for example “Java courses”) so I can search the catalogue."
                    : "No active courses in the catalogue match that topic. I do not invent suggestions outside the catalogue.", facts);
        }
        return new Built((asked.isEmpty() ? "Based on your pending requirements, from the active catalogue: " : "From the active catalogue: ")
                + String.join("; ", ranked.stream().map(sg -> ctx.c(sg.course().getTitle(), "title") + " (" + sg.course().getProvider() + ", " + costText(sg.course()) + ", "
                + sg.course().getExternalUrl() + ")").toList()) + ". " + COMPLIANCE_NOTE, facts);
    }

    private static final int QUESTION_WEIGHT = 3;
    static final String COMPLIANCE_NOTE = "Recommendations and voluntary enrolments do not affect the compliance calculation.";

    private static String costText(Course c) {
        return CatalogService.isFree(c) ? "free" : "cost " + c.getCostEur().toPlainString() + " EUR";
    }

    /** Temas de um texto: palavras com 4+ letras, sem palavras vazias, sem repetições, na ordem em que aparecem. */
    private static List<String> themes(String text) {
        if (text == null) {
            return List.of();
        }
        return java.util.Arrays.stream(IntentRouter.normalize(text).split("[^a-z0-9#+.]+")).filter(t -> t.length() >= 4 && !STOP.contains(t)).distinct().toList();
    }

    private Map<String, Object> suggestionFact(Suggestion sg, Suggestion profileMatch, Set<String> ownCourses, Ctx ctx) {
        Course c = sg.course();
        Map<String, Object> m = courseFact(c, ctx);
        boolean free = CatalogService.isFree(c);
        m.put("free", free);
        m.put("costNote", free ? "Free" : "Cost " + c.getCostEur().toPlainString() + " EUR");
        m.put("enrolment", free ? "Voluntary enrolment, without approval." : "Requires an approval request.");
        List<String> matched = new ArrayList<>();
        List<String> why = new ArrayList<>();
        // a razão diz de onde veio cada termo: da pergunta, ou do perfil (obrigação pendente / learning path) que só reforça o ranking
        List<CatalogService.Match> all = new ArrayList<>(sg.matches());
        if (profileMatch != null && profileMatch != sg) {
            all.addAll(profileMatch.matches());
        }
        for (var match : all) {
            matched.add(match.term().text());
            String origin = match.term().origin();
            why.add("QUESTION".equals(origin)
                    ? "Matches the term “" + match.term().text() + "” from the question (" + fields(match.fields()) + ")."
                    : "Related to your profile: " + (SafeText.suspicious(origin) ? SafeText.PLACEHOLDER : origin) + " (termo «" + match.term().text() + "», " + fields(match.fields()) + ").");
        }
        boolean obligation = ownCourses.contains(c.getCourseId());
        if (obligation) {
            why.add("Este curso já é uma obrigação sua: concluí-lo regulariza essa obrigação.");
        }
        m.put("matchScore", sg.score());
        m.put("matchedTerms", matched.stream().distinct().toList());
        m.put("matchReason", String.join(" ", why.stream().limit(3).toList()));
        m.put("alreadyObligation", obligation);
        return m;
    }

    private static String fields(List<String> fields) {
        return String.join(", ", fields.stream().map(f -> switch (f) {
            case "title" -> "no título";
            case "category" -> "na categoria";
            case "description" -> "na descrição";
            default -> "no catálogo";
        }).toList());
    }

    // ================================================================ perceções executivas (AT13)

    public Insights insights(Session s) {
        Ctx ctx = new Ctx();
        var k = kpis.compute(s, new KpiService.Filter(null, null, null, null, null));
        List<Insight> out = new ArrayList<>();
        Map<String, Object> impl = new LinkedHashMap<>();
        impl.put("trainingRequests", k.trainingRequests());
        impl.put("approvedRequests", k.approvedRequests());
        impl.put("implementedTrainings", k.implementedTrainings());
        impl.put("implementationRate", k.implementationRate().display());
        out.add(new Insight("IMPLEMENTATION", "Implementação dos pedidos aprovados",
                k.approvedRequests() == 0 ? "No approved requests in the interval: implementation rate unavailable (N/A)."
                        : k.implementedTrainings() + " de " + k.approvedRequests() + " pedidos aprovados têm atividade ligada (taxa " + k.implementationRate().display() + ").",
                impl, k.approvedRequests() > k.implementedTrainings() ? "Pedir evidência de atividade dos aprovados ainda sem implementação." : null, null));

        var rates = k.compliance().rates();
        Map<String, Object> comp = new LinkedHashMap<>();
        comp.put("employeeRate", rate(rates.employee()));
        comp.put("obligationRate", rate(rates.obligation()));
        comp.put("nonCompliantPeople", k.compliance().employees().nonCompliant());
        comp.put("atRiskPeople", k.compliance().employees().atRisk());
        comp.put("rateReason", AssistantGuidance.rateBasis(guidance.params()));
        String compText = "Conformidade por pessoa " + rates.employee().display() + " (" + rates.employee().numerator() + "/" + rates.employee().denominator() + "); "
                + k.compliance().employees().nonCompliant() + " pessoas Non-Compliant e " + k.compliance().employees().atRisk() + " At Risk.";
        if (s.role() == AppRole.TRAINING) {
            var worst = k.compliance().byBusinessUnit().entrySet().stream().filter(e -> e.getValue().employee().denominator() > 0)
                    .min(Comparator.comparingDouble((Map.Entry<String, ComplianceQueryService.RatesView> e) -> e.getValue().employee().percent()).thenComparing(Map.Entry::getKey)).orElse(null);
            if (worst != null) {
                comp.put("lowestBusinessUnit", worst.getKey());
                comp.put("lowestBusinessUnitRate", rate(worst.getValue().employee()));
                compText += " A BU com a taxa por pessoa mais baixa é " + worst.getKey() + " (" + worst.getValue().employee().display() + ").";
            }
        }
        out.add(new Insight("COMPLIANCE", "Conformidade", compText, comp,
                s.role() == AppRole.MANAGER ? "Enviar lembretes (POST /api/assignments/reminders) aos subordinados At Risk e Non-Compliant." : "Priorizar as BU e os cursos com mais atrasos.", null));

        if (s.role() == AppRole.TRAINING) {
            compliance.trainings(1000).stream().filter(c -> c.overdue() > 0).max(Comparator.comparingLong(ComplianceQueryService.CourseLine::overdue).thenComparing(ComplianceQueryService.CourseLine::courseId, Comparator.reverseOrder()))
                    .ifPresent(c -> {
                        Map<String, Object> ev = new LinkedHashMap<>();
                        ev.put("courseId", c.courseId());
                        ev.put("overdue", c.overdue());
                        ev.put("atRisk", c.atRisk());
                        Course course = catalog.get(c.courseId());
                        out.add(new Insight("TOP_OVERDUE_COURSE", "Curso com mais atrasos", "«" + ctx.c(c.title(), "title") + "» tem " + c.overdue() + " obrigações em atraso e " + c.atRisk() + " em risco.",
                                ev, "Enviar lembretes e confirmar o prazo; o curso está no catálogo e a ligação é a registada.", courseFact(course, ctx)));
                    });
        } else {
            var dl = compliance.teamDeadlines(s, 30);
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("overdueObligations", dl.overdue().size());
            ev.put("upcomingObligations", dl.upcoming().size());
            ev.put("windowDays", dl.windowDays());
            ev.put("reason", "Deadlines falling between the reference date and " + dl.windowDays() + " days later, inclusive; completed obligations do not count and earlier deadlines are overdue.");
            out.add(new Insight("TEAM_DEADLINES", "Prazos da equipa", dl.overdue().size() + " obrigações em atraso e " + dl.upcoming().size() + " a vencer nos próximos " + dl.windowDays() + " dias.", ev,
                    "Acompanhar primeiro quem tem prazos a vencer.", null));
        }
        Map<String, Object> hrs = new LinkedHashMap<>();
        hrs.put("totalTrainingHours", k.totalTrainingHours().total());
        hrs.put("averageTrainingHours", k.averageTrainingHours().display());
        hrs.put("distinctCourses", k.distinctCourses());
        hrs.put("individualParticipations", k.individualParticipations());
        out.add(new Insight("LEARNING_ACTIVITY", "Atividade de aprendizagem", k.totalTrainingHours().total().toPlainString() + " h observadas, " + k.individualParticipations()
                + " participations in " + k.distinctCourses() + " distinct courses; average " + k.averageTrainingHours().display() + " h per person (including employees with no recorded activity).", hrs, null, null));
        for (var c : k.coverage()) {
            if (!c.coversInterval()) {
                Map<String, Object> ev = new LinkedHashMap<>();
                ev.put("provider", c.provider());
                ev.put("firstActivity", c.firstActivity());
                ev.put("lastActivity", c.lastActivity());
                out.add(new Insight("COVERAGE_" + c.provider(), "Cobertura limitada: " + c.provider(),
                        "The " + c.provider() + " records run from " + fmt(c.firstActivity()) + " to " + fmt(c.lastActivity()) + ": year-over-year comparisons cannot be inferred.", ev, null, null));
            }
        }
        List<AssistantGuidance.Action> actions = guidance.actions(s, ctx.warnings);
        Map<String, Object> narr = new LinkedHashMap<>();
        out.forEach(i -> narr.put(i.code(), i.evidence()));
        narr.put("prioritizedActions", actions.stream().map(AssistantGuidance.Action::toMap).toList());
        Map<String, Object> modelFacts = cleanForModel(stripPersonal(narr, models.external()), ctx);
        return new Insights(k.to(), k.scope(), out, ctx.warnings, narrator.explain("Explica estes indicadores e as ações prioritárias.", modelFacts), actions,
                guidance.followUps(s.role(), null, Map.of(), List.of()));
    }

    // ================================================================ apoio

    private record PersonRefs(boolean denied, Long viewableOther) {
    }

    /** Pessoas citadas por email, id ou nome. Qualquer uma fora do escopo (ou inexistente) = recusa, sem confirmar se existe. */
    /** "#", "id" ou uma palavra a uma ou duas letras de distância de colaborador/employee/pessoa (um erro de escrita não pode abrir uma porta). */
    static boolean looksLikePersonWord(String word) {
        if (word.equals("#") || word.equals("id") || word.startsWith("#")) {
            return true;
        }
        for (String kw : PERSON_WORDS) {
            if (distance(word, kw) <= (kw.length() >= 9 ? 2 : 1)) {
                return true;
            }
        }
        return false;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int[] cur = new int[b.length() + 1];
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            prev = cur;
        }
        return prev[b.length()];
    }

    private PersonRefs personRefs(Session s, String question, boolean bareNumbersCount) {
        Set<Long> ids = new HashSet<>();
        boolean unresolved = false;
        Matcher m = EMAIL.matcher(question);
        while (m.find()) {
            var r = identity.resolve(m.group());
            if (r.employeeId() != null && r.status() == IdentityResolver.Status.FOUND) {
                ids.add(r.employeeId());
            } else {
                unresolved = true;
            }
        }
        var people = hr.all();
        Set<Long> known = new HashSet<>();
        people.forEach(p -> known.add(p.employeeId()));
        String normalized = IntentRouter.normalize(question);
        // (a) número logo a seguir a algo que se pareça com "colaborador/employee/pessoa/id", mesmo com erros de escrita
        Matcher wn = WORD_NUMBER.matcher(normalized);
        while (wn.find()) {
            if (looksLikePersonWord(wn.group(1))) {
                long id = Long.parseLong(wn.group(2));
                if (known.contains(id)) {
                    ids.add(id);
                } else {
                    unresolved = true;
                }
            }
        }
        // (b) qualquer número que seja o id de alguém conhecido, sem depender de palavra nenhuma
        Matcher bare = BARE_NUMBER.matcher(normalized);
        while (bareNumbersCount && bare.find()) {
            long id = Long.parseLong(bare.group(1));
            if (known.contains(id)) {
                ids.add(id);
            }
        }
        String nq = " " + IntentRouter.normalize(question) + " ";
        for (var p : people) {
            String n = IntentRouter.normalize(p.fullName());
            if (n.contains(" ") && nq.contains(" " + n + " ")) {
                ids.add(p.employeeId());
            }
        }
        ids.remove(s.employeeId());
        if (ids.isEmpty() && !unresolved) {
            return new PersonRefs(false, null);
        }
        if (unresolved && s.role() != AppRole.TRAINING) {
            return new PersonRefs(true, null);
        }
        Long viewable = null;
        for (Long id : ids) {
            if (!access.canView(s, id)) {
                return new PersonRefs(true, null);
            }
            if (viewable == null || id < viewable) {
                viewable = id;
            }
        }
        return new PersonRefs(false, viewable);
    }

    private Answer refusal(String code, String text, Session s, LocalDate ref, List<String> warnings, String source) {
        return new Answer(code, true, text, Map.of(), List.of(), warnings, scope(s), ref, new Narrator.Explanation(null, "SKIPPED"), List.of(), List.of(),
                guidance.starters(s.role()), source);
    }

    private static String help(AppRole role) {
        return switch (role) {
            case EMPLOYEE -> "Posso responder sobre as suas formações obrigatórias pendentes, o próximo prazo, a sua conformidade e as suas recomendações, e sugerir cursos do catálogo.";
            case MANAGER -> "Posso responder sobre a sua conformidade e a dos seus subordinados diretos (em risco, não conformes, conformidade da equipa), os KPIs da equipa e sugerir cursos do catálogo.";
            default -> "Posso responder sobre a conformidade por BU, as formações em atraso, as alterações e exceções do IFCAM, os KPIs e sugerir cursos do catálogo.";
        };
    }

    private static String scope(Session s) {
        return switch (s.role()) {
            case EMPLOYEE -> "SELF";
            case MANAGER -> "TEAM";
            default -> "COMPANY";
        };
    }

    private static Map<String, Object> item(Obligation o, Params params, Set<String> renewals, Ctx ctx) {
        return AssistantGuidance.obligationFact(o, params, renewals, ctx.warnings);
    }

    private Map<String, Object> courseFact(Course c, Ctx ctx) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("courseId", c.getCourseId());
        m.put("title", ctx.c(c.getTitle(), "title"));
        m.put("provider", c.getProvider().name());
        m.put("category", ctx.c(c.getCategory(), "category"));
        m.put("durationHours", c.getDurationHours());
        m.put("costEur", c.getCostEur());
        m.put("free", CatalogService.isFree(c));
        m.put("externalUrl", c.getExternalUrl());   // só o URL registado no catálogo; nunca um inventado
        if (c.getExternalUrl() == null) {
            ctx.unavailable.add("externalUrl:" + c.getCourseId());
        }
        return m;
    }

    private static Map<String, Object> rate(ComplianceQueryService.RateView r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("numerator", r.numerator());
        m.put("denominator", r.denominator());
        m.put("display", r.display());
        return m;
    }

    /** Texto dos dados é só dado: o que parece instrução é neutralizado também na cópia que vai ao modelo (o aviso fica registado). */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> cleanForModel(Map<String, Object> facts, Ctx ctx) {
        var cleaned = SafeText.clean(facts);
        cleaned.warnings().stream().filter(w -> !ctx.warnings.contains(w)).forEach(ctx.warnings::add);
        return (Map<String, Object>) cleaned.value();
    }

    /** Ao modelo só vão factos do escopo, sem nomes nem emails (o texto oficial com nomes nunca passa por ele). */
    @SuppressWarnings("unchecked")
    static Map<String, Object> stripPersonal(Map<String, Object> facts) {
        return stripPersonal(facts, false);
    }

    /** {@code external}: o modelo está fora da máquina, por isso também se tiram os ids de pessoas (só aliases e indicadores saem). */
    @SuppressWarnings("unchecked")
    static Map<String, Object> stripPersonal(Map<String, Object> facts, boolean external) {
        Map<String, Object> out = new LinkedHashMap<>();
        facts.forEach((k, v) -> {
            if (k.equals("fullName") || k.equals("email") || k.equals("name") || (external && k.equals("employeeId"))) {
                return;
            }
            if (k.equals("daysToTarget")) {
                // Um número negativo é fácil de ler ao contrário: ao modelo diz-se a situação por extenso.
                if (v instanceof Number n) {
                    long d = n.longValue();
                    out.put("situacaoDoPrazo", d < 0 ? "EM ATRASO há " + (-d) + " dia(s)" : d == 0 ? "vence HOJE" : "faltam " + d + " dia(s)");
                }
                return;
            }
            out.put(k, strip(v, external));
        });
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Object strip(Object v, boolean external) {
        if (v instanceof Map<?, ?> m) {
            return stripPersonal((Map<String, Object>) m, external);
        }
        if (v instanceof List<?> l) {
            return l.stream().map(i -> strip(i, external)).toList();
        }
        return v;
    }

    /** A explicação do modelo externo pode citar aliases: voltam a nomes; um alias que o sistema nunca emitiu é uma explicação inventada. */
    private static Narrator.Explanation restore(Narrator.Explanation e, Pseudonyms ps) {
        if (e.text() == null || !ps.external()) {
            return e;
        }
        return ps.hasUnknownAlias(e.text()) ? new Narrator.Explanation(null, "REJECTED_UNGROUNDED") : new Narrator.Explanation(ps.unmask(e.text()), e.status());
    }

    private static String label(EmployeeStatus s) {
        return switch (s) {
            case COMPLIANT -> "Compliant";
            case AT_RISK -> "At Risk";
            case NON_COMPLIANT -> "Non-Compliant";
            case UNRESOLVED -> "Unresolved";
            case NOT_APPLICABLE -> "Not Applicable";
        };
    }

    private static String fmt(LocalDate d) {
        return d == null ? "unavailable" : DATE.format(d);
    }
}
