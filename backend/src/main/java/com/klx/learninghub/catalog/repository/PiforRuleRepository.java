package com.klx.learninghub.catalog.repository;

import com.klx.learninghub.catalog.domain.PiforRule;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PiforRuleRepository extends JpaRepository<PiforRule, Integer> {

    @Query("select r from PiforRule r join fetch r.targetGroup order by r.priority asc")
    List<PiforRule> findAllOrdered();
}
