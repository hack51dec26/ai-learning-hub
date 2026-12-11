package com.klx.learninghub.ifcam.domain;

import jakarta.persistence.*;
import java.io.Serializable;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;


/** Chave composta de ifcam_directory_export. */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class IfcamDirectoryExportId implements Serializable {

    @Column(name = "run_id", nullable = false)
    private Long runId;

    @Column(name = "external_id", nullable = false)
    private String externalId;
}
