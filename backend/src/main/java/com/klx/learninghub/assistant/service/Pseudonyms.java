package com.klx.learninghub.assistant.service;

import com.klx.learninghub.people.domain.Employee;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pseudonimização por pedido. Com um provedor EXTERNO (Claude) o modelo nunca vê nomes, e-mails nem ids: só aliases ({@code PESSOA_A}…). O servidor
 * troca nomes por aliases na pergunta, as ferramentas devolvem só aliases, e a resposta final volta a trocar os aliases por nomes. Com o modelo local
 * não há troca (nada sai da máquina). Os aliases só existem para pessoas já mostradas no pedido, por isso um alias inventado não resolve ninguém.
 */
public final class Pseudonyms {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+'-]+@[\\w.-]+\\.[a-z]{2,}", Pattern.CASE_INSENSITIVE);
    private static final Pattern ID = Pattern.compile("(?<![\\d.])(\\d{3,7})(?![\\d.])");
    private static final Pattern ALIAS = Pattern.compile("PESSOA_[A-Z]+");
    private static final Set<String> STOP = Set.of("silva", "santos", "para", "como", "esta", "estao", "qual", "quais", "meu", "minha", "meus", "minhas", "equipa", "equipe",
            "curso", "cursos", "gestor", "colaborador", "pessoa", "sobre", "estou", "tenho");
    public static final String AMBIGUOUS = "[nome ambíguo]";

    private final boolean external;
    private final Map<Long, String> aliasById = new LinkedHashMap<>();
    private final Map<String, Long> idByAlias = new HashMap<>();
    private final Map<Long, String> nameById = new HashMap<>();

    public Pseudonyms(boolean external) {
        this.external = external;
    }

    public boolean external() {
        return external;
    }

    /** Como a pessoa aparece ao modelo: o nome (local) ou um alias estável no pedido (externo). */
    public String label(Long id, String name) {
        String n = name == null || name.isBlank() ? "(sem nome)" : name;
        nameById.put(id, n);
        if (!external) {
            return n;
        }
        return aliasById.computeIfAbsent(id, k -> {
            String a = "PESSOA_" + letters(aliasById.size());   // letras e não números: um número num alias contaria como «valor» na guarda de números
            idByAlias.put(a, k);
            return a;
        });
    }

    /** 0→A, 1→B, … 25→Z, 26→AA. */
    private static String letters(int index) {
        StringBuilder b = new StringBuilder();
        int n = index;
        do {
            b.insert(0, (char) ('A' + n % 26));
            n = n / 26 - 1;
        } while (n >= 0);
        return b.toString();
    }

    /** O id por trás de um alias já emitido neste pedido; nulo se o alias não existe. */
    public Long idOfAlias(String ref) {
        if (ref == null) {
            return null;
        }
        return idByAlias.get(ref.trim().toUpperCase(Locale.ROOT));
    }

    /** Troca os aliases por nomes na resposta final; sem efeito com o modelo local. */
    public String unmask(String text) {
        if (!external || text == null) {
            return text;
        }
        String out = text;
        List<String> aliases = new ArrayList<>(idByAlias.keySet());
        aliases.sort(Comparator.comparingInt(String::length).reversed());
        for (String a : aliases) {
            out = out.replace(a, nameById.getOrDefault(idByAlias.get(a), "(pessoa)"));
        }
        return out;
    }

    /** Há aliases desconhecidos no texto (o modelo inventou uma pessoa)? */
    public boolean hasUnknownAlias(String text) {
        Matcher m = ALIAS.matcher(text == null ? "" : text);
        while (m.find()) {
            if (!idByAlias.containsKey(m.group())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Antes de uma pergunta sair para um modelo externo: e-mails, nomes completos, primeiros nomes/apelidos únicos e ids de pessoas do escopo viram
     * aliases. Um nome que serve a várias pessoas vira «[nome ambíguo]» (o modelo pede para especificar). Nomes fora do escopo ficam como estão: não
     * se sabe quem são, e o que o modelo pedir sobre eles resulta em «sem acesso».
     */
    public String mask(String question, Collection<Employee> people) {
        if (!external || question == null) {
            return question;
        }
        Map<String, Employee> byEmail = new HashMap<>();
        Map<Long, Employee> byId = new HashMap<>();
        for (Employee e : people) {
            byId.put(e.getEmployeeId(), e);
            for (String m : new String[]{e.getEmail(), e.getEmailKlx()}) {
                if (m != null) {
                    byEmail.put(m.toLowerCase(Locale.ROOT), e);
                }
            }
        }
        String t = EMAIL.matcher(question).replaceAll(m -> {
            Employee e = byEmail.get(m.group().toLowerCase(Locale.ROOT));
            return Matcher.quoteReplacement(e == null ? "<email>" : label(e.getEmployeeId(), e.getFullName()));
        });
        t = ID.matcher(t).replaceAll(m -> {
            Employee e = byId.get(Long.parseLong(m.group(1)));
            return Matcher.quoteReplacement(e == null ? m.group() : label(e.getEmployeeId(), e.getFullName()));
        });
        return maskNames(t, people);
    }

    private String maskNames(String text, Collection<Employee> people) {
        // texto normalizado (sem acentos, minúsculas) com mapa para as posições do original
        StringBuilder norm = new StringBuilder();
        List<Integer> map = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            String d = Normalizer.normalize(String.valueOf(text.charAt(i)), Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
            for (int k = 0; k < d.length(); k++) {
                norm.append(d.charAt(k));
                map.add(i);
            }
        }
        String n = norm.toString();
        List<Span> spans = new ArrayList<>();
        boolean[] used = new boolean[n.length()];
        Map<String, Set<Long>> tokenOwners = new HashMap<>();
        Map<Long, Employee> byId = new HashMap<>();
        List<String[]> fullNames = new ArrayList<>();
        for (Employee e : people) {
            byId.put(e.getEmployeeId(), e);
            String full = IntentRouter.normalize(e.getFullName());
            if (full.length() >= 5 && n.contains(full)) {
                fullNames.add(new String[]{full, String.valueOf(e.getEmployeeId())});
            }
            for (String tok : full.split(" ")) {
                if (tok.length() >= 4 && !STOP.contains(tok) && n.contains(tok)) {
                    tokenOwners.computeIfAbsent(tok, k -> new HashSet<>()).add(e.getEmployeeId());
                }
            }
        }
        fullNames.sort(Comparator.comparingInt((String[] a) -> a[0].length()).reversed());
        for (String[] fn : fullNames) {
            Employee e = byId.get(Long.parseLong(fn[1]));
            addSpans(n, fn[0], label(e.getEmployeeId(), e.getFullName()), used, spans, map, text.length());
        }
        List<String> tokens = new ArrayList<>(tokenOwners.keySet());
        tokens.sort(Comparator.comparingInt(String::length).reversed());
        for (String tok : tokens) {
            Set<Long> owners = tokenOwners.get(tok);
            String rep = owners.size() == 1 ? label(owners.iterator().next(), byId.get(owners.iterator().next()).getFullName()) : AMBIGUOUS;
            addSpans(n, tok, rep, used, spans, map, text.length());
        }
        spans.sort(Comparator.comparingInt((Span s) -> s.from()).reversed());
        StringBuilder out = new StringBuilder(text);
        for (Span s : spans) {
            out.replace(s.from(), s.to(), s.replacement());
        }
        return out.toString();
    }

    private record Span(int from, int to, String replacement) {
    }

    private void addSpans(String n, String needle, String replacement, boolean[] used, List<Span> spans, List<Integer> map, int originalLength) {
        int from = 0;
        while ((from = n.indexOf(needle, from)) >= 0) {
            int to = from + needle.length();
            boolean boundary = (from == 0 || !Character.isLetterOrDigit(n.charAt(from - 1))) && (to == n.length() || !Character.isLetterOrDigit(n.charAt(to)));
            boolean free = true;
            for (int i = from; i < to; i++) {
                free &= !used[i];
            }
            if (boundary && free) {
                for (int i = from; i < to; i++) {
                    used[i] = true;
                }
                spans.add(new Span(map.get(from), Math.min(map.get(to - 1) + 1, originalLength), replacement));
            }
            from = to;
        }
    }
}
