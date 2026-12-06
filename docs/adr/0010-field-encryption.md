# 0010 — Field encryption with JDK AES-GCM behind a KMS interface

Status: Accepted

## Context
Plan 9.6 names Google Tink or the AWS Encryption SDK for envelope encryption of ESP credentials,
SMTP passwords, DKIM keys, TOTP secrets, OAuth tokens and webhook secrets.

## Decision
`common-crypto` implements envelope encryption with the JDK (AES-256-GCM, random data key per
value, context bound as associated data) and keeps master keys behind `KeyEncryptionKeys`.
Development uses `LocalKeyEncryptionKeys` (keys from the secret store); production adds an AWS
KMS implementation. Tracking and unsubscribe links use `TokenSigner` (HMAC-SHA256, key version in
the first byte).

## Consequences
No extra crypto dependency; the stored format (`v1.<keyId>.<wrappedKey>.<ciphertext>`) is ours to
maintain. Rotation: add a key, make it active, re-wrap values flagged by `needsRewrap`.
