package com.klx.learninghub.core.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Ficheiro importado. A carga inicial não gera notificações retroativas.
 * <p>Tabela: import_batch. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "import_batch")
@Getter
@Setter
@NoArgsConstructor
public class ImportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long importBatchId;

    @Column(nullable = false)
    private String fileName;

    @Column(nullable = false)
    private String fileKind;

    private String fileSha256;

    private Integer rowCount;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant importedAt;

    private Long importedBy;

    @Column(nullable = false)
    private boolean isInitialLoad = false;

    @Column(nullable = false)
    private String status = "completed";
}
