package com.klx.learninghub.assistant.service;

import com.klx.learninghub.assistant.service.AssistantScope.Scope;
import com.klx.learninghub.core.security.Session;
import com.klx.learninghub.core.service.AuditService;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.training.domain.ComplianceStatus;
import com.klx.learninghub.training.service.compliance.ComplianceModel.Obligation;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService.EmployeeDetail;
import com.klx.learninghub.training.service.compliance.ComplianceQueryService.EmployeeLine;
import com.klx.learninghub.training.service.compliance.ComplianceRules.EmployeeStatus;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import tools.jackson.databind.ObjectMapper;

/**
 * As ÚNICAS ferramentas que o modelo pode chamar: todas de LEITURA, criadas por pedido com a sessão de quem pergunta. O modelo escolhe a ferramenta e o
 * argumento; o ESCOPO decide em código ({@link Scope}) e nunca depende do modelo: uma pessoa fora do escopo e uma pessoa que não existe recebem exatamente
 * a mesma resposta (sem confirmar nada). Texto livre vindo dos dados (títulos de cursos) passa por {@link SafeText}. Cada chamada fica auditada
 * ({@code ASSISTANT_TOOL}) sem o texto da pergunta. Com um provedor externo as pessoas aparecem só como alias ({@link Pseudonyms}).
 */
public final class AssistantTools {

    static final String DENIED = "{\"erro\":\"Sem acesso, ou pessoa não encontrada no seu escopo.\"}";
    private static final int MAX_LINES = 25;   // um modelo pequeno em CPU não aguenta 78 linhas: as mais graves primeiro e o resto vem num resumo
    private static final int MAX_PENDING = 12;

    private final Session session;
    private final Scope scope;
    private final Pseudonyms ps;
    private final ComplianceQueryService compliance;
    private final AssistantScope scopes;
    private final AuditService audit;
    private final ObjectMapper json;
    private final List<Employee> people;

    private final List<String> outputs = new ArrayList<>();
    private final List<String> toolNames = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    AssistantTools(Session session, Scope scope, Pseudonyms ps, ComplianceQueryService compliance, AssistantScope scopes, AuditService audit, ObjectMapper json,
                   List<Employee> people) {
        this.session = session;
        this.scope = scope;
        this.ps = ps;
        this.compliance = compliance;
        this.scopes = scopes;
        this.audit = audit;
        this.json = json;
        this.people = people;
    }

    List<String> outputs() {
        return outputs;
    }

    List<String> toolNames() {
        return toolNames;
    }

    List<String> warnings() {
        return warnings;
    }

    // ================================================================ ferramentas

    @Tool("Os indicadores de conformidade de quem está a perguntar: estado, contagens e as formações obrigatórias pendentes com prazo.")
    public String meusIndicadores() {
        return done("meusIndicadores", null, summary(session.employeeId()));
    }

    @Tool("Quem é o gestor direto de quem está a perguntar.")
    public String meuGestor() {
        Long id = scopes.managerOf(session.employeeId());
        Employee m = scopes.find(id);
        Map<String, Object> out = new LinkedHashMap<>();
        if (m == null) {
            out.put("gestor", null);
            out.put("nota", "Sem gestor direto válido registado.");
        } else {
            out.put("gestor", ps.label(m.getEmployeeId(), m.getFullName()));
        }
        return done("meuGestor", null, out);
    }

    @Tool("A lista de pessoas da equipa de quem pergunta (subordinados), com estado de conformidade, contagens e próximo prazo. Só para gestores. "
            + "Filtro opcional por estado: Compliant, At Risk, Non-Compliant ou deixar vazio para todos.")
    public String minhaEquipa(@P(value = "Filtro por estado (Compliant, At Risk, Non-Compliant) ou vazio", required = false) String estado) {
        if (scope.all() || scope.others().isEmpty()) {
            return done("minhaEquipa", null, Map.of("equipa", List.of(), "nota", scope.all()
                    ? "Este perfil não tem equipa; use procurarPessoa e indicadoresDe para consultar uma pessoa."
                    : "Não tem subordinados visíveis."));
        }
        return done("minhaEquipa", null, lines(scope.others(), estado));
    }

    @Tool("Procura pessoas pelo nome (ou parte do nome) dentro do que o utilizador pode consultar. Devolve até 5 correspondências.")
    public String procurarPessoa(@P("Nome ou parte do nome") String texto) {
        List<Employee> found = ps.external() ? List.of() : match(texto);
        if (ps.external()) {
            Long viaAlias = ps.idOfAlias(texto);
            if (viaAlias != null && scope.canView(viaAlias)) {
                found = people.stream().filter(e -> e.getEmployeeId().equals(viaAlias)).toList();
            }
        }
        if (found.isEmpty()) {
            return done("procurarPessoa", null, Map.of("encontrados", List.of(), "nota", "Ninguém encontrado no seu escopo."));
        }
        List<Map<String, Object>> list = found.stream().limit(5).map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pessoa", ps.label(e.getEmployeeId(), e.getFullName()));
            if (!ps.external()) {
                m.put("employeeId", e.getEmployeeId());
            }
            return m;
        }).toList();
        return done("procurarPessoa", null, Map.of("encontrados", list, "total", found.size()));
    }

    @Tool("Os indicadores de conformidade de UMA pessoa (estado, contagens e pendentes com prazo). Aceita o identificador devolvido por outras ferramentas, o id ou o nome.")
    public String indicadoresDe(@P("Identificador, id ou nome da pessoa") String pessoa) {
        Long id = resolve(pessoa);
        if (id == null) {
            audit("indicadoresDe", null, "DENIED");
            return deny("indicadoresDe");
        }
        return done("indicadoresDe", id, summary(id));
    }

    @Tool("Os subordinados diretos de UMA pessoa, com estado e contagens. Só devolve quem o utilizador pode consultar.")
    public String subordinadosDe(@P("Identificador, id ou nome da pessoa") String pessoa) {
        Long id = resolve(pessoa);
        if (id == null) {
            audit("subordinadosDe", null, "DENIED");
            return deny("subordinadosDe");
        }
        Set<Long> reports = scopes.directReportsOf(id).stream().filter(scope::canView).collect(Collectors.toSet());
        if (reports.isEmpty()) {
            return done("subordinadosDe", id, Map.of("subordinados", List.of(), "nota", "Sem subordinados diretos visíveis para si."));
        }
        return done("subordinadosDe", id, lines(reports, null));
    }

    // ================================================================ interno

    private Long resolve(String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        Long id = ps.idOfAlias(ref);
        if (id == null && !ps.external()) {
            String t = ref.trim();
            if (t.matches("\\d{1,9}")) {
                id = Long.parseLong(t);
            } else {
                List<Employee> m = match(t);
                id = m.size() == 1 ? m.get(0).getEmployeeId() : null;   // ambíguo = não resolve (o modelo deve pedir que se especifique)
            }
        }
        return id != null && scope.canView(id) ? id : null;
    }

    /** Correspondência por nome sem acentos: o texto inteiro, ou todas as suas palavras, dentro do escopo. */
    private List<Employee> match(String text) {
        String q = IntentRouter.normalize(text);
        if (q.length() < 3) {
            return List.of();
        }
        List<String> words = List.of(q.split(" "));
        return people.stream().filter(e -> scope.canView(e.getEmployeeId())).filter(e -> {
            String n = IntentRouter.normalize(e.getFullName());
            return n.equals(q) || n.contains(q) || words.stream().allMatch(n::contains);
        }).toList();
    }

    private Map<String, Object> summary(Long id) {
        EmployeeDetail d = scope.all() ? compliance.employee(session, id) : compliance.employeeIn(scope.ids(), id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pessoa", ps.label(id, d.fullName() == null ? nameOf(id) : d.fullName()));
        m.put("estado", label(d.status()));
        m.put("dataReferencia", d.referenceDate());
        List<Obligation> pending = d.obligations().stream().filter(AssistantGuidance::isPending).toList();
        m.put("obrigacoes", d.obligations().size());
        m.put("conformes", d.obligations().stream().filter(o -> o.compliance() == ComplianceStatus.COMPLIANT).count());
        m.put("emRisco", pending.stream().filter(o -> o.compliance() == ComplianceStatus.AT_RISK).count());
        m.put("emAtraso", pending.stream().filter(o -> o.compliance() == ComplianceStatus.NON_COMPLIANT).count());
        m.put("pendentes", pending.stream().limit(MAX_PENDING).map(o -> {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("titulo", SafeText.cleanText(o.title(), warnings, "title"));
            p.put("prazo", o.targetDate());
            p.put("situacaoDoPrazo", situation(o.daysToTarget()));
            p.put("estado", label(o.compliance()));
            return p;
        }).toList());
        if (pending.size() > MAX_PENDING) {
            m.put("pendentesNaoMostrados", pending.size() - MAX_PENDING);
        }
        return m;
    }

    private Map<String, Object> lines(Set<Long> ids, String estado) {
        EmployeeStatus wanted = parse(estado);
        List<EmployeeLine> all = compliance.linesIn(ids).stream().filter(l -> wanted == null || l.status() == wanted)
                .sorted(java.util.Comparator.comparingLong(EmployeeLine::nonCompliant).reversed().thenComparing(java.util.Comparator.comparingLong(EmployeeLine::atRisk).reversed())
                        .thenComparing(EmployeeLine::fullName)).toList();   // as mais graves primeiro: "quem tem mais atrasos" fica à cabeça
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", all.size());
        if (wanted != null) {
            m.put("estado", label(wanted));   // o total é «destas pessoas neste estado»: a guarda número-estado precisa disto
        }
        // contagens prontas por estado de PESSOA: o modelo não tem de contar (e a guarda número-estado valida contra elas)
        Map<String, Object> resumo = new LinkedHashMap<>();
        resumo.put("compliant", all.stream().filter(l -> l.status() == EmployeeStatus.COMPLIANT).count());
        resumo.put("atRisk", all.stream().filter(l -> l.status() == EmployeeStatus.AT_RISK).count());
        resumo.put("nonCompliant", all.stream().filter(l -> l.status() == EmployeeStatus.NON_COMPLIANT).count());
        m.put("resumoPorEstadoDaPessoa", resumo);
        // rankings já feitos: perguntas «quem tem mais…» não dependem de o modelo ordenar uma lista (um modelo pequeno erra)
        all.stream().max(java.util.Comparator.comparingLong(EmployeeLine::nonCompliant).thenComparing(EmployeeLine::fullName, java.util.Comparator.reverseOrder()))
                .filter(l -> l.nonCompliant() > 0).ifPresent(l -> m.put("pessoaComMaisObrigacoesEmAtraso", Map.of("pessoa", ps.label(l.employeeId(), l.fullName()), "obrigacoesEmAtraso", l.nonCompliant(),
                        "pessoasEmpatadasComEsteValor", all.stream().filter(x -> x.nonCompliant() == l.nonCompliant()).count())));   // há empate? o modelo deve dizê-lo
        all.stream().max(java.util.Comparator.comparingLong(EmployeeLine::atRisk).thenComparing(EmployeeLine::fullName, java.util.Comparator.reverseOrder()))
                .filter(l -> l.atRisk() > 0).ifPresent(l -> m.put("pessoaComMaisObrigacoesEmRisco", Map.of("pessoa", ps.label(l.employeeId(), l.fullName()), "obrigacoesEmRisco", l.atRisk(),
                        "pessoasEmpatadasComEsteValor", all.stream().filter(x -> x.atRisk() == l.atRisk()).count())));
        m.put("mostrados", Math.min(all.size(), MAX_LINES));   // o tamanho da lista também é um facto: o modelo pode dizê-lo sem o contar
        m.put("equipa", all.stream().limit(MAX_LINES).map(l -> {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("pessoa", ps.label(l.employeeId(), l.fullName()));
            p.put("estado", label(l.status()));
            p.put("obrigacoes", l.obligations());
            p.put("obrigacoesEmRisco", l.atRisk());
            p.put("obrigacoesEmAtraso", l.nonCompliant());
            p.put("proximoPrazo", l.nextDeadline());
            return p;
        }).toList());
        if (all.size() > MAX_LINES) {
            m.put("naoMostrados", all.size() - MAX_LINES);
        }
        return m;
    }

    private String nameOf(Long id) {
        Employee e = scopes.find(id);
        return e == null ? null : e.getFullName();
    }

    private static EmployeeStatus parse(String estado) {
        if (estado == null || estado.isBlank()) {
            return null;
        }
        String e = estado.trim().toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ');
        return switch (e) {
            case "compliant", "conforme" -> EmployeeStatus.COMPLIANT;
            case "at risk", "em risco" -> EmployeeStatus.AT_RISK;
            case "non compliant", "nao conforme", "não conforme" -> EmployeeStatus.NON_COMPLIANT;
            default -> null;
        };
    }

    static String label(EmployeeStatus s) {
        return switch (s) {
            case COMPLIANT -> "Compliant";
            case AT_RISK -> "At Risk";
            case NON_COMPLIANT -> "Non-Compliant";
            case UNRESOLVED -> "Unresolved";
            case NOT_APPLICABLE -> "Not Applicable";
        };
    }

    static String label(ComplianceStatus s) {
        return switch (s) {
            case COMPLIANT -> "Compliant";
            case AT_RISK -> "At Risk";
            case NON_COMPLIANT -> "Non-Compliant";
            default -> s.name();
        };
    }

    /** Um número negativo é fácil de ler ao contrário: o modelo recebe a situação por extenso. */
    static String situation(Long days) {
        if (days == null) {
            return "indisponível";
        }
        return days < 0 ? "EM ATRASO há " + (-days) + " dia(s)" : days == 0 ? "vence HOJE" : "faltam " + days + " dia(s)";
    }

    private String deny(String tool) {
        toolNames.add(tool);
        outputs.add(DENIED);
        return DENIED;
    }

    private String done(String tool, Long target, Object result) {
        String out;
        try {
            out = json.writeValueAsString(result);
        } catch (RuntimeException e) {
            out = DENIED;
        }
        toolNames.add(tool);
        outputs.add(out);
        audit(tool, target, "OK");
        return out;
    }

    private void audit(String tool, Long target, String outcome) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("tool", tool);
        d.put("role", session.role().name());
        d.put("outcome", outcome);
        d.put("targetEmployeeId", target);   // quem foi consultado: o trilho mostra o acesso a dados de uma pessoa, nunca o texto da pergunta
        d.put("external", ps.external());
        audit.record("ASSISTANT_TOOL", "assistant", tool, null, null, d);
    }
}
