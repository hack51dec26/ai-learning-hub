package com.klx.learninghub.assistant.service;

import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Fábrica ÚNICA dos modelos de linguagem do assistente, escolhidos por configuração (LangChain4j em ambos os casos):
 * <ul>
 *   <li>{@code ollama} (por defeito): modelo local; nada sai da máquina;</li>
 *   <li>{@code anthropic}: Claude pela API. A chave vem SÓ da variável de ambiente {@code ANTHROPIC_API_KEY} (nunca do código nem do git). Sem chave,
 *       o provedor degrada para o local e avisa no log. Se a chamada ao Claude falhar, repete no modelo local ({@code klx.ai.fallback-to-local}).</li>
 * </ul>
 * Dois papéis: {@link #fast} (classificar e explicar: Haiku) e {@link #agent} (perguntas livres com ferramentas: Sonnet). No Ollama é o mesmo modelo.
 * Os modelos Claude 5.5 rejeitam {@code temperature}/{@code top_p}/{@code top_k} (erro 400): por isso não se enviam; e o pensamento adaptativo gasta
 * {@code max_tokens}, por isso o teto do Claude tem folga sobre o do Ollama.
 */
@Slf4j
@Component
public class AiModels {

    public enum Provider { OLLAMA, ANTHROPIC }

    private final boolean enabled;
    private final Provider provider;
    private final boolean fallbackToLocal;
    private final String ollamaUrl;
    private final String ollamaModel;
    private final String anthropicKey;
    private final String anthropicUrl;
    private final String anthropicFast;
    private final String anthropicAgent;
    private final Duration timeout;
    private final Duration agentTimeout;

    public AiModels(@Value("${klx.ai.enabled:false}") boolean enabled,
                    @Value("${klx.ai.provider:ollama}") String provider,
                    @Value("${klx.ai.base-url:http://localhost:11434}") String ollamaUrl,
                    @Value("${klx.ai.model:qwen2.5:7b-instruct}") String ollamaModel,
                    @Value("${klx.ai.timeout-seconds:120}") long timeoutSeconds,
                    @Value("${klx.ai.anthropic.api-key:${ANTHROPIC_API_KEY:}}") String anthropicKey,
                    @Value("${klx.ai.anthropic.base-url:https://api.anthropic.com/v1/}") String anthropicUrl,
                    @Value("${klx.ai.anthropic.model:claude-haiku-5-5}") String anthropicFast,
                    @Value("${klx.ai.anthropic.agent-model:claude-sonnet-5-5}") String anthropicAgent,
                    @Value("${klx.ai.fallback-to-local:true}") boolean fallbackToLocal,
                    @Value("${klx.ai.agent-timeout-seconds:300}") long agentTimeoutSeconds) {
        this.enabled = enabled;
        Provider wanted = "anthropic".equalsIgnoreCase(provider == null ? "" : provider.trim()) ? Provider.ANTHROPIC : Provider.OLLAMA;
        boolean hasKey = anthropicKey != null && !anthropicKey.isBlank();
        if (enabled && wanted == Provider.ANTHROPIC && !hasKey) {
            log.warn("klx.ai.provider=anthropic mas ANTHROPIC_API_KEY está vazia: a usar o modelo local (Ollama)");
            wanted = Provider.OLLAMA;
        }
        this.provider = wanted;
        this.fallbackToLocal = fallbackToLocal;
        this.ollamaUrl = ollamaUrl;
        this.ollamaModel = ollamaModel;
        this.anthropicKey = anthropicKey == null ? "" : anthropicKey.trim();
        this.anthropicUrl = anthropicUrl;
        this.anthropicFast = anthropicFast;
        this.anthropicAgent = anthropicAgent;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.agentTimeout = Duration.ofSeconds(Math.max(timeoutSeconds, agentTimeoutSeconds));   // o agente faz várias idas ao modelo
        if (enabled) {
            log.info("Assistente de IA ligado: provedor {} (rápido: {}, agente: {}){}", this.provider, modelName(false), modelName(true),
                    this.provider == Provider.ANTHROPIC ? ", dados do escopo vão para a API da Anthropic" + (fallbackToLocal ? "; reserva local '" + ollamaModel + "'" : "")
                            : " em " + ollamaUrl + " (nada sai da máquina)");
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public Provider provider() {
        return provider;
    }

    /** O provedor fala com fora da máquina? O assistente usa isto para decidir o que pode enviar (pseudonimização). */
    public boolean external() {
        return enabled && provider == Provider.ANTHROPIC;
    }

    public String modelName(boolean agent) {
        return provider == Provider.ANTHROPIC ? (agent ? anthropicAgent : anthropicFast) : ollamaModel;
    }

    /** Modelo para classificar e explicar; {@code maxTokens} é o teto de saída pedido (o Claude recebe folga para o pensamento adaptativo). */
    public ChatModel fast(int maxTokens) {
        return build(false, maxTokens);
    }

    /** Modelo para perguntas livres com ferramentas. */
    public ChatModel agent(int maxTokens) {
        return build(true, maxTokens);
    }

    private ChatModel build(boolean agent, int maxTokens) {
        if (!enabled) {
            return null;
        }
        if (provider == Provider.OLLAMA) {
            return local(maxTokens, agent);
        }
        ChatModel claude = AnthropicChatModel.builder().apiKey(anthropicKey).baseUrl(anthropicUrl).modelName(modelName(agent))
                .maxTokens(Math.max(1024, maxTokens * 4)).timeout(agent ? agentTimeout : timeout).maxRetries(1).build();   // sem temperature/top_p/top_k: os modelos 5.5 devolvem 400
        return fallbackToLocal ? new FallbackChatModel(claude, local(maxTokens, agent), modelName(agent)) : claude;
    }

    private ChatModel local(int maxTokens, boolean agent) {
        return OllamaChatModel.builder().baseUrl(ollamaUrl).modelName(ollamaModel).temperature(0.0).seed(42).timeout(agent ? agentTimeout : timeout).numPredict(maxTokens).build();
    }
}
