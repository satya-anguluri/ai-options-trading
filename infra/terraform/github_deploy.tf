# Optional: an IAM role that GitHub Actions assumes through OpenID Connect to deploy this stack, so
# no AWS keys are stored in GitHub. Only jobs of github_repository running in github_environment
# can assume it; protect that environment with required reviewers so each deploy is approved.
#
# The role can change most of this stack, including IAM roles named after it, so treat approving a
# deploy like running `terraform apply` yourself.

data "aws_caller_identity" "current" {}

locals {
  github_deploy       = var.github_repository != null
  github_oidc_url     = "token.actions.githubusercontent.com"
  github_oidc_arn     = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:oidc-provider/${local.github_oidc_url}"
  github_role_name    = "${local.name}-github-deploy"
  github_role_pattern = "arn:aws:iam::${data.aws_caller_identity.current.account_id}:role/${local.name}-*"
}

resource "aws_iam_openid_connect_provider" "github" {
  count          = local.github_deploy && var.create_github_oidc_provider ? 1 : 0
  url            = "https://${local.github_oidc_url}"
  client_id_list = ["sts.amazonaws.com"]
}

data "aws_iam_policy_document" "github_assume" {
  count = local.github_deploy ? 1 : 0

  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]

    principals {
      type        = "Federated"
      identifiers = [local.github_oidc_arn]
    }

    condition {
      test     = "StringEquals"
      variable = "${local.github_oidc_url}:aud"
      values   = ["sts.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "${local.github_oidc_url}:sub"
      values   = ["repo:${coalesce(var.github_repository, "none/none")}:environment:${var.github_environment}"]
    }
  }
}

resource "aws_iam_role" "github_deploy" {
  count                = local.github_deploy ? 1 : 0
  name                 = local.github_role_name
  assume_role_policy   = data.aws_iam_policy_document.github_assume[0].json
  max_session_duration = 3600

  depends_on = [aws_iam_openid_connect_provider.github]

  lifecycle {
    precondition {
      condition     = var.terraform_state_bucket != null && var.terraform_lock_table != null
      error_message = "Deploying from GitHub needs terraform_state_bucket and terraform_lock_table."
    }
  }
}

data "aws_iam_policy_document" "github_deploy" {
  count = local.github_deploy ? 1 : 0

  statement {
    sid = "StackServices"
    actions = [
      "acm:*",
      "cloudwatch:*",
      "ec2:*",
      "ecr:*",
      "ecs:*",
      "elasticloadbalancing:*",
      "logs:*",
      "rds:*",
      "route53:*",
      "sns:*",
      "sts:GetCallerIdentity",
    ]
    resources = ["*"]
  }

  statement {
    sid       = "ReadIam"
    actions   = ["iam:Get*", "iam:List*"]
    resources = ["*"]
  }

  statement {
    sid = "StackRoles"
    actions = [
      "iam:AttachRolePolicy",
      "iam:CreateRole",
      "iam:DeleteRole",
      "iam:DeleteRolePolicy",
      "iam:DetachRolePolicy",
      "iam:PassRole",
      "iam:PutRolePolicy",
      "iam:TagRole",
      "iam:UntagRole",
      "iam:UpdateAssumeRolePolicy",
      "iam:UpdateRole",
    ]
    resources = [local.github_role_pattern]
  }

  statement {
    sid       = "GithubProvider"
    actions   = ["iam:*OpenIDConnectProvider*"]
    resources = [local.github_oidc_arn]
  }

  statement {
    sid       = "ServiceLinkedRoles"
    actions   = ["iam:CreateServiceLinkedRole"]
    resources = ["*"]

    condition {
      test     = "StringEquals"
      variable = "iam:AWSServiceName"
      values   = ["ecs.amazonaws.com", "rds.amazonaws.com", "elasticloadbalancing.amazonaws.com"]
    }
  }

  # RDS creates and rotates the database's own master secret.
  statement {
    sid       = "DatabaseSecret"
    actions   = ["secretsmanager:*"]
    resources = ["arn:aws:secretsmanager:${var.aws_region}:${data.aws_caller_identity.current.account_id}:secret:rds!*"]
  }

  statement {
    sid       = "DescribeSecrets"
    actions   = ["secretsmanager:DescribeSecret", "secretsmanager:ListSecrets"]
    resources = ["*"]
  }

  statement {
    sid       = "ManagedKeys"
    actions   = ["kms:CreateGrant", "kms:Decrypt", "kms:DescribeKey", "kms:Encrypt", "kms:GenerateDataKey*"]
    resources = ["*"]
  }

  statement {
    sid       = "TerraformState"
    actions   = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"]
    resources = ["arn:aws:s3:::${coalesce(var.terraform_state_bucket, "none")}/*"]
  }

  statement {
    sid       = "TerraformStateBucket"
    actions   = ["s3:ListBucket", "s3:GetBucketVersioning"]
    resources = ["arn:aws:s3:::${coalesce(var.terraform_state_bucket, "none")}"]
  }

  statement {
    sid       = "TerraformLock"
    actions   = ["dynamodb:DescribeTable", "dynamodb:GetItem", "dynamodb:PutItem", "dynamodb:DeleteItem"]
    resources = ["arn:aws:dynamodb:${var.aws_region}:${data.aws_caller_identity.current.account_id}:table/${coalesce(var.terraform_lock_table, "none")}"]
  }
}

resource "aws_iam_role_policy" "github_deploy" {
  count  = local.github_deploy ? 1 : 0
  name   = "deploy-stack"
  role   = aws_iam_role.github_deploy[0].id
  policy = data.aws_iam_policy_document.github_deploy[0].json
}
