package com.klx.learninghub.activity.repository;

import com.klx.learninghub.activity.domain.PlatformAccess;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformAccessRepository extends JpaRepository<PlatformAccess, String> {

    List<PlatformAccess> findByEmployeeId(Long employeeId);
}
