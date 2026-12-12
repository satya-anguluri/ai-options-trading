# AWS infrastructure (Terraform)

One stack per environment. Only `PAPER` deployments are accepted (`trading_mode` is validated);
live trading needs its own recorded authorization first.

```
internet ──443──> ALB (public subnets, allowed CIDRs only, TLS 1.2+/1.3)
                   └──8080──> ECS Fargate tasks (public subnets, admit only the ALB)
                                ├──3306──> RDS MySQL 8.4 (private, encrypted, TLS required)
                                └──443───> AWS APIs, market data, broker APIs (direct)
```

| File | Resources |
| --- | --- |
| `network.tf` | VPC, public/private subnets in two AZs, optional NAT gateway, security groups (ALB → app → DB only) |
| `database.tf` | RDS MySQL 8.4: encrypted gp3 storage, automated backups (point-in-time restore), deletion protection, final snapshot, password generated and stored by RDS in Secrets Manager |
| `ecr.tf` | Immutable image tags, scan on push, keeps the last 30 images |
| `ecs.tf` | Cluster with Container Insights, task definition (non-root, secrets injected from Secrets Manager), service with deployment circuit breaker and automatic rollback |
| `alb.tf` | HTTPS-only listener, readiness health check on `/actuator/health/readiness` |
| `dns.tf` | Optional: a DNS-validated ACM certificate for `domain_name` and an alias record to the load balancer |
| `monitoring.tf` | SNS alarm topic and alarms for unhealthy targets, 5xx errors, app CPU, DB CPU and DB free storage |

## Deploy

By default tasks run in the public subnets with a public address and no NAT gateway, which saves
about $35 a month; their security group still admits only the load balancer, and the database stays
in the private subnets. Set `use_nat_gateway = true` to run tasks in the private subnets with no
public address, reaching the internet through one NAT gateway. Without a NAT, a task's outbound
address changes when it restarts, so a provider that requires a fixed source address needs the NAT.

1. Create an S3 bucket and DynamoDB table for state, then copy
   `environments/paper.backend.hcl.example` to `environments/paper.backend.hcl`.
2. Copy `environments/paper.tfvars.example` to `environments/paper.tfvars` and fill it in.
   Both copies are git-ignored.
   For HTTPS, either register a domain in Route 53 in this account and set `domain_name` (and
   `hosted_zone_name` when it is a subdomain, such as `trade.example.com` in `example.com`), or set
   `certificate_arn` to a certificate you already have. Exactly one of the two is accepted.
3. Optionally create a Secrets Manager secret with paper brokerage keys
   (`{"key_id": "...", "secret": "..."}`) and set `paper_broker_secret_arn`. Credentials are
   never passed through Terraform, so they never enter state.

The ECR repository is created by this same configuration, so on the very first deploy it is
empty and a task would have no image to start. Create the repository first, push the image, then
apply everything:

```bash
cd infra/terraform
terraform init -backend-config=environments/paper.backend.hcl
terraform apply -var-file=environments/paper.tfvars -target=aws_ecr_repository.app
# build and push the image to the ecr_repository_url output, then set container_image
# in paper.tfvars to that repository pinned by digest (repo@sha256:...)
terraform plan -var-file=environments/paper.tfvars
terraform apply -var-file=environments/paper.tfvars
```

To ship a new version, push the image to the ECR repository (`ecr_repository_url` output), set
`container_image` to the new digest and apply. Flyway migrates the database on startup.

### Option Omega

With `domain_name` set, create a secret holding `{"token_key": "<openssl rand -base64 32>"}` and set
`option_omega_secret_arn`. The task then starts with Option Omega on and its sign-in callback at
`https://<domain_name>/api/v1/option-omega/callback`; an admin signs in as `docs/option-omega.md`
describes. Keep the key: changing it means signing in again. A sign-in in progress is held in
one task's memory, so Option Omega needs `desired_count = 1`, and signing in during a deployment
(while two tasks run) may need a second try.

## Backups, restore and rollback

* **Application rollback:** a deployment whose tasks never pass the readiness check is rolled back
  automatically by the ECS circuit breaker. To roll back by hand, apply the previous image digest.
* **Database restore:** RDS keeps automated backups for `db_backup_retention_days` days. Restore
  to a point in time into a new instance (`aws rds restore-db-instance-to-point-in-time`), check
  it, then point `DB_URL` at it. Flyway migrations are forward-only; a schema rollback is a new
  migration.
* **Teardown:** deletion protection and a final snapshot are on. Turn protection off on purpose
  before destroying an environment.

## Known follow-ups (later stories)

* Continuous delivery from CI to AWS, a least-privilege database user for the application, and
  authentication on the API are part of INT-015.
