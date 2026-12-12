package com.klx.learninghub.assistant.service;

import com.klx.learninghub.assistant.service.IntentRouter.Intent;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.ifcam.service.IfcamSyncService;
import com.klx.learninghub.learningpath.service.LearningPathService;
import com.klx.learninghub.people.service.HierarchyService;
import com.klx.learninghub.shared.domain.AppRole;
import com.klx.learninghub.training.domain.AssignmentType;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.domain.ValidationState;
import com.klx.learninghub.training.service.AssignmentService;
import com.klx.learninghub.training.service.CertificationService;
import com.klx.learninghub.training.service.RequestService;
import com.klx.learninghub.training.service.compliance.ComplianceEngine;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import com.klx.learninghub.training.service.compliance.ComplianceRules;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import com.klx.learninghub.training.service.compliance.ComplianceRules.Params;
import com.klx.learninghub.training.service.compliance.ComplianceRules.TrainingStatus;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Parte DETERMINÍSTICA do que torna a resposta do assistente útil: a causa de cada estado, as próximas ações por ordem de prioridade
 * e as perguntas de seguimento. Tudo sai dos mesmos serviços e das mesmas regras puras ({@link ComplianceRules}) dos painéis, sem
 * modelo: o {@link Narrator} só pode parafrasear o que está aqui. Cada leitura passa pelos serviços que já aplicam o escopo do role,
 * por isso nada fora dele chega a ser lido. Finance não usa o assistente e nunca tem ações.
 */
@Component
@RequiredArgsConstructor
public class AssistantGuidance {

    /** Uma ação priorizada. {@code evidence} só leva dados do escopo do utilizador; os nomes saem antes de chegar ao modelo. */
    public record Action(int priority, String code, String title, String reason, String suggestedStep, List<Map<String, Object>> evidence) {
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("priority", priority);
            m.put("code", code);
            m.put("title", title);
            m.put("reason", reason);
            m.put("suggestedStep", suggestedStep);
            m.put("evidence", evidence);
            return m;
        }
    }

    /** Porquê do estado: um código estável (para testes e UI) e a frase. */
    public record Reason(String code, String text) {
    }

    static final int MAX_ACTIONS = 3;
    static final int MAX_EVIDENCE = 5;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Set<String> IFCAM_ATTENTION = Set.of("UNKNOWN_BU", "MANAGER_UNAVAILABLE", "ABSENT_FROM_HR");
    private static final Pattern SAFE_CODE = Pattern.compile("[A-Za-z0-9_-]{1,20}");

    private final ComplianceEngine engine;
    private final ComplianceQueryService compliance;
    private final LearningPathService paths;
    private final AssignmentService assignments;
    private final RequestService requests;
    private final CertificationService certifications;
    private final IfcamSyncService ifcam;
    private final HierarchyService hierarchy;

    public Params params() {
        return engine.params();
    }

    // ================================================================ causa de cada estado (puro)

    public static boolean isPending(Obligation o) {
        return o.isCertification() ? o.compliance() != ComplianceStatus.COMPLIANT : o.trainingStatus() != TrainingStatus.COMPLETED;
    }

    /**
     * O motivo EXATO do estado de uma obrigação, com as mesmas regras do FD 3.4/3.6: conclusão prevalece sobre atraso, "vence hoje" não é atraso
     * mas já está At Risk, a janela de aviso é inclusiva e depende da duração do curso, e uma renovação pendente deixa a certificação anterior em vigor.
     *
     * @param renewalPending existe uma renovação desta certificação à espera de validação
     */
    public static Reason reason(Obligation o, Params p, boolean renewalPending) {
        if (o.isCertification()) {
            return certificationReason(o, p, renewalPending);
        }
        if (o.trainingStatus() == TrainingStatus.COMPLETED) {
            if (o.late() && o.targetDate() != null) {
                return new Reason("COMPLETED_AFTER_DEADLINE", "Concluída em " + fmt(o.completedOn()) + ", depois do prazo " + fmt(o.targetDate())
                        + ": a conclusão prevalece sobre o atraso e a obrigação está Compliant.");
            }
            return new Reason("COMPLETED", "Concluída em " + fmt(o.completedOn()) + ": a obrigação está Compliant.");
        }
        if (o.targetDate() == null) {
            return new Reason("NO_DEADLINE", "Sem prazo calculável: a obrigação é considerada Compliant até existir um prazo.");
        }
        long days = o.daysToTarget() == null ? 0 : o.daysToTarget();
        int window = ComplianceRules.windowDays(o.durationHours(), p);
        String kind = windowKind(o, p);
        if (days < 0) {
            return new Reason("OVERDUE", "O prazo " + fmt(o.targetDate()) + " passou há " + (-days) + " dia(s) e a formação não está concluída: Non-Compliant.");
        }
        if (days == 0) {
            return new Reason("DUE_TODAY", "Vence hoje (" + fmt(o.targetDate()) + "): ainda não está em atraso, mas está dentro da janela de aviso de " + window
                    + " dias (" + kind + ", limites inclusivos): At Risk.");
        }
        if (days <= window) {
            return new Reason("WITHIN_WARNING_WINDOW", "Faltam " + days + " dia(s) para o prazo " + fmt(o.targetDate()) + ", dentro da janela de aviso de " + window
                    + " dias (" + kind + ", limites inclusivos): At Risk.");
        }
        return new Reason("OUTSIDE_WARNING_WINDOW", "Faltam " + days + " dia(s) para o prazo " + fmt(o.targetDate()) + ", fora da janela de aviso de " + window
                + " dias (" + kind + "): Compliant até lá.");
    }

    private static Reason certificationReason(Obligation o, Params p, boolean renewalPending) {
        String renewal = renewalPending
                ? " Há uma renovação pendente de validação: esta certificação continua em vigor como obrigação até a renovação ser validada."
                : "";
        if (o.targetDate() == null) {
            return new Reason("CERT_NO_EXPIRY", "Certificação sem data de expiração: em vigor e Compliant.");
        }
        long days = o.daysToTarget() == null ? 0 : o.daysToTarget();
        int window = p.certificationWindowDays();
        if (days < 0) {
            return new Reason(renewalPending ? "CERT_EXPIRED_RENEWAL_PENDING" : "CERT_EXPIRED",
                    "Expirou em " + fmt(o.targetDate()) + " (há " + (-days) + " dia(s)): Non-Compliant." + (renewalPending ? renewal
                            : " Só uma renovação validada a substitui."));
        }
        if (days <= window) {
            String when = days == 0 ? "Expira hoje (" + fmt(o.targetDate()) + ")" : "Expira em " + days + " dia(s) (" + fmt(o.targetDate()) + ")";
            return new Reason(renewalPending ? "CERT_WITHIN_WINDOW_RENEWAL_PENDING" : "CERT_WITHIN_WINDOW",
                    when + ", dentro da janela de aviso de " + window + " dias (limites inclusivos): At Risk." + renewal);
        }
        return new Reason("CERT_OUTSIDE_WINDOW", "Expira em " + days + " dia(s) (" + fmt(o.targetDate()) + "), fora da janela de aviso de " + window + " dias: Compliant.");
    }

    private static String windowKind(Obligation o, Params p) {
        if (o.durationHours() == null) {
            return "janela curta, duração em falta";
        }
        return o.durationHours().compareTo(java.math.BigDecimal.valueOf(p.shortCourseMaxHours())) > 0
                ? "curso longo, mais de " + p.shortCourseMaxHours() + " h"
                : "curso curto, até " + p.shortCourseMaxHours() + " h";
    }

    /** Porquê da pessoa estar neste estado (FD 3.6): uma obrigação em atraso chega; Unresolved nunca é isenção. */
    public static Reason statusReason(EmployeeStatus status, List<Obligation> obligations, String eligibility, Params p) {
        long overdue = obligations.stream().filter(o -> o.compliance() == ComplianceStatus.NON_COMPLIANT).count();
        long atRisk = obligations.stream().filter(o -> o.compliance() == ComplianceStatus.AT_RISK).count();
        return switch (status) {
            case NON_COMPLIANT -> new Reason("ANY_OVERDUE", overdue + " obrigação(ões) em atraso: basta uma para a pessoa ficar Non-Compliant, mesmo que as restantes estejam em dia.");
            case UNRESOLVED -> new Reason("UNRESOLVED_BU_MISSING", "Estado Unresolved: a BU primária falta ou não é suportada, por isso a elegibilidade PIFOR não pode ser estabelecida"
                    + " (nunca é uma isenção). " + (eligibility == null ? "" : eligibility));
            case AT_RISK -> new Reason("NO_OVERDUE_BUT_WITHIN_WINDOW", atRisk + " obrigação(ões) dentro da janela de aviso (" + p.shortWindowDays() + " dias para cursos curtos, "
                    + p.longWindowDays() + " para longos, " + p.certificationWindowDays() + " para certificações) e nenhuma em atraso.");
            case COMPLIANT -> new Reason("ALL_ON_TRACK", "Todas as " + obligations.size() + " obrigação(ões) estão concluídas ou fora da janela de aviso.");
            case NOT_APPLICABLE -> new Reason("NO_OBLIGATIONS", "Sem obrigações aplicáveis na data de referência.");
        };
    }

    /** Definição do estado de um grupo de pessoas (equipa, lista): explica as taxas sem números novos além dos parâmetros. */
    public static String statusDefinition(EmployeeStatus status, Params p) {
        return switch (status) {
            case NON_COMPLIANT -> "Non-Compliant: pelo menos uma obrigação com prazo anterior à data de referência e ainda não concluída.";
            case AT_RISK -> "At Risk: nenhuma obrigação em atraso e pelo menos uma dentro da janela de aviso (" + p.shortWindowDays() + " dias para cursos curtos, "
                    + p.longWindowDays() + " para longos; limites inclusivos).";
            default -> status.name();
        };
    }

    /** Como as taxas tratam os At Risk (parâmetro AT05), para a taxa nunca ser lida ao contrário. */
    public static String rateBasis(Params p) {
        return "As taxas dividem as pessoas (ou obrigações) conformes pelas aplicáveis; At Risk "
                + (p.atRiskCountsAsCompliant() ? "conta como conforme" : "não conta como conforme") + " (parâmetro).";
    }

    /** Causa de uma pessoa numa lista de equipa. */
    public static Reason lineReason(ComplianceQueryService.EmployeeLine l) {
        return switch (l.status()) {
            case NON_COMPLIANT -> new Reason("ANY_OVERDUE", l.nonCompliant() + " obrigação(ões) em atraso e " + l.atRisk() + " At Risk.");
            case AT_RISK -> new Reason("NO_OVERDUE_BUT_WITHIN_WINDOW", l.atRisk() + " obrigação(ões) dentro da janela de aviso e nenhuma em atraso.");
            case UNRESOLVED -> new Reason("UNRESOLVED_BU_MISSING", "BU primária em falta ou não suportada: elegibilidade não estabelecida.");
            case COMPLIANT -> new Reason("ALL_ON_TRACK", "Todas as obrigações estão em dia.");
            case NOT_APPLICABLE -> new Reason("NO_OBLIGATIONS", "Sem obrigações aplicáveis.");
        };
    }

    /** Uma obrigação como facto, com a causa. Texto vindo dos dados passa por {@link SafeText}. */
    public static Map<String, Object> obligationFact(Obligation o, Params p, Set<String> renewalPending, List<String> warnings) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", SafeText.cleanText(o.title(), warnings, "title"));
        m.put(o.isCertification() ? "certificationId" : "courseId", o.isCertification() ? o.certificationId() : o.courseId());
        m.put("targetDate", o.targetDate());
        m.put("trainingStatus", o.trainingStatus() == null ? null : o.trainingStatus().name());
        m.put("compliance", o.compliance().name());
        m.put("daysToTarget", o.daysToTarget());
        Reason r = reason(o, p, o.isCertification() && renewalPending.contains(o.certificationId()));
        m.put("reasonCode", r.code());
        m.put("reason", r.text());
        return m;
    }

    /** Certificações do escopo que têm uma renovação PENDENTE de validação (a anterior continua em vigor). */
    public Set<String> pendingRenewals(Session s, Long employeeId) {
        Set<String> out = new HashSet<>();
        for (var c : certifications.forEmployee(s, employeeId)) {
            if (c.validationState() == ValidationState.PENDING && c.replacesCertificationId() != null) {
                out.add(c.replacesCertificationId());
            }
        }
        return out;
    }

    // ================================================================ próximos passos priorizados

    /** Máx. 3 ações, por ordem, calculadas só com dados do escopo do role. Vazio para quem não usa o assistente. */
    public List<Action> actions(Session s, List<String> warnings) {
        List<Action> raw = switch (s.role()) {
            case EMPLOYEE -> employeeActions(s, warnings);
            case MANAGER -> managerActions(s, warnings);
            case TRAINING -> trainingActions(s, warnings);
            default -> List.of();
        };
        List<Action> out = new ArrayList<>();
        for (Action a : raw) {
            if (out.size() < MAX_ACTIONS) {
                out.add(new Action(out.size() + 1, a.code(), a.title(), a.reason(), a.suggestedStep(), a.evidence()));
            }
        }
        return out;
    }

    private List<Action> employeeActions(Session s, List<String> w) {
        var d = compliance.employee(s, s.employeeId());
        Params p = params();
        Set<String> renewals = pendingRenewals(s, s.employeeId());
        Comparator<Obligation> byDate = Comparator.comparing((Obligation o) -> o.targetDate() == null ? LocalDate.MAX : o.targetDate()).thenComparing(Obligation::title);
        List<Obligation> pending = d.obligations().stream().filter(AssistantGuidance::isPending).toList();
        List<Obligation> overdue = pending.stream().filter(o -> o.compliance() == ComplianceStatus.NON_COMPLIANT).sorted(byDate).toList();
        List<Obligation> atRisk = pending.stream().filter(o -> o.compliance() == ComplianceStatus.AT_RISK).sorted(byDate).toList();
        List<Action> out = new ArrayList<>();
        if (!overdue.isEmpty()) {
            out.add(new Action(1, "OVERDUE_OBLIGATIONS", "Regularizar as obrigações em atraso",
                    overdue.size() + " obrigação(ões) Non-Compliant: é isto que mantém o seu estado em Non-Compliant.",
                    "Concluir as formações em atraso, começando pela de prazo mais antigo; concluir repõe o estado (a conclusão prevalece sobre o atraso).",
                    obligationEvidence(overdue, p, renewals, w)));
        }
        if (!atRisk.isEmpty()) {
            LocalDate first = atRisk.get(0).targetDate();
            out.add(new Action(2, "AT_RISK_OBLIGATIONS", "Concluir as obrigações At Risk antes do prazo",
                    atRisk.size() + " obrigação(ões) dentro da janela de aviso; a mais próxima vence em " + fmt(first) + ".",
                    "Concluir primeiro a de prazo mais próximo" + (first == null ? "." : " (" + fmt(first) + ")."),
                    obligationEvidence(atRisk, p, renewals, w)));
        }
        List<Map<String, Object>> modules = new ArrayList<>();
        for (var path : paths.forEmployee(s, s.employeeId())) {
            if (path.status() == LearningPathService.PathStatus.INVALID) {
                continue;
            }
            path.modules().stream().filter(m -> m.mandatory() && m.status() != LearningPathService.ModuleStatus.COMPLETED)
                    .forEach(m -> modules.add(Map.of("learningPath", SafeText.cleanText(path.pathName(), w, "pathName"), "courseId", m.courseId(),
                            "title", SafeText.cleanText(m.courseTitle(), w, "title"), "moduleStatus", m.status().name(), "sequence", m.sequence())));
        }
        if (!modules.isEmpty()) {
            out.add(new Action(3, "PATH_MANDATORY_MODULES", "Avançar nos módulos obrigatórios dos learning paths",
                    modules.size() + " módulo(s) obrigatório(s) por concluir. Os learning paths não alteram a conformidade.",
                    "Concluir os módulos pela ordem de sequência.", limit(modules)));
        } else {
            var recs = assignments.forEmployee(s, s.employeeId(), AssignmentType.RECOMMENDATION).stream().filter(r -> r.acceptedAt() == null).toList();
            if (!recs.isEmpty()) {
                List<Map<String, Object>> ev = recs.stream().map(r -> Map.<String, Object>of("courseId", r.courseId(), "title", SafeText.cleanText(r.courseTitle(), w, "title"),
                        "assignedDate", r.assignedDate())).toList();
                out.add(new Action(3, "PENDING_RECOMMENDATIONS", "Decidir sobre as recomendações pendentes",
                        recs.size() + " recomendação(ões) por aceitar. As recomendações e inscrições voluntárias não alteram o denominador da conformidade.",
                        "Aceitar as que lhe interessam (ou ignorar as restantes).", limit(ev)));
            }
        }
        return out;
    }

    private List<Map<String, Object>> obligationEvidence(List<Obligation> list, Params p, Set<String> renewals, List<String> w) {
        return list.stream().limit(MAX_EVIDENCE).map(o -> obligationFact(o, p, renewals, w)).toList();
    }

    private List<Action> managerActions(Session s, List<String> w) {
        Params p = params();
        Comparator<ComplianceQueryService.EmployeeLine> byUrgency = Comparator
                .comparing((ComplianceQueryService.EmployeeLine l) -> l.nextDeadline() == null ? LocalDate.MAX : l.nextDeadline())
                .thenComparing(ComplianceQueryService.EmployeeLine::fullName).thenComparing(ComplianceQueryService.EmployeeLine::employeeId);
        var nonCompliant = compliance.lines(s, EmployeeStatus.NON_COMPLIANT, null, null).stream()
                .sorted(Comparator.comparingLong(ComplianceQueryService.EmployeeLine::nonCompliant).reversed().thenComparing(byUrgency)).toList();
        var atRisk = compliance.lines(s, EmployeeStatus.AT_RISK, null, null).stream().sorted(byUrgency).toList();
        List<Action> out = new ArrayList<>();
        if (!nonCompliant.isEmpty()) {
            out.add(new Action(1, "TEAM_NON_COMPLIANT", "Acompanhar os subordinados Non-Compliant",
                    nonCompliant.size() + " subordinado(s) direto(s) com obrigações em atraso. " + statusDefinition(EmployeeStatus.NON_COMPLIANT, p),
                    "Falar primeiro com quem tem mais obrigações em atraso e enviar um lembrete (POST /api/assignments/reminders).",
                    personEvidence(nonCompliant, false, w)));
        }
        if (!atRisk.isEmpty()) {
            out.add(new Action(2, "TEAM_AT_RISK", "Antecipar os subordinados At Risk mais urgentes",
                    atRisk.size() + " subordinado(s) direto(s) At Risk, ordenados pelo prazo mais próximo. " + statusDefinition(EmployeeStatus.AT_RISK, p),
                    "Enviar um lembrete (POST /api/assignments/reminders) antes de os prazos passarem; todos os subordinados diretos são elegíveis.",
                    personEvidence(atRisk, true, w)));
        }
        var pending = requests.pendingForMe(s);
        if (!pending.isEmpty()) {
            List<Map<String, Object>> ev = pending.stream().limit(MAX_EVIDENCE).map(r -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("requestId", r.requestId());
                m.put("employeeId", r.employeeId());
                m.put("title", SafeText.cleanText(r.title(), w, "title"));
                m.put("requestDate", r.requestDate());
                m.put("costEur", r.costEur());
                return m;
            }).toList();
            out.add(new Action(3, "PENDING_APPROVALS", "Decidir os pedidos pendentes na sua fila de aprovação",
                    pending.size() + " pedido(s) de formação à espera da sua decisão, do mais antigo para o mais recente.",
                    "Aprovar ou rejeitar começando pelo mais antigo (POST /api/requests/{requestId}/decisions).", ev));
        }
        return out;
    }

    private List<Map<String, Object>> personEvidence(List<ComplianceQueryService.EmployeeLine> lines, boolean reminder, List<String> w) {
        return lines.stream().limit(MAX_EVIDENCE).map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("employeeId", l.employeeId());
            m.put("fullName", SafeText.cleanText(l.fullName(), w, "fullName"));
            m.put("nonCompliant", l.nonCompliant());
            m.put("atRisk", l.atRisk());
            m.put("nextDeadline", l.nextDeadline());
            if (reminder) {
                m.put("reminderEligible", true);
            }
            Reason r = lineReason(l);
            m.put("reasonCode", r.code());
            m.put("reason", r.text());
            return m;
        }).toList();
    }

    private List<Action> trainingActions(Session s, List<String> w) {
        List<Action> out = new ArrayList<>();
        var company = compliance.company(null, null);
        Map<String, Long> overdueByBu = new TreeMap<>();
        Map<String, Long> peopleByBu = new TreeMap<>();
        for (var l : compliance.lines(s, EmployeeStatus.NON_COMPLIANT, null, null)) {
            String bu = l.businessUnit() == null ? "Unknown" : l.businessUnit();
            overdueByBu.merge(bu, l.nonCompliant(), Long::sum);
            peopleByBu.merge(bu, 1L, Long::sum);
        }
        var worst = company.byBusinessUnit().entrySet().stream().filter(e -> e.getValue().employee().denominator() > 0)
                .sorted(Comparator.comparingDouble((Map.Entry<String, ComplianceQueryService.RatesView> e) -> e.getValue().employee().percent() == null ? 101.0 : e.getValue().employee().percent())
                        .thenComparing((Map.Entry<String, ComplianceQueryService.RatesView> e) -> -overdueByBu.getOrDefault(e.getKey(), 0L)).thenComparing(Map.Entry::getKey))
                .limit(MAX_EVIDENCE).toList();
        if (!worst.isEmpty()) {
            List<Map<String, Object>> ev = worst.stream().map(e -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("businessUnit", e.getKey());
                m.put("employeeRate", e.getValue().employee().display());
                m.put("numerator", e.getValue().employee().numerator());
                m.put("denominator", e.getValue().employee().denominator());
                m.put("overdueObligations", overdueByBu.getOrDefault(e.getKey(), 0L));
                m.put("nonCompliantPeople", peopleByBu.getOrDefault(e.getKey(), 0L));
                return m;
            }).toList();
            out.add(new Action(1, "LOWEST_COMPLIANCE_BUS", "Priorizar as BU com menor conformidade e mais atrasos",
                    "A BU " + worst.get(0).getKey() + " tem a taxa por pessoa mais baixa (" + worst.get(0).getValue().employee().display() + "). " + rateBasis(params()),
                    "Rever as formações em atraso dessas BU e combinar lembretes com os respetivos gestores.", ev));
        }
        var pendingCerts = certifications.search(ValidationState.PENDING, 500);
        if (!pendingCerts.isEmpty()) {
            long renewals = pendingCerts.stream().filter(c -> c.replacesCertificationId() != null).count();
            // renovações primeiro: enquanto estão pendentes a certificação anterior continua em vigor (e pode já estar expirada); depois as mais antigas
            List<Map<String, Object>> ev = pendingCerts.stream().sorted(Comparator.comparing((CertificationService.View c) -> c.replacesCertificationId() == null)
                            .thenComparing((CertificationService.View c) -> c.obtainedDate() == null ? LocalDate.MAX : c.obtainedDate()).thenComparing(CertificationService.View::certificationId))
                    .limit(MAX_EVIDENCE).map(c -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("certificationId", c.certificationId());
                        m.put("employeeId", c.employeeId());
                        m.put("title", SafeText.cleanText(c.name(), w, "title"));
                        m.put("renewal", c.replacesCertificationId() != null);
                        m.put("expirationDate", c.expirationDate());
                        return m;
                    }).toList();
            out.add(new Action(2, "CERTIFICATIONS_PENDING_VALIDATION", "Validar as certificações e renovações pendentes",
                    pendingCerts.size() + " certificação(ões) por validar, " + renewals + " delas renovações. Enquanto uma renovação está pendente, a certificação anterior continua em vigor.",
                    "Validar (ou rejeitar) começando pelas renovações e depois pelas mais antigas (POST /api/certifications/{certificationId}/validation).", ev));
        }
        List<Map<String, Object>> exceptions = ifcamExceptions();
        if (!exceptions.isEmpty()) {
            long total = exceptions.stream().mapToLong(m -> ((Number) m.get("count")).longValue()).sum();
            out.add(new Action(3, "IFCAM_EXCEPTIONS", "Resolver as exceções do IFCAM e da hierarquia",
                    total + " caso(s) a tratar: BU desconhecida, gestor indisponível ou com ciclo, e registos ausentes do RH.",
                    "Corrigir a origem no RH e voltar a sincronizar; nada é inventado nem apagado entretanto.", exceptions));
        }
        return out;
    }

    /** Exceções que precisam de uma pessoa: as do último sincronismo IFCAM e os ciclos de gestor. Sem execução, só a hierarquia. */
    private List<Map<String, Object>> ifcamExceptions() {
        Map<String, Long> counts = new TreeMap<>();
        var runs = ifcam.runs();
        if (!runs.isEmpty()) {
            Object byCode = ifcam.run(runs.get(0).runId()).summary().get("exceptionsByCode");
            if (byCode instanceof Map<?, ?> m) {
                m.forEach((k, v) -> {
                    if (IFCAM_ATTENTION.contains(String.valueOf(k)) && v instanceof Number n && n.longValue() > 0) {
                        counts.merge(String.valueOf(k), n.longValue(), Long::sum);
                    }
                });
            }
        }
        long cycles = hierarchy.graph().issues().stream().filter(i -> i.type() == HierarchyService.IssueType.CYCLE).count();
        if (cycles > 0) {
            counts.merge("MANAGER_CYCLE", cycles, Long::sum);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        counts.forEach((code, n) -> out.add(Map.of("code", code, "count", n, "meaning", switch (code) {
            case "UNKNOWN_BU" -> "BU primária desconhecida: linha existente preservada.";
            case "MANAGER_UNAVAILABLE" -> "Sem gestor utilizável nem fallback disponível.";
            case "MANAGER_CYCLE" -> "Ciclo na hierarquia de gestores.";
            default -> "Registo ausente do RH, sem evidência de saída.";
        })));
        return out;
    }

    private static List<Map<String, Object>> limit(List<Map<String, Object>> list) {
        return list.stream().limit(MAX_EVIDENCE).toList();
    }

    // ================================================================ perguntas de seguimento

    /**
     * 2 a 3 perguntas relevantes para o role e para o estado detetado. Todas passam pelo {@link IntentRouter}: só se sugere o que o
     * assistente sabe e pode responder a esse role, e nunca a mesma intenção que acabou de ser respondida.
     *
     * @param intent {@code null} nas perceções (sem pergunta anterior) e nas recusas
     */
    public List<String> followUps(AppRole role, Intent intent, Map<String, Object> facts, List<String> unavailable) {
        List<String> candidates = new ArrayList<>();
        boolean overdue = positive(facts, "overdueCount") || positive(facts, "nonCompliant") || positive(facts, "overdueObligations");
        boolean atRisk = positive(facts, "atRiskCount") || positive(facts, "atRisk");
        boolean missing = unavailable != null && !unavailable.isEmpty();
        switch (role) {
            case EMPLOYEE -> {
                if (missing || intent == null) {
                    candidates.add("Que formações obrigatórias tenho pendentes?");
                }
                if (overdue) {
                    candidates.add("Que formações obrigatórias tenho pendentes?");
                }
                if (overdue || atRisk) {
                    candidates.add("Qual é o meu próximo prazo?");
                }
                candidates.add("Estou em dia com a minha conformidade?");
                candidates.add("Que cursos me foram recomendados?");
                candidates.add("Qual é o meu próximo prazo?");
                candidates.add("Sugira cursos de segurança");
            }
            case MANAGER -> {
                Object first = firstEmployeeId(facts);
                if (first != null) {
                    candidates.add("Qual a conformidade do colaborador " + first + "?");
                }
                if (intent == Intent.TEAM_NON_COMPLIANT) {
                    candidates.add("Quais subordinados diretos estão em risco?");
                } else {
                    candidates.add("Quais os subordinados da equipa não conformes?");
                }
                candidates.add("Quais subordinados diretos estão em risco?");
                candidates.add("Qual a conformidade da minha equipa?");
                candidates.add("Quais os KPIs da equipa?");
                candidates.add("Que formações obrigatórias tenho pendentes?");
            }
            case TRAINING -> {
                Object bu = facts == null ? null : facts.get("businessUnit");
                if (bu == null && facts != null && facts.get("businessUnits") instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?> m) {
                    bu = m.get("businessUnit");
                }
                if (bu != null && SAFE_CODE.matcher(String.valueOf(bu)).matches()) {
                    candidates.add("Qual a conformidade da BU " + bu + "?");
                }
                candidates.add("Que formações estão em atraso?");
                candidates.add("Que alterações e exceções houve no IFCAM?");
                candidates.add("Qual a conformidade por BU?");
                candidates.add("Quais são os KPIs?");
            }
            default -> {
            }
        }
        Set<String> chosen = new LinkedHashSet<>();
        for (String q : candidates) {
            if (chosen.size() < 3 && IntentRouter.answerable(role, q, intent)) {
                chosen.add(q);
            }
        }
        return List.copyOf(chosen);
    }

    /** Pontos de partida do role, para quando não houve resposta (recusa ou pergunta não percebida). */
    public List<String> starters(AppRole role) {
        return followUps(role, null, Map.of(), List.of());
    }

    private static boolean positive(Map<String, Object> facts, String key) {
        return facts != null && facts.get(key) instanceof Number n && n.longValue() > 0;
    }

    private static Object firstEmployeeId(Map<String, Object> facts) {
        if (facts != null && facts.get("people") instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Map<?, ?> m) {
            return m.get("employeeId");
        }
        return null;
    }

    private static String fmt(LocalDate d) {
        return d == null ? "indisponível" : DATE.format(d);
    }
}
