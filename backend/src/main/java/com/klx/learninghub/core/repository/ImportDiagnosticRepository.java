package com.klx.learninghub.core.repository;

import com.klx.learninghub.core.domain.DiagnosticSeverity;
import com.klx.learninghub.core.domain.ImportDiagnostic;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ImportDiagnosticRepository extends JpaRepository<ImportDiagnostic, Long> {

    @Query(value = """
            select d from ImportDiagnostic d left join fetch d.importBatch b
            where (cast(:batchId as long) is null or b.importBatchId = :batchId)
              and (cast(:severity as string) is null or d.severity = :severity)
              and (cast(:code as string) is null or d.code = :code)
              and (cast(:resolved as boolean) is null or d.resolved = :resolved)
            order by b.importBatchId desc, d.sourceRow asc, d.diagnosticId asc""",
            countQuery = """
            select count(d) from ImportDiagnostic d left join d.importBatch b
            where (cast(:batchId as long) is null or b.importBatchId = :batchId)
              and (cast(:severity as string) is null or d.severity = :severity)
              and (cast(:code as string) is null or d.code = :code)
              and (cast(:resolved as boolean) is null or d.resolved = :resolved)""")
    Page<ImportDiagnostic> search(@Param("batchId") Long batchId, @Param("severity") DiagnosticSeverity severity,
                                  @Param("code") String code, @Param("resolved") Boolean resolved, Pageable pageable);

    /** Resumo por código de um lote: linhas [code, severity, count]. */
    @Query("select d.code, d.severity, count(d) from ImportDiagnostic d where d.importBatch.importBatchId = :batchId group by d.code, d.severity")
    List<Object[]> summarize(@Param("batchId") Long batchId);

    /** Marca como resolvidos os diagnósticos de uma linha de um lote (ex.: identidade que passou a resolver). */
    @Modifying
    @Query("update ImportDiagnostic d set d.resolved = true where d.importBatch.importBatchId = :batchId "
            + "and d.sourceRow = :row and d.code in :codes and d.resolved = false")
    int markResolved(@Param("batchId") Long batchId, @Param("row") Integer row, @Param("codes") Collection<String> codes);
}
