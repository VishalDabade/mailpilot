package com.mailpilot.identity.account.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyEmailCopyRepository extends JpaRepository<CompanyEmailCopy, UUID> {}
