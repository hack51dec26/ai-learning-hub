package com.klx.learninghub.assistant.service;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import lombok.extern.slf4j.Slf4j;

/**
 * Tenta o modelo principal (por exemplo o Claude) e, se ele falhar ou ficar sem resposta, repete no modelo LOCAL. O pedido repetido leva só as
 * mensagens e as ferramentas, nunca o nome do modelo nem parâmetros do principal (que o local não conheceria). Quem usa isto não sabe qual respondeu.
 */
@Slf4j
final class FallbackChatModel implements ChatModel {

    private final ChatModel primary;
    private final ChatModel fallback;
    private final String primaryName;

    FallbackChatModel(ChatModel primary, ChatModel fallback, String primaryName) {
        this.primary = primary;
        this.fallback = fallback;
        this.primaryName = primaryName;
    }

    @Override
    public ChatResponse doChat(ChatRequest request) {
        try {
            ChatResponse r = primary.chat(request);
            if (r != null && r.aiMessage() != null && (r.aiMessage().text() != null && !r.aiMessage().text().isBlank() || r.aiMessage().hasToolExecutionRequests())) {
                return r;
            }
            log.warn("O modelo {} devolveu uma resposta vazia; a usar o modelo local", primaryName);
        } catch (RuntimeException e) {
            log.warn("O modelo {} falhou ({}); a usar o modelo local", primaryName, e.getClass().getSimpleName());
        }
        ChatRequest.Builder b = ChatRequest.builder().messages(request.messages());
        if (request.toolSpecifications() != null && !request.toolSpecifications().isEmpty()) {
            b.parameters(ChatRequestParameters.builder().toolSpecifications(request.toolSpecifications()).build());
        }
        return fallback.chat(b.build());
    }
}
