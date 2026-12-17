package com.mailpilot.audience.field.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustomFieldRepository extends JpaRepository<CustomField, UUID> {

    List<CustomField> findAllByOrderByPositionAscLabelAsc();

    Optional<CustomField> findByKey(String key);

    @Query("select f from CustomField f where lower(f.label) = lower(:label)")
    Optional<CustomField> findByLabel(@Param("label") String label);

    @Query("select coalesce(max(f.position), 0) from CustomField f")
    int lastPosition();
}
