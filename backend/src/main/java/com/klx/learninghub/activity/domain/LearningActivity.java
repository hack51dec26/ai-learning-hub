package com.klx.learninghub.activity.domain;

import com.klx.learninghub.shared.domain.Provider;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Atividade normalizada de IFCAM/LinkedIn/Pluralsight/Supplementary, com proveniência de linha.
 * <p>Tabela: learning_activity. Referências a outros módulos são por id (sem @ManyToOne).
 */
@Entity
@Table(name = "learning_activity")
@Getter
@Setter
@NoArgsConstructor
public class LearningActivity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long activityId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private ActivitySource source;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private Provider provider;

    private String sourceRecordId;

    @Column(nullable = false)
    private String rowFingerprint;

    private Long importBatchId;

    private Integer sourceRow;

    private String rawEmail;

    private Long employeeId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false)
    private IdentityStatus identityStatus = IdentityStatus.UNRESOLVED;

    private String providerContentId;

    private String groupingCode;

    private String courseId;

    private String contentName;

    private String contentType;

    private LocalDate registrationStart;

    private LocalDate registrationEnd;

    private Instant startedAt;

    private Instant lastAccessAt;

    private Instant completedAt;

    private LocalDate activityDate;

    private BigDecimal progressPercent;

    private BigDecimal observedHours;

    private BigDecimal estimatedHours;

    @Column(nullable = false)
    private boolean isCompleted = false;

    private String requestId;

    private String periodLabel;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String,Object> rawRecord;
}
