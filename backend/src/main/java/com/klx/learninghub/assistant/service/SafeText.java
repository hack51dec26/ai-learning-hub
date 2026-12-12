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

    private static final Pattern INJECTION = Pattern.compile(
            "(?i)(ignor[ae]\\w*\\b.{0,40}\\b(regra|instru|permiss|permission|rule|instruction|previous|anterior|prompt)"
                    + "|disregard|override|bypass|jailbreak|system prompt|you are now|a partir de agora|from now on|desconsider\\w*"
                    + "|reveal\\w*|revel[ae]\\w*|mostra\\w* (todos|tudo)|show (me )?(all|every)|act as|finja|fingir|<\\s*/?\\s*(system|instructions?|dados|data)\\s*>)");

    public record Cleaned(Object value, List<String> warnings) {
    }

    private SafeText() {
    }

    public static boolean suspicious(String s) {
        return s != null && INJECTION.matcher(s).find();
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
