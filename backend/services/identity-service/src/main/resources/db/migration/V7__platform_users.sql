-- Platform users (no company) are invited the same way as company people (module 1.4).
ALTER TABLE user_invitation MODIFY tenant_id BINARY(16) NULL COMMENT 'null for PLATFORM users';
