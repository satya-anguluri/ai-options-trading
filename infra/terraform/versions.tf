terraform {
  required_version = ">= 1.6.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }

  # State lives in S3. Supply bucket, key, region and lock table at init time:
  #   terraform init -backend-config=environments/paper.backend.hcl
  backend "s3" {}
}

provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = "ai-options-trading"
      Environment = var.environment
      TradingMode = var.trading_mode
      ManagedBy   = "terraform"
    }
  }
}
