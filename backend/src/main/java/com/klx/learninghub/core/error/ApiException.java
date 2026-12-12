package com.klx.learninghub.core.error;

import org.springframework.http.HttpStatus;

/** Erro de negócio/HTTP com código estável para o cliente. Convertido em ProblemDetail (RFC 9457). */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    /** 400: pedido malformado ou valor inválido. */
    public static final class BadRequest extends ApiException {
        public BadRequest(String message) {
            super(HttpStatus.BAD_REQUEST, "BAD_REQUEST", message);
        }

        public BadRequest(String code, String message) {
            super(HttpStatus.BAD_REQUEST, code, message);
        }
    }

    /** 401: sessão ausente ou utilizador desconhecido. */
    public static final class Unauthorized extends ApiException {
        public Unauthorized(String message) {
            super(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
        }
    }

    /** 403: sessão válida, mas sem permissão para o dado ou a ação. */
    public static final class Forbidden extends ApiException {
        public Forbidden(String message) {
            super(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
        }
    }

    /** 404: recurso inexistente (ou fora do escopo do utilizador, para não revelar a sua existência). */
    public static final class NotFound extends ApiException {
        public NotFound(String message) {
            super(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
        }
    }

    /** 422: violação de regra de negócio do FD. */
    public static final class BusinessRule extends ApiException {
        public BusinessRule(String code, String message) {
            super(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
        }
    }
}
