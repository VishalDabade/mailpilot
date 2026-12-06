# 0007 — AWS as cloud provider

Status: Accepted (working default)

## Decision
AWS: SES (primary sending), RDS or Aurora for MySQL, ElastiCache for Redis, Amazon MQ for RabbitMQ
(or self-managed on EKS), S3 for assets, KMS for master keys, EKS for services.

## Consequences
Infrastructure as code targets AWS (Terraform). Provider-specific code stays behind interfaces
(`KeyEncryptionKeys`, sending provider adapters, storage).
