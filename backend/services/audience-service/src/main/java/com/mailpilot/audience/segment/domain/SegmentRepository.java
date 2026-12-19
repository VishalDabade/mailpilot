package com.mailpilot.audience.segment.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SegmentRepository extends JpaRepository<Segment, UUID>, JpaSpecificationExecutor<Segment> {

    /** A segment of {@code owner} with this name: names are unique per person (user-level isolation). */
    @Query("select s from Segment s where lower(s.name) = lower(:name) and s.createdBy = :owner")
    Optional<Segment> findByName(@Param("name") String name, @Param("owner") UUID owner);

    /** Segments by name, for pickers; {@code owner} limits them to one creator. */
    @Query("select s from Segment s where (:owner is null or s.createdBy = :owner) order by lower(s.name)")
    List<Segment> findAllByName(@Param("owner") UUID owner);
}
