package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.assistant.service.Pseudonyms;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.repository.EmployeeRepository;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

/**
 * Provedor EXTERNO (Claude simulado, protocolo tool_use): tudo o que sai da aplicação tem de levar só aliases. Nenhum nome, e-mail ou id de pessoa
 * pode aparecer num corpo enviado ao modelo; a resposta que o utilizador recebe volta com os nomes.
 */
class AssistantPseudonymIT extends IsolatedDatabaseIT {

    private static final String MANAGER = "adriana.ramos.01875@example.invalid";
    private static final ConcurrentLinkedQueue<String> BODIES = new ConcurrentLinkedQueue<>();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpServer SERVER;

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVER.createContext("/v1/messages", ex -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                BODIES.add(body);
                String normalized = body.replaceAll("\"\\s*:\\s*", "\":");
                String content;
                String stop = "end_turn";
                if (normalized.contains("classificador de intenções")) {
                    content = "[{\"type\":\"text\",\"text\":" + JSON.writeValueAsString("{\"intent\":\"OPEN\",\"otherPerson\":false}") + "}]";
                } else if (normalized.contains("\"type\":\"tool_result\"")) {
                    content = "[{\"type\":\"text\",\"text\":\"Consultei os indicadores de PESSOA_A e da equipa.\"}]";
                } else {
                    Matcher m = Pattern.compile("PESSOA_[A-Z]+").matcher(normalized);
                    String alias = m.find() ? m.group() : "PESSOA_ZZ";
                    content = "[{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"indicadoresDe\",\"input\":{\"pessoa\":\"" + alias + "\"}}]";
                    stop = "tool_use";
                }
                byte[] out = ("{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-sonnet-5-5\",\"content\":" + content + ",\"stop_reason\":\"" + stop
                        + "\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("content-type", "application/json");
                ex.sendResponseHeaders(200, out.length);
                ex.getResponseBody().write(out);
                ex.close();
            });
            SERVER.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void ai(DynamicPropertyRegistry registry) {
        registry.add("klx.ai.enabled", () -> "true");
        registry.add("klx.ai.provider", () -> "anthropic");
        registry.add("klx.ai.anthropic.api-key", () -> "sk-ant-test-0000");
        registry.add("klx.ai.anthropic.base-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/v1/");
        registry.add("klx.ai.fallback-to-local", () -> "false");
        registry.add("klx.ai.timeout-seconds", () -> "10");
    }

    @Autowired
    EmployeeRepository employees;

    @BeforeEach
    void reset() {
        BODIES.clear();
    }

    @Test
    void nadaPessoalSaiParaOModeloExternoERespostaVoltaComOsNomes() throws Exception {
        String q = "Compara a Diana Ferreira (diana.ferreira.02301@example.invalid, colaborador 2301) com o resto da minha equipa";
        String r = mvc.perform(post("/api/assistant/ask").header("X-Session-Email", MANAGER).header("X-Session-Role", "MANAGER").contentType("application/json")
                .content("{\"question\":" + JSON.writeValueAsString(q) + "}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(r, "$.intent")).isEqualTo("OPEN_AGENT");
        assertThat(BODIES).isNotEmpty();
        String all = String.join("\n", BODIES);
        // nada de pessoal saiu: nem nome, nem e-mail, nem id
        assertThat(all).doesNotContain("Diana").doesNotContain("Ferreira").doesNotContain("diana.ferreira").doesNotContain("example.invalid").doesNotContain("2301");
        assertThat(all).contains("PESSOA_A");
        // o utilizador recebe o nome de volta, mas o alias nunca vaza para a resposta
        assertThat(JsonPath.<String>read(r, "$.answer")).contains("Diana Ferreira").doesNotContain("PESSOA_");
        assertThat(r).doesNotContain("PESSOA_");
    }

    @Test
    void mascaraNomesSemAcentosEIdentificaNomesAmbiguos() {
        List<Employee> all = employees.findAll();
        Employee a = all.stream().filter(e -> e.getEmployeeId() == 279L).findFirst().orElseThrow();   // Adriana Esteves
        String mail = a.getEmail() != null ? a.getEmail() : a.getEmailKlx();
        Employee b = all.stream().filter(e -> e.getEmployeeId() == 1875L).findFirst().orElseThrow();   // Adriana Ramos
        Pseudonyms ps = new Pseudonyms(true);
        String masked = ps.mask("Como esta a ADRIANA ESTEVES e o email " + mail + "?", List.of(a, b));
        assertThat(masked).doesNotContain("ESTEVES").doesNotContain(mail).contains("PESSOA_A");
        // «Adriana» sozinho serve a duas pessoas: não se escolhe uma
        assertThat(new Pseudonyms(true).mask("E a Adriana?", List.of(a, b))).contains(Pseudonyms.AMBIGUOUS).doesNotContain("PESSOA_");
        // com o modelo local não há troca nenhuma
        assertThat(new Pseudonyms(false).mask("Como esta a Adriana Esteves?", List.of(a, b))).isEqualTo("Como esta a Adriana Esteves?");
        // os aliases voltam a nomes, e PESSOA_10 não é confundido com PESSOA_1
        Pseudonyms p2 = new Pseudonyms(true);
        String l1 = p2.label(1L, "Um Nome");
                assertThat(l1).isEqualTo("PESSOA_A");
        Pseudonyms p3 = new Pseudonyms(true);
        for (long i = 1; i <= 27; i++) {
            p3.label(i, "Nome " + i);
        }
        assertThat(p3.label(27L, "Nome 27")).isEqualTo("PESSOA_AA");   // depois do Z vem AA
        assertThat(p3.unmask("PESSOA_AA e PESSOA_A")).isEqualTo("Nome 27 e Nome 1");   // o alias mais longo é trocado primeiro
        assertThat(p3.hasUnknownAlias("PESSOA_ZZZ")).isTrue();
    }
}
