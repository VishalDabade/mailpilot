package com.mailpilot.content.template.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmailSectionRepository extends JpaRepository<EmailSection, UUID> {

    List<EmailSection> findAllByOrderByNameAscIdAsc();
}
