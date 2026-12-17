package com.mailpilot.audience.tag.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TagRepository extends JpaRepository<Tag, UUID> {

    List<Tag> findAllByOrderByNameAsc();

    @Query("select t from Tag t where lower(t.name) = lower(:name)")
    Optional<Tag> findByName(@Param("name") String name);
}
