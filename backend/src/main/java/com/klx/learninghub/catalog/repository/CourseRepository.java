package com.klx.learninghub.catalog.repository;

import com.klx.learninghub.catalog.domain.Course;
import com.klx.learninghub.shared.domain.Provider;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CourseRepository extends JpaRepository<Course, String>, JpaSpecificationExecutor<Course> {

    Optional<Course> findByProviderAndProviderContentId(Provider provider, String providerContentId);

    @Query("select distinct c.category from Course c where c.category is not null order by c.category")
    List<String> findDistinctCategories();

    /** Linhas [providerContentId, courseId] de um fornecedor, para casar atividade importada com o catálogo. */
    @Query("select c.providerContentId, c.courseId from Course c where c.provider = :provider")
    List<Object[]> findContentIds(@Param("provider") Provider provider);
}
