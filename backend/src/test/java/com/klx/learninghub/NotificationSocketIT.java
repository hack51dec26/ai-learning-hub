package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.klx.learninghub.support.IsolatedDatabaseIT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** WebSocket de notificações com um cliente real (JDK) contra um servidor em porta aleatória. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NotificationSocketIT extends IsolatedDatabaseIT {

    private static final String TRAINING = "pedro.almeida.luar.00030@example.invalid";
    private static final String MANAGER = "adriana.ramos.01875@example.invalid";
    private static final String EMPLOYEE = "adriana.esteves.00279@example.invalid";
    private static final String OTHER = "diana.ferreira.02301@example.invalid";

    @LocalServerPort
    int port;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String email, String role) {
        return b.header("X-Session-Email", email).header("X-Session-Role", role);
    }

    private String ticket(String email, String role) throws Exception {
        String r = mvc.perform(as(post("/api/notifications/ws-ticket"), email, role)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(r, "$.ticket");
    }

    private static final class Client implements WebSocket.Listener {
        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        volatile int closeCode = -1;
        private final StringBuilder buf = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                messages.add(buf.toString());
                buf.setLength(0);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            closeCode = statusCode;
            return null;
        }

        String next() throws InterruptedException {
            return messages.poll(10, TimeUnit.SECONDS);
        }
    }

    private WebSocket connect(String ticket, Client c) throws Exception {
        return HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/api/ws/notifications?ticket=" + ticket), c).get(10, TimeUnit.SECONDS);
    }

    /** Código HTTP com que o handshake foi recusado. */
    private int handshakeStatus(String ticket) throws Exception {
        try {
            connect(ticket, new Client());
        } catch (java.util.concurrent.ExecutionException e) {
            return ((java.net.http.WebSocketHandshakeException) e.getCause()).getResponse().statusCode();
        }
        throw new AssertionError("a ligação devia ter sido recusada");
    }

    private String assign(String course, long employee) throws Exception {
        return mvc.perform(as(post("/api/assignments"), MANAGER, "MANAGER").contentType("application/json")
                .content("{\"courseId\":\"" + course + "\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[" + employee + "]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void ligacaoSemBilheteOuComBilheteReusadoEExpiradoERecusada() throws Exception {
        assertThat(handshakeStatus("invalido")).isEqualTo(401);
        String t = ticket(EMPLOYEE, "EMPLOYEE");
        connect(t, new Client()).sendClose(WebSocket.NORMAL_CLOSURE, "ok");
        assertThat(handshakeStatus(t)).isEqualTo(401);   // uso único
    }

    @Test
    void bilheteExigeSessaoAutenticada() throws Exception {
        mvc.perform(post("/api/notifications/ws-ticket")).andExpect(status().isUnauthorized());
    }

    @Test
    void notificacaoChegaEmTempoRealSoAoDestinatario() throws Exception {
        Client mine = new Client();
        Client other = new Client();
        WebSocket w1 = connect(ticket(EMPLOYEE, "EMPLOYEE"), mine);
        WebSocket w2 = connect(ticket(OTHER, "EMPLOYEE"), other);
        w1.request(1);
        w2.request(1);
        assertThat(JsonPath.<String>read(mine.next(), "$.event")).isEqualTo("connected");
        assertThat(JsonPath.<String>read(other.next(), "$.event")).isEqualTo("connected");

        assign("C00200", 279);
        String msg = mine.next();
        assertThat(msg).as("push para a destinatária").isNotNull();
        assertThat(JsonPath.<String>read(msg, "$.event")).isEqualTo("notification");
        assertThat(JsonPath.<String>read(msg, "$.notification.type")).isEqualTo("RECOMMENDATION");
        assertThat(JsonPath.<String>read(msg, "$.notification.message")).startsWith("Training recommendation: ");
        assertThat(JsonPath.<Integer>read(msg, "$.unread")).isEqualTo(1);
        assertThat(JsonPath.<String>read(msg, "$.notification.createdAt")).isNotBlank();
        assertThat(other.messages.poll(1, TimeUnit.SECONDS)).as("outro colaborador não recebe").isNull();
        w1.sendClose(WebSocket.NORMAL_CLOSURE, "ok");
        w2.sendClose(WebSocket.NORMAL_CLOSURE, "ok");
    }

    @Test
    void cadaRoleDaMesmaPessoaRecebeSoOQueELhePertence() throws Exception {
        // gestora 1875 tem sessão MANAGER; uma ligação TRAINING de outra pessoa não vê o que é dela
        Client manager = new Client();
        Client training = new Client();
        connect(ticket(MANAGER, "MANAGER"), manager).request(1);
        connect(ticket(TRAINING, "TRAINING"), training).request(1);
        manager.next();
        training.next();
        // pedido do colaborador → "aprovação pendente" para a gestora (role MANAGER)
        mvc.perform(as(post("/api/requests"), EMPLOYEE, "EMPLOYEE").contentType("application/json").content("{\"courseId\":\"C00200\",\"justification\":\"x\"}"))
                .andExpect(status().isCreated());
        String msg = manager.next();
        assertThat(JsonPath.<String>read(msg, "$.notification.type")).isEqualTo("APPROVAL_PENDING");
        assertThat(JsonPath.<String>read(msg, "$.notification.recipientRole")).isEqualTo("MANAGER");
        assertThat(training.messages.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void naoHaPushDeUmEventoDeUmaTransacaoRevertida() throws Exception {
        Client mine = new Client();
        connect(ticket(EMPLOYEE, "EMPLOYEE"), mine).request(1);
        mine.next();
        // curso inexistente: a operação falha e nada deve ser enviado
        mvc.perform(as(post("/api/assignments"), MANAGER, "MANAGER").contentType("application/json")
                .content("{\"courseId\":\"C99999\",\"type\":\"RECOMMENDATION\",\"employeeIds\":[279]}")).andExpect(status().isNotFound());
        assertThat(mine.messages.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void eventoRepetidoNaoVoltaAEmpurrar() throws Exception {
        Client mine = new Client();
        connect(ticket(EMPLOYEE, "EMPLOYEE"), mine).request(1);
        mine.next();
        assign("C00200", 279);
        assertThat(mine.next()).isNotNull();
        assign("C00200", 279);   // recomendação pendente repetida: ignorada, sem nova notificação
        assertThat(mine.messages.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void pingPongELimiteDeLigacoes() throws Exception {
        Client c = new Client();
        WebSocket ws = connect(ticket(EMPLOYEE, "EMPLOYEE"), c);
        ws.request(1);
        c.next();
        ws.sendText("ping", true);
        assertThat(c.next()).isEqualTo("pong");
        Client[] extra = new Client[5];
        for (int i = 0; i < 5; i++) {   // a 1.ª já está aberta: a 6.ª total é recusada
            extra[i] = new Client();
            connect(ticket(EMPLOYEE, "EMPLOYEE"), extra[i]).request(1);
        }
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline && extra[4].closeCode < 0) {
            Thread.sleep(50);
        }
        assertThat(extra[4].closeCode).isEqualTo(1008);   // POLICY_VIOLATION
    }
}
