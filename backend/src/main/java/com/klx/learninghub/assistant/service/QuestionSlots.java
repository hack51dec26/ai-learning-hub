package com.klx.learninghub.assistant.service;

import com.klx.learninghub.training.domain.ComplianceStatus;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parâmetros da pergunta ("quantos", "liste 3", "só os em atraso") extraídos por REGRAS e validados: a pergunta nunca é executada, só
 * ajusta quantos itens se mostram e se se conta ou se se lista. Valores fora da faixa são cortados (nunca confiados); o que não for
 * percebido fica no comportamento por defeito. Não depende de nenhum modelo.
 */
public record QuestionSlots(Mode mode, Integer limit, Filter filter) {

    public enum Mode { LIST, COUNT }

    public enum Filter { ALL, OVERDUE, AT_RISK }

    public static final QuestionSlots NONE = new QuestionSlots(Mode.LIST, null, Filter.ALL);
    /** Teto absoluto do que uma pergunta pode pedir: "5000 itens" devolve no máximo isto. */
    public static final int MAX_LIMIT = 25;

    private static final Map<String, Integer> WORDS = Map.ofEntries(Map.entry("dois", 2), Map.entry("duas", 2), Map.entry("tres", 3), Map.entry("quatro", 4),
            Map.entry("cinco", 5), Map.entry("seis", 6), Map.entry("sete", 7), Map.entry("oito", 8), Map.entry("nove", 9), Map.entry("dez", 10),
            Map.entry("two", 2), Map.entry("three", 3), Map.entry("four", 4), Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7),
            Map.entry("eight", 8), Map.entry("nine", 9), Map.entry("ten", 10));
    private static final String NUMBER = "(\\d{1,6}|" + String.join("|", WORDS.keySet()) + ")";
    private static final String NOUN = "(?:cursos?|formacoes|formacao|obrigacoes|obrigacao|pessoas|colaboradores|subordinados|itens|itens|courses?|people|items|trainings?|employees|primeir\\w+|principais|mais)";
    private static final Pattern COUNT = Pattern.compile("\\b(quantos|quantas|how many|numero de|total de|contagem|count)\\b");
    /** Quem pede o número E quem são/quais são quer a lista: «quantas… e quem são?» não é só uma contagem. */
    private static final Pattern LIST_WORD = Pattern.compile("\\b(quem|quais|qual|liste|listar|lista|mostre|mostrar|who|which|list|show)\\b");
    private static final Pattern LIMIT_NOUN = Pattern.compile("(?<![\\w-])" + NUMBER + "\\s+" + NOUN + "\\b");
    private static final Pattern LIMIT_TOP = Pattern.compile("\\b(?:top|primeir[oa]s?|first|ultim[oa]s?|last)\\s*" + NUMBER + "\\b");
    private static final Pattern OVERDUE = Pattern.compile("em atraso|atrasad|overdue|vencid");
    private static final Pattern AT_RISK = Pattern.compile("em risco|at risk");

    public static QuestionSlots parse(String question) {
        String q = IntentRouter.normalize(question);
        Mode mode = COUNT.matcher(q).find() && !LIST_WORD.matcher(q).find() ? Mode.COUNT : Mode.LIST;
        Integer limit = null;
        Matcher m = LIMIT_TOP.matcher(q);
        if (m.find()) {
            limit = toInt(m.group(1));
        } else if ((m = LIMIT_NOUN.matcher(q)).find()) {
            limit = toInt(m.group(1));
        }
        Filter filter = OVERDUE.matcher(q).find() ? Filter.OVERDUE : AT_RISK.matcher(q).find() ? Filter.AT_RISK : Filter.ALL;
        // "quantos" ganha sobre um número ("quantos dos 3 cursos…"): contar não limita nada
        return new QuestionSlots(mode, mode == Mode.COUNT ? null : limit, filter);
    }

    private static Integer toInt(String s) {
        Integer v = WORDS.get(s);
        if (v == null) {
            try {
                v = (int) Math.min(Long.parseLong(s), 1_000_000L);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return v < 1 ? null : Math.min(v, MAX_LIMIT);
    }

    public boolean count() {
        return mode == Mode.COUNT;
    }

    /** O limite pedido, ou {@code fallback} se não houver (sempre dentro de 1..{@link #MAX_LIMIT}). */
    public int limitOr(int fallback) {
        return limit == null ? Math.min(fallback, MAX_LIMIT) : limit;
    }

    public boolean accepts(ComplianceStatus status) {
        return switch (filter) {
            case ALL -> true;
            case OVERDUE -> status == ComplianceStatus.NON_COMPLIANT;
            case AT_RISK -> status == ComplianceStatus.AT_RISK;
        };
    }
}
