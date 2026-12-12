package com.klx.learninghub.core.repository;

import com.klx.learninghub.core.domain.ImportBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportBatchRepository extends JpaRepository<ImportBatch, Long> {

    boolean existsByFileSha256AndFileKind(String fileSha256, String fileKind);

    Page<ImportBatch> findAllByOrderByImportedAtDescImportBatchIdDesc(Pageable pageable);
}
