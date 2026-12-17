package com.mailpilot.identity.account.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PermissionChangeRepository
        extends JpaRepository<PermissionChange, UUID>, JpaSpecificationExecutor<PermissionChange> {}
