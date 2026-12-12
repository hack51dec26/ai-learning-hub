package com.klx.learninghub.activity.service.imports;

import com.klx.learninghub.shared.domain.Provider;
import java.util.List;
import java.util.Map;

/** Contrato de um fornecedor: ficheiro, cabeçalhos obrigatórios e normalização de uma linha. */
public interface ProviderFormat {

    Provider provider();

    /** Valor de {@code activity_source} e de {@code import_batch.file_kind}. */
    String kind();

    char delimiter();

    /** Cabeçalhos que têm de existir; sem eles o ficheiro é recusado por inteiro. */
    List<String> requiredHeaders();

    /** Etiqueta do período coberto, retirada do nome do ficheiro. */
    String periodLabel(String fileName);

    ParsedRow parse(Map<String, String> row, String periodLabel);
}
