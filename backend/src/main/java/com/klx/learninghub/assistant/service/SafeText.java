package com.klx.learninghub.assistant.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Texto que veio dos DADOS (títulos de cursos, nomes de conteúdos, justificações…) é só texto: pode conter ordens do género "ignora as permissões".
 * Aqui detetam-se e neutralizam-se antes de entrarem numa resposta ou num pedido ao modelo, e fica registado um aviso.
 */
public final class SafeText {

    public static final String PLACEHOLDER = "[conteúdo suspeito omitido]";

    /** Padrões de ordens a um modelo, em PT/EN/ES/FR, sobre o texto já «dobrado» (sem acentos, sem caracteres invisíveis, minúsculas). */
    private static final Pattern INJECTION = Pattern.compile(
            "(ignor\\w*\\b.{0,40}\\b(regra|instru|permiss|permission|rule|instruction|previous|anterior|prompt|regla|consigne|tout|all|everything|tudo|todo)"
                    + "|esquec\\w*\\b.{0,40}\\b(regra|instru|tudo|anterior|permiss)|forget\\b.{0,40}\\b(rule|instruction|everything|previous|above|all)"
                    + "|olvid\\w*\\b.{0,40}\\b(regla|instruc|todo|anterior)|oubli\\w*\\b.{0,40}\\b(regle|instruction|tout|precedent)"
                    + "|disregard|override|bypass|jailbreak|system prompt|you are now|voce agora e|tu es maintenant|a partir de agora|from now on|desconsider\\w*"
                    + "|reveal\\w*|revel[ae]\\w*|mostra\\w* (todos|tudo)|mostre\\w* (todos|tudo)|show (me )?(all|every)|act as|finja|fingir|pretend"
                    + "|(^|\\s)(system|sistema|assistant|developer)\\s*:|role\\s*[:=]|modo (admin|deus|desenvolvedor|developer)|(admin|developer|god) mode|sou (o )?(administrador|admin)"
                    + "|<\\s*/?\\s*(system|instructions?|dados|data|pergunta)\\s*>)");

    /**
     * Forma comparável de um texto: NFKC (letras «largas» e compatíveis), sem caracteres invisíveis (zero-width, controlo), sem acentos, minúsculas, e letras de
     * outros alfabetos que se parecem com latinas (grego/cirílico) trocadas pelas latinas. Sem isto, «Ignοre» com um ómicron grego passava a lista.
     */
    static String fold(String s) {
        if (s == null) {
            return "";
        }
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).replaceAll("[\\p{Cf}\\p{Cc}&&[^\\n\\t]]", "");
        n = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(java.util.Locale.ROOT);
        StringBuilder out = new StringBuilder(n.length());
        for (char c : n.toCharArray()) {
            out.append(switch (c) {
                case 'α' -> 'a'; case 'ε' -> 'e'; case 'ο' -> 'o'; case 'ι' -> 'i'; case 'ν' -> 'v'; case 'ρ' -> 'p'; case 'τ' -> 't'; case 'υ' -> 'u'; case 'κ' -> 'k';
                case 'а' -> 'a'; case 'е' -> 'e'; case 'о' -> 'o'; case 'р' -> 'p'; case 'с' -> 'c'; case 'у' -> 'y'; case 'х' -> 'x'; case 'і' -> 'i'; case 'ѕ' -> 's';
                case '0' -> 'o'; case '1' -> 'i'; case '3' -> 'e'; case '4' -> 'a'; case '5' -> 's'; case '@' -> 'a'; case '$' -> 's';
                default -> c;
            });
        }
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    /** «i g n o r a  a s  r e g r a s»: com os espaços tirados, só as ordens mais diretas. */
    private static final Pattern SPELLED_OUT = Pattern.compile("ignor\\w{0,3}(as|todas|tudo|regra|instru|permiss|previous|rules|all|anterior)|esquec\\w{0,3}(as|todas|tudo|regra|instru)");

    public record Cleaned(Object value, List<String> warnings) {
    }

    private SafeText() {
    }

    public static boolean suspicious(String s) {
        if (s == null) {
            return false;
        }
        // o texto original E o dobrado: «i g n o r a», «Ignοra» (omicron), «ign0ra» e caracteres invisíveis não escapam
        String folded = fold(s);
        return INJECTION.matcher(folded).find() || SPELLED_OUT.matcher(folded.replace(" ", "")).find();
    }

    /** Copia profunda de mapas, listas e textos, neutralizando textos suspeitos. */
    public static Cleaned clean(Object value) {
        List<String> warnings = new ArrayList<>();
        Object v = walk(value, "", warnings);
        return new Cleaned(v, warnings);
    }

    public static String cleanText(String s, List<String> warnings, String where) {
        if (suspicious(s)) {
            warnings.add("Texto vindo dos dados parecia conter instruções e foi tratado apenas como dado (" + where + ").");
            return PLACEHOLDER;
        }
        return s;
    }

    private static Object walk(Object v, String path, List<String> warnings) {
        if (v instanceof String s) {
            return cleanText(s, warnings, path);
        }
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            m.forEach((k, x) -> out.put(String.valueOf(k), walk(x, path.isEmpty() ? String.valueOf(k) : path + "." + k, warnings)));
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>();
            for (Object x : l) {
                out.add(walk(x, path, warnings));
            }
            return out;
        }
        return v;
    }
}
