package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.assistant.service.AiModels;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Provedor Claude (LangChain4j-Anthropic) contra um servidor simulado da Messages API: prova o que sai da aplicação (chave no cabeçalho, nunca no corpo,
 * sem temperature/top_p/top_k que os modelos 5.5 rejeitam) e que, se o Claude falhar, o assistente repete no modelo LOCAL sem partir a resposta.
 * Nenhuma chamada real à Anthropic: a chave é de teste.
 */
class AssistantAnthropicIT extends IsolatedDatabaseIT {

    private static final String KEY = "sk-ant-test-0000";
    private static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";

    record Captured(String path, String apiKey, String body) {
    }

    private static final ConcurrentLinkedQueue<Captured> CAPTURED = new ConcurrentLinkedQueue<>();
    private static volatile boolean claudeDown;
    private static final HttpServer SERVER;

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVER.createContext("/v1/messages", ex -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                CAPTURED.add(new Captured(ex.getRequestURI().getPath(), ex.getRequestHeaders().getFirst("x-api-key"), body));
                if (claudeDown) {
                    ex.sendResponseHeaders(529, -1);
                    ex.close();
                    return;
                }
                String text = body.contains("classificador de intenções") ? "{\\\"intent\\\":\\\"PENDING_MANDATORY\\\",\\\"otherPerson\\\":false}" : "Resposta do Claude simulado, sem valores novos.";
                byte[] out = ("{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-haiku-5-5\",\"content\":[{\"type\":\"text\",\"text\":\"" + text
                        + "\"}],\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":10,\"output_tokens\":5}}").getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("content-type", "application/json");
                ex.sendResponseHeaders(200, out.length);
                ex.getResponseBody().write(out);
                ex.close();
            });
            SERVER.createContext("/api/chat", ex -> {   // o modelo local (reserva)
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                CAPTURED.add(new Captured(ex.getRequestURI().getPath(), null, body));
                String text = body.contains("classificador de intenções") ? "{\\\"intent\\\":\\\"PENDING_MANDATORY\\\",\\\"otherPerson\\\":false}" : "Resposta do modelo local, sem valores novos.";
                byte[] out = ("{\"model\":\"qwen2.5:7b-instruct\",\"created_at\":\"2026-12-10T00:00:00Z\",\"message\":{\"role\":\"assistant\",\"content\":\"" + text
                        + "\"},\"done\":true,\"done_reason\":\"stop\"}").getBytes(StandardCharsets.UTF_8);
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
        String base = "http://127.0.0.1:" + SERVER.getAddress().getPort();
        registry.add("klx.ai.enabled", () -> "true");
        registry.add("klx.ai.provider", () -> "anthropic");
        registry.add("klx.ai.anthropic.api-key", () -> KEY);
        registry.add("klx.ai.anthropic.base-url", () -> base + "/v1/");
        registry.add("klx.ai.base-url", () -> base);   // o modelo local de reserva
        registry.add("klx.ai.model", () -> "qwen2.5:7b-instruct");
        registry.add("klx.ai.timeout-seconds", () -> "10");
    }

    @BeforeEach
    void reset() {
        CAPTURED.clear();
        claudeDown = false;
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b) {
        return b.header("X-Session-Email", EMPLOYEE).header("X-Session-Role", "EMPLOYEE");
    }

    private String ask(String q) throws Exception {
        return mvc.perform(as(post("/api/assistant/ask").contentType("application/json").content("{\"question\":\"" + q + "\"}"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void claudeRecebeAChaveNoCabecalhoESemParametrosDeAmostragem() throws Exception {
        String r = ask("Que formações obrigatórias tenho pendentes?");
        assertThat(JsonPath.<String>read(r, "$.explanation.status")).isEqualTo("OK");
        assertThat(JsonPath.<String>read(r, "$.explanation.text")).contains("Claude simulado");
        List<Captured> toClaude = CAPTURED.stream().filter(c -> c.path().equals("/v1/messages")).toList();
        assertThat(toClaude).hasSizeGreaterThanOrEqualTo(2);   // classificar + explicar
        assertThat(toClaude).allSatisfy(c -> {
            assertThat(c.apiKey()).isEqualTo(KEY);
            assertThat(c.body().replaceAll("\"\\s*:\\s*", "\":")).contains("\"model\":\"claude-haiku-5-5\"").doesNotContain("temperature").doesNotContain("top_p").doesNotContain("top_k");
            assertThat(c.body()).doesNotContain(KEY);   // a chave vai no cabeçalho, nunca no conteúdo
        });
        assertThat(CAPTURED).noneMatch(c -> c.path().equals("/api/chat"));   // com o Claude de pé, o local não é chamado
        assertThat(r).doesNotContain(KEY);
        assertThat(JsonPath.<String>read(r, "$.answer")).contains("pendente");   // a resposta oficial continua determinística
    }

    @Test
    void seOClaudeFalharORepetidoNoModeloLocalSemPartirAResposta() throws Exception {
        claudeDown = true;
        String r = ask("Que formações obrigatórias tenho pendentes?");
        assertThat(JsonPath.<String>read(r, "$.explanation.status")).isEqualTo("OK");
        assertThat(JsonPath.<String>read(r, "$.explanation.text")).contains("modelo local");
        List<Captured> local = CAPTURED.stream().filter(c -> c.path().equals("/api/chat")).toList();
        assertThat(local).isNotEmpty();
        assertThat(local).allSatisfy(c -> assertThat(c.body()).contains("qwen2.5:7b-instruct").doesNotContain("claude").doesNotContain(KEY));   // sem nome nem chave do principal
    }

    @Test
    void semChaveOProvedorClaudeDegradaParaOLocal() {
        var noKey = new AiModels(true, "anthropic", "http://localhost:1", "m", 1, "  ", "http://localhost:1/", "h", "s", true, 300);
        assertThat(noKey.provider()).isEqualTo(AiModels.Provider.OLLAMA);
        assertThat(noKey.external()).isFalse();
        var withKey = new AiModels(true, "anthropic", "http://localhost:1", "m", 1, KEY, "http://localhost:1/", "claude-haiku-5-5", "claude-sonnet-5-5", true, 300);
        assertThat(withKey.provider()).isEqualTo(AiModels.Provider.ANTHROPIC);
        assertThat(withKey.external()).isTrue();
        assertThat(withKey.modelName(true)).isEqualTo("claude-sonnet-5-5");
        assertThat(new AiModels(false, "anthropic", "http://localhost:1", "m", 1, KEY, "http://localhost:1/", "h", "s", true, 300).external()).isFalse();   // desligado: nada sai
    }
}
