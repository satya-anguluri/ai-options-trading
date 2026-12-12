variable "aws_region" {
  description = "AWS region to deploy into."
  type        = string
  default     = "us-east-1"
}

variable "environment" {
  description = "Short environment name, used in resource names (for example paper-dev)."
  type        = string

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{2,20}$", var.environment))
    error_message = "Use 3-21 lowercase letters, digits or hyphens."
  }
}

variable "trading_mode" {
  description = "Trading mode of this deployment. Only PAPER is accepted until live trading is separately authorized."
  type        = string
  default     = "PAPER"

  validation {
    condition     = var.trading_mode == "PAPER"
    error_message = "Only PAPER deployments are supported. Live trading needs its own recorded authorization (INT-013)."
  }
}

variable "vpc_cidr" {
  description = "CIDR block for the VPC, /16 to /23. Subnets are sized so the load balancer always has room."
  type        = string
  default     = "10.40.0.0/16"

  validation {
    condition = (
      can(cidrhost(var.vpc_cidr, 0)) &&
      tonumber(split("/", var.vpc_cidr)[1]) >= 16 &&
      tonumber(split("/", var.vpc_cidr)[1]) <= 23
    )
    error_message = "vpc_cidr must be a CIDR block from /16 to /23, so each subnet can be at least a /27."
  }
}

variable "use_nat_gateway" {
  description = "Run tasks in private subnets behind a NAT gateway (about $35 a month more). When false, tasks get a public address in the public subnets, and their security group still admits only the load balancer. The database stays private either way."
  type        = bool
  default     = false
}

variable "allowed_ingress_cidrs" {
  description = "CIDR blocks allowed to reach the load balancer over HTTPS. There is no open default."
  type        = list(string)
}

variable "certificate_arn" {
  description = "ACM certificate ARN for the HTTPS listener. Leave unset and set domain_name instead to have one issued."
  type        = string
  default     = null
}

variable "domain_name" {
  description = "Optional name the app is served at, such as app.example.com, inside a Route 53 hosted zone in this account. When set, a DNS-validated ACM certificate and an alias record to the load balancer are created."
  type        = string
  default     = null
}

variable "hosted_zone_name" {
  description = "Route 53 hosted zone that holds domain_name. Defaults to domain_name itself, which suits serving the app at the bare domain."
  type        = string
  default     = null
}

variable "container_image" {
  description = "Full image reference to run, ideally pinned by digest (repo@sha256:...)."
  type        = string
}

variable "desired_count" {
  description = "Number of application tasks."
  type        = number
  default     = 1
}

variable "task_cpu" {
  description = "Fargate task CPU units."
  type        = number
  default     = 512
}

variable "task_memory" {
  description = "Fargate task memory (MiB)."
  type        = number
  default     = 1024
}

variable "db_instance_class" {
  description = "RDS instance class."
  type        = string
  default     = "db.t4g.micro"
}

variable "db_allocated_storage" {
  description = "Initial RDS storage (GiB)."
  type        = number
  default     = 20
}

variable "db_max_allocated_storage" {
  description = "Upper bound for RDS storage autoscaling (GiB)."
  type        = number
  default     = 100
}

variable "db_backup_retention_days" {
  description = "Days of automated RDS backups (point-in-time restore window)."
  type        = number
  default     = 7

  validation {
    condition     = var.db_backup_retention_days >= 1
    error_message = "Automated backups must stay enabled."
  }
}

variable "db_multi_az" {
  description = "Run RDS in Multi-AZ mode."
  type        = bool
  default     = false
}

variable "paper_broker_secret_arn" {
  description = "Optional Secrets Manager ARN holding paper brokerage credentials as JSON {\"key_id\":..., \"secret\":...}. Created outside Terraform so no credential enters state."
  type        = string
  default     = null
}

variable "api_bootstrap_secret_arn" {
  description = "Optional Secrets Manager ARN holding JSON {\"token_sha256\":...}: the SHA-256 of the first admin API token. Created outside Terraform; the token itself is never stored anywhere."
  type        = string
  default     = null
}

variable "option_omega_secret_arn" {
  description = "Optional Secrets Manager ARN holding JSON {\"token_key\":...}: the base64 key that encrypts the stored Option Omega sign-in. Created outside Terraform. Setting it with domain_name turns Option Omega on with browser sign-in."
  type        = string
  default     = null
}

variable "unusual_whales_secret_arn" {
  description = "Optional Secrets Manager ARN holding JSON {\"token\":...}: the Unusual Whales API token. Created outside Terraform. Setting it turns on Unusual Whales data and the weekday market intelligence reports."
  type        = string
  default     = null

  validation {
    condition     = var.unusual_whales_secret_arn == null || can(regex("^arn:aws:secretsmanager:", var.unusual_whales_secret_arn))
    error_message = "unusual_whales_secret_arn must be a full Secrets Manager ARN, or left out."
  }
}

variable "intelligence_pool_size" {
  description = "The most tickers each market intelligence report prices, which bounds Unusual Whales requests."
  type        = number
  default     = 20
}

variable "paper_trading_enabled" {
  description = "Run the $5,000 and $15,000 paper portfolios inside the app on a simulated paper broker. Needs unusual_whales_secret_arn and desired_count = 1. Never reaches a broker."
  type        = bool
  default     = false
}

variable "alarm_email" {
  description = "Optional email address subscribed to alarm notifications."
  type        = string
  default     = null
}

variable "log_retention_days" {
  description = "CloudWatch Logs retention for application logs."
  type        = number
  default     = 30
}

variable "github_repository" {
  description = "Optional owner/name of the GitHub repository allowed to deploy this stack through GitHub Actions, such as satya-anguluri/ai-options-trading. When set, an IAM role it can assume through OpenID Connect is created."
  type        = string
  default     = null
}

variable "github_environment" {
  description = "GitHub environment whose jobs may assume the deploy role. Protect it with required reviewers."
  type        = string
  default     = "paper-dev"
}

variable "create_github_oidc_provider" {
  description = "Create the account's GitHub OpenID Connect provider. Set false when the account already has one."
  type        = bool
  default     = true
}

variable "terraform_state_bucket" {
  description = "S3 bucket holding this stack's Terraform state; the GitHub deploy role may read and write it."
  type        = string
  default     = null
}

variable "terraform_lock_table" {
  description = "DynamoDB table locking this stack's Terraform state; the GitHub deploy role may use it."
  type        = string
  default     = null
}
