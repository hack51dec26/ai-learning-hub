package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.AppUserRole;
import com.klx.learninghub.people.domain.AppUserRoleId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRoleRepository extends JpaRepository<AppUserRole, AppUserRoleId> {
}
