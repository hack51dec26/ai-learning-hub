package com.klx.learninghub.ifcam.repository;

import com.klx.learninghub.ifcam.domain.IfcamDirectoryExport;
import com.klx.learninghub.ifcam.domain.IfcamDirectoryExportId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IfcamDirectoryExportRepository extends JpaRepository<IfcamDirectoryExport, IfcamDirectoryExportId> {
}
