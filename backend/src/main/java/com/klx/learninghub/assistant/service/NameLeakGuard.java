package com.klx.learninghub.assistant.service;

import com.klx.learninghub.people.repository.EmployeeRepository;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Um texto do modelo não pode citar uma PESSOA que não está nos factos que ele recebeu. Os factos de uma explicação não levam nomes, e os de uma consulta
 * só levam as pessoas do escopo: se o texto traz um nome (próprio ou apelido) de alguém da empresa que não consta nos factos, o modelo inventou ou foi
 * induzido a citar essa pessoa, e o texto é descartado. Só conta uma palavra escrita com maiúscula inicial (assim «dias» não colide com o apelido Dias).
 */
@Component
public class NameLeakGuard {

    private static final Pattern CAPITALIZED = Pattern.compile("\\b\\p{Lu}\\p{Ll}{3,}\\b");

    private final EmployeeRepository employees;
    private volatile Set<String> tokens = Set.of();
    private volatile long loadedFor = -1;

    public NameLeakGuard(EmployeeRepository employees) {
        this.employees = employees;
    }

    /** O texto cita nomes de pessoas da empresa que não aparecem nos factos? */
    public boolean leaks(String text, String factsJson) {
        if (text == null || text.isBlank()) {
            return false;
        }
        Set<String> names = names();
        String facts = SafeText.fold(factsJson);
        Matcher m = CAPITALIZED.matcher(text);
        while (m.find()) {
            String token = SafeText.fold(m.group());
            if (names.contains(token) && !facts.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> names() {
        long count = employees.count();
        if (count != loadedFor) {
            Set<String> out = new HashSet<>();
            employees.findAll().forEach(e -> {
                for (String part : (e.getFullName() == null ? "" : e.getFullName()).split("\\s+")) {
                    String t = SafeText.fold(part.toLowerCase(Locale.ROOT));
                    if (t.length() >= 4) {
                        out.add(t);
                    }
                }
            });
            tokens = out;
            loadedFor = count;
        }
        return tokens;
    }
}
