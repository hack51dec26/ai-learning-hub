package com.klx.learninghub.core.api;

import java.util.List;
import org.springframework.data.domain.Page;

/** Paginação estável para o frontend (não expõe a estrutura interna do Spring Data). */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> p) {
        return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }
}
