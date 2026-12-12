package com.klx.learninghub.assistant.service;

import com.klx.learninghub.shared.domain.AppRole;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decide o que o utilizador quer a partir de um conjunto FECHADO de intenções. A pergunta nunca é executada nem interpretada como comando:
 * só serve para escolher uma intenção e extrair termos de pesquisa. Pergunta fora do que o role pode fazer = recusa, não "melhor esforço".
 */
public final class IntentRouter {

    public enum Intent {
        PENDING_MANDATORY, NEXT_DEADLINE, MY_COMPLIANCE, MY_RECOMMENDATIONS,
        TEAM_AT_RISK, TEAM_NON_COMPLIANT, TEAM_COMPLIANCE, PERSON_COMPLIANCE,
        BU_COMPLIANCE, OVERDUE_TRAINING, IFCAM_CHANGES, KPIS, COURSE_SUGGESTION, UNKNOWN
    }

    private static final Set<Intent> EMPLOYEE = Set.of(Intent.PENDING_MANDATORY, Intent.NEXT_DEADLINE, Intent.MY_COMPLIANCE, Intent.MY_RECOMMENDATIONS, Intent.COURSE_SUGGESTION);
    private static final Set<Intent> MANAGER = Set.of(Intent.PENDING_MANDATORY, Intent.NEXT_DEADLINE, Intent.MY_COMPLIANCE, Intent.MY_RECOMMENDATIONS, Intent.COURSE_SUGGESTION,
            Intent.TEAM_AT_RISK, Intent.TEAM_NON_COMPLIANT, Intent.TEAM_COMPLIANCE, Intent.PERSON_COMPLIANCE, Intent.KPIS);
    private static final Set<Intent> TRAINING = Set.of(Intent.PENDING_MANDATORY, Intent.NEXT_DEADLINE, Intent.MY_COMPLIANCE, Intent.MY_RECOMMENDATIONS, Intent.COURSE_SUGGESTION,
            Intent.PERSON_COMPLIANCE, Intent.BU_COMPLIANCE, Intent.OVERDUE_TRAINING, Intent.IFCAM_CHANGES, Intent.KPIS);

    private static final Pattern IFCAM = Pattern.compile("ifcam|diretorio|directory|change report|excec|exception");
    private static final Pattern KPI = Pattern.compile("kpi|indicador|indicators|horas de formacao|total hours|taxa de implementacao|implementation rate|pedidos de formacao|training requests");
    private static final Pattern TEAM = Pattern.compile("equipa|equipe|team|subordinad|direct report|reports");
    private static final Pattern RISK = Pattern.compile("risco|at risk|em risk");
    private static final Pattern NON = Pattern.compile("nao conform|non.?compl|nao cumpr|atras|overdue|vencid");
    private static final Pattern BU = Pattern.compile("\\bbu\\b|unidade de negocio|business unit|por area|por bu");
    private static final Pattern OVERDUE = Pattern.compile("atrasad|overdue|vencid|em atraso");
    private static final Pattern SUGGEST = Pattern.compile("sugir|sugest|suggest|catalogo|catalog|cursos? (sobre|de|para)|courses? (about|on|for)|quero aprender|learn");
    private static final Pattern RECOMMEND = Pattern.compile("recomend|recommend");
    private static final Pattern DEADLINE = Pattern.compile("prazo|deadline|quando|proximo|next|vence");
    private static final Pattern PENDING = Pattern.compile("pendent|pending|obrigat|mandatory|falta|preciso");
    private static final Pattern COMPLIANCE = Pattern.compile("conform|complian|em dia|estado|status");

    private IntentRouter() {
    }

    /** Sem acentos, minúsculas, espaços únicos. */
    public static String normalize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /** Intenção "pura" pedida, antes de olhar para o role. */
    public static Intent requested(String question, boolean personReferenced) {
        String q = normalize(question);
        if (IFCAM.matcher(q).find()) {
            return Intent.IFCAM_CHANGES;
        }
        if (KPI.matcher(q).find()) {
            return Intent.KPIS;
        }
        if (TEAM.matcher(q).find()) {
            if (RISK.matcher(q).find()) {
                return Intent.TEAM_AT_RISK;
            }
            return NON.matcher(q).find() ? Intent.TEAM_NON_COMPLIANT : Intent.TEAM_COMPLIANCE;
        }
        if (personReferenced) {
            return Intent.PERSON_COMPLIANCE;
        }
        if (BU.matcher(q).find()) {
            return Intent.BU_COMPLIANCE;
        }
        if (OVERDUE.matcher(q).find()) {
            return Intent.OVERDUE_TRAINING;
        }
        if (SUGGEST.matcher(q).find()) {
            return Intent.COURSE_SUGGESTION;
        }
        if (RECOMMEND.matcher(q).find()) {
            return Intent.MY_RECOMMENDATIONS;
        }
        if (DEADLINE.matcher(q).find()) {
            return Intent.NEXT_DEADLINE;
        }
        if (PENDING.matcher(q).find()) {
            return Intent.PENDING_MANDATORY;
        }
        if (COMPLIANCE.matcher(q).find()) {
            return Intent.MY_COMPLIANCE;
        }
        return Intent.UNKNOWN;
    }

    /** "Atrasado" na boca de um colaborador é a sua própria formação pendente (a visão por curso é da Training). */
    public static Intent forRole(AppRole role, Intent requested) {
        return role == AppRole.EMPLOYEE && requested == Intent.OVERDUE_TRAINING ? Intent.PENDING_MANDATORY : requested;
    }

    public static boolean allowed(AppRole role, Intent intent) {
        if (intent == Intent.UNKNOWN) {
            return true;
        }
        return switch (role) {
            case EMPLOYEE -> EMPLOYEE.contains(intent);
            case MANAGER -> MANAGER.contains(intent);
            case TRAINING -> TRAINING.contains(intent);
            default -> false;
        };
    }

    public static Set<Intent> supported(AppRole role) {
        return switch (role) {
            case EMPLOYEE -> EMPLOYEE;
            case MANAGER -> MANAGER;
            case TRAINING -> TRAINING;
            default -> Set.of();
        };
    }
}
