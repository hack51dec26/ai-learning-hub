package com.klx.learninghub.assistant.service;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * Guarda de SENTIDO para os números que o modelo escreve junto de um estado. A guarda de números ({@link Narrator#grounded}) só vê se «55» existe nos
 * factos; esta vê se «55» está ligado ao MESMO estado nos factos (55 Non-Compliant ≠ 55 At Risk). Os pares (número, estado) permitidos saem da
 * estrutura dos próprios factos: um campo numérico cujo nome é um estado (nonCompliant, emRisco…), ou uma contagem que acompanha um campo
 * {@code status}/{@code estado}. Um número que o texto liga a um estado e que os factos não ligam a esse estado é uma explicação inválida.
 */
final class StateNumberGuard {

    enum State { COMPLIANT, AT_RISK, NON_COMPLIANT }

    private static final Map<String, State> KEYS = Map.ofEntries(
            Map.entry("compliant", State.COMPLIANT), Map.entry("conformes", State.COMPLIANT),
            Map.entry("atrisk", State.AT_RISK), Map.entry("atriskcount", State.AT_RISK), Map.entry("emrisco", State.AT_RISK),
            Map.entry("noncompliant", State.NON_COMPLIANT), Map.entry("overduecount", State.NON_COMPLIANT), Map.entry("overdue", State.NON_COMPLIANT),
            Map.entry("ematraso", State.NON_COMPLIANT),
            Map.entry("obrigacoesemrisco", State.AT_RISK), Map.entry("obrigacoesematraso", State.NON_COMPLIANT));
    private static final Set<String> COUNT_KEYS = Set.of("count", "total", "matchingcount", "pendingcount");
    private static final Set<String> STATE_KEYS = Set.of("status", "estado");

    private static final String STATE_WORD = "(non[- ]?compliant|n[ãa]o[- ]conforme[s]?|at risk|em risco|em atraso|overdue|(?<!non-)(?<!non )(?<!n[ãa]o )compliant|(?<!n[ãa]o )conforme[s]?)";
    private static final Pattern NUMBER_THEN_STATE = Pattern.compile("(?<![\\w.,])(\\d+)(?![\\d.,]?\\d*%)(?!\\s*(?:days?|dias?|weeks?|months?)\\b)\\s+(?:[\\p{L}()\\-]+\\s+){0,3}?" + STATE_WORD, Pattern.CASE_INSENSITIVE);
    private static final Pattern STATE_THEN_NUMBER = Pattern.compile(STATE_WORD + "\\s*[:=(]\\s*(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LATE_PHRASE = Pattern.compile("(?i)em atraso h[áa] (\\d+)");

    private StateNumberGuard() {
    }

    /** Todos os pares (número, estado) que os factos autorizam. */
    static Set<String> allowed(JsonNode facts) {
        Set<String> out = new HashSet<>();
        walk(facts, out);
        return out;
    }

    private static void walk(JsonNode n, Set<String> out) {
        if (n == null) {
            return;
        }
        if (n.isObject()) {
            State owner = null;
            for (String k : STATE_KEYS) {
                JsonNode v = n.get(k);
                if (v != null && v.isString()) {
                    owner = stateOf(v.asString());
                }
            }
            Iterator<Map.Entry<String, JsonNode>> it = n.properties().iterator();
            while (it.hasNext()) {
                var e = it.next();
                String key = e.getKey().toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
                JsonNode v = e.getValue();
                if (v.isNumber()) {
                    State s = KEYS.get(key);
                    if (s != null) {
                        out.add(v.asLong() + "|" + s);
                    }
                    if (owner != null && COUNT_KEYS.contains(key)) {
                        out.add(v.asLong() + "|" + owner);
                    }
                } else if (v.isString()) {
                    Matcher m = LATE_PHRASE.matcher(v.asString());
                    while (m.find()) {
                        out.add(m.group(1) + "|" + State.NON_COMPLIANT);
                    }
                }
                walk(v, out);
            }
        } else if (n.isArray()) {
            // uma lista de itens com estado também «diz» quantos há em cada estado (por exemplo 1 pendente ainda dentro do prazo = 1 Compliant)
            java.util.Map<State, Long> perState = new java.util.EnumMap<>(State.class);
            for (JsonNode item : n) {
                if (item.isObject()) {
                    for (String k : List.of("compliance", "estado", "status")) {
                        JsonNode v = item.get(k);
                        if (v != null && v.isString() && isStateLabel(v.asString())) {
                            perState.merge(stateOf(v.asString()), 1L, Long::sum);
                            break;
                        }
                    }
                }
            }
            perState.forEach((st, count) -> out.add(count + "|" + st));
            n.forEach(c -> walk(c, out));
        }
    }

    private static boolean isStateLabel(String v) {
        String x = v.trim().toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ');
        return x.equals("compliant") || x.equals("at risk") || x.equals("non compliant");
    }

    private static final Pattern NEGATION = Pattern.compile("(?i)\\b(n[ãa]o|nenhum\\w*|ningu[ée]m|sem|nem|no|none|nobody)\\b(?:\\W+\\w+){0,3}\\W*$");

    /** Estados que os factos realmente têm: um valor de texto igual a um estado, ou uma contagem positiva num campo de estado. */
    static Set<State> present(JsonNode facts) {
        Set<State> out = new HashSet<>();
        collect(facts, out);
        return out;
    }

    private static void collect(JsonNode n, Set<State> out) {
        if (n == null) {
            return;
        }
        if (n.isObject()) {
            for (var e : n.properties()) {
                String key = e.getKey().toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
                JsonNode v = e.getValue();
                if (v.isString() && !v.asString().isBlank() && v.asString().length() < 20 && (v.asString().equalsIgnoreCase("Compliant") || v.asString().equalsIgnoreCase("At Risk")
                        || v.asString().equalsIgnoreCase("Non-Compliant"))) {
                    out.add(stateOf(v.asString()));
                } else if (v.isNumber() && v.asLong() > 0 && KEYS.containsKey(key)) {
                    out.add(KEYS.get(key));
                }
                collect(v, out);
            }
        } else if (n.isArray()) {
            n.forEach(c -> collect(c, out));
        }
    }

    /**
     * Como {@link #consistent(String, JsonNode)}, e ainda: um estado que o texto afirma SEM número (por exemplo «Diana está Non-Compliant») tem de existir
     * nos factos. Sem isto um modelo induzido pode inventar o estado de uma pessoa sem citar nenhum número. Frases negativas («ninguém está em atraso») não contam.
     */
    static boolean consistentAndPresent(String text, JsonNode facts) {
        if (!consistent(text, facts)) {
            return false;
        }
        Set<State> have = present(facts);
        Matcher w = Pattern.compile(STATE_WORD, Pattern.CASE_INSENSITIVE).matcher(text);
        while (w.find()) {
            boolean numbered = Pattern.compile("(\\d+\\s*(?:[\\p{L}()\\-]+\\s+){0,3}$)|([:=(]\\s*$)").matcher(text.substring(Math.max(0, w.start() - 40), w.start())).find()
                    || Pattern.compile("^\\s*[:=(]\\s*\\d+").matcher(text.substring(w.end(), Math.min(text.length(), w.end() + 12))).find();
            boolean negated = NEGATION.matcher(text.substring(Math.max(0, w.start() - 40), w.start())).find();
            if (!numbered && !negated && !have.contains(stateOf(w.group()))) {
                return false;
            }
        }
        return true;
    }

    /** O texto não liga nenhum número a um estado que os factos não liguem? */
    static boolean consistent(String text, JsonNode facts) {
        Set<String> ok = allowed(facts);
        Matcher a = NUMBER_THEN_STATE.matcher(text);
        while (a.find()) {
            if (!ok.contains(Long.parseLong(a.group(1)) + "|" + stateOf(a.group(2)))) {
                return false;
            }
        }
        Matcher b = STATE_THEN_NUMBER.matcher(text);
        while (b.find()) {
            if (!ok.contains(Long.parseLong(b.group(2)) + "|" + stateOf(b.group(1)))) {
                return false;
            }
        }
        return true;
    }

    static State stateOf(String word) {
        String w = word.toLowerCase(Locale.ROOT).replace('ã', 'a');
        if (w.contains("non") || w.contains("nao") || w.contains("atraso") || w.contains("overdue")) {
            return State.NON_COMPLIANT;
        }
        if (w.contains("risk") || w.contains("risco")) {
            return State.AT_RISK;
        }
        return State.COMPLIANT;
    }
}
