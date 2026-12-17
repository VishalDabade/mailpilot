package com.mailpilot.audience.field.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StandardFormFieldRepository extends JpaRepository<StandardFormField, String> {

    List<StandardFormField> findAllByOrderByPositionAsc();

    @Query("select coalesce(max(f.position), 0) from StandardFormField f")
    int lastPosition();
}
