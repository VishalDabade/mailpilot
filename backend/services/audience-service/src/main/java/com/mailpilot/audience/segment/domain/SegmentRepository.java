package com.mailpilot.audience.segment.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SegmentRepository extends JpaRepository<Segment, UUID>, JpaSpecificationExecutor<Segment> {

    @Query("select s from Segment s where lower(s.name) = lower(:name)")
    Optional<Segment> findByName(@Param("name") String name);

    /** Every segment by name, for pickers. */
    @Query("select s from Segment s order by lower(s.name)")
    List<Segment> findAllByName();
}
