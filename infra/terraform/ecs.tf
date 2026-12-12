resource "aws_cloudwatch_log_group" "app" {
  name              = "/ecs/${local.name}"
  retention_in_days = var.log_retention_days
}

resource "aws_ecs_cluster" "this" {
  name = local.name

  setting {
    name  = "containerInsights"
    value = "enabled"
  }
}

data "aws_iam_policy_document" "ecs_tasks_assume" {
  statement {
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

# Execution role: lets ECS pull the image, write logs and read exactly the secrets below.
resource "aws_iam_role" "execution" {
  name                 = "${local.name}-execution"
  assume_role_policy   = data.aws_iam_policy_document.ecs_tasks_assume.json
  permissions_boundary = local.app_boundary_arn
}

resource "aws_iam_role_policy_attachment" "execution_managed" {
  role       = aws_iam_role.execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

data "aws_iam_policy_document" "execution_secrets" {
  statement {
    actions   = ["secretsmanager:GetSecretValue"]
    resources = local.app_secret_arns
  }
}

resource "aws_iam_role_policy" "execution_secrets" {
  name   = "read-app-secrets"
  role   = aws_iam_role.execution.id
  policy = data.aws_iam_policy_document.execution_secrets.json
}

# Task role: the application's own AWS permissions. Empty until a story needs one (least privilege).
resource "aws_iam_role" "task" {
  name                 = "${local.name}-task"
  assume_role_policy   = data.aws_iam_policy_document.ecs_tasks_assume.json
  permissions_boundary = local.app_boundary_arn
}

locals {
  db_secret_arn = aws_db_instance.this.master_user_secret[0].secret_arn

  app_secret_arns = compact([
    local.db_secret_arn,
    var.paper_broker_secret_arn,
    var.api_bootstrap_secret_arn,
    var.option_omega_secret_arn,
    var.unusual_whales_secret_arn,
  ])

  base_secrets = [
    { name = "DB_USERNAME", valueFrom = "${local.db_secret_arn}:username::" },
    { name = "DB_PASSWORD", valueFrom = "${local.db_secret_arn}:password::" },
  ]

  broker_secrets = local.inject_broker ? [
    { name = "TRADING_PAPER_BROKER_KEY_ID", valueFrom = "${var.paper_broker_secret_arn}:key_id::" },
    { name = "TRADING_PAPER_BROKER_SECRET", valueFrom = "${var.paper_broker_secret_arn}:secret::" },
  ] : []

  api_secrets = local.inject_api ? [
    { name = "SECURITY_BOOTSTRAP_ADMIN_TOKEN_SHA256", valueFrom = "${var.api_bootstrap_secret_arn}:token_sha256::" },
  ] : []

  option_omega_secrets = local.option_omega ? [
    { name = "OPTION_OMEGA_TOKEN_KEY", valueFrom = "${var.option_omega_secret_arn}:token_key::" },
  ] : []

  unusual_whales_secrets = local.unusual_whales ? [
    { name = "UW_API_TOKEN", valueFrom = "${var.unusual_whales_secret_arn}:token::" },
  ] : []

  unusual_whales_environment = local.unusual_whales ? [
    { name = "UW_ENABLED", value = "true" },
    { name = "INTELLIGENCE_SCHEDULE_ENABLED", value = "true" },
    { name = "INTELLIGENCE_POOL_SIZE", value = tostring(var.intelligence_pool_size) },
  ] : []

  paper_trading_environment = var.paper_trading_enabled ? [
    { name = "PAPER_TRADING_ENABLED", value = "true" },
  ] : []

  option_omega_environment = local.option_omega ? [
    { name = "OPTION_OMEGA_ENABLED", value = "true" },
    { name = "OPTION_OMEGA_OAUTH_REDIRECT_URI", value = "https://${var.domain_name}/api/v1/option-omega/callback" },
  ] : []
}

resource "aws_ecs_task_definition" "app" {
  family                   = local.name
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"
  cpu                      = var.task_cpu
  memory                   = var.task_memory
  execution_role_arn       = aws_iam_role.execution.arn
  task_role_arn            = aws_iam_role.task.arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "X86_64"
  }

  container_definitions = jsonencode([{
    name      = "app"
    image     = var.container_image
    essential = true
    user      = "10001"

    portMappings = [{
      containerPort = local.app_port
      protocol      = "tcp"
    }]

    environment = concat([
      { name = "SPRING_PROFILES_ACTIVE", value = "aws" },
      { name = "TRADING_MODE", value = var.trading_mode },
      { name = "TRADING_LIVE_ENABLED", value = "false" },
      { name = "DB_URL", value = "jdbc:mysql://${aws_db_instance.this.address}:${local.db_port}/${local.db_name}?sslMode=REQUIRED" },
    ], local.option_omega_environment, local.unusual_whales_environment, local.paper_trading_environment)

    secrets = concat(local.base_secrets, local.broker_secrets, local.api_secrets, local.option_omega_secrets,
    local.unusual_whales_secrets)

    logConfiguration = {
      logDriver = "awslogs"
      options = {
        awslogs-group         = aws_cloudwatch_log_group.app.name
        awslogs-region        = var.aws_region
        awslogs-stream-prefix = "app"
      }
    }
  }])
}

resource "aws_ecs_service" "app" {
  name                              = local.name
  cluster                           = aws_ecs_cluster.this.id
  task_definition                   = aws_ecs_task_definition.app.arn
  desired_count                     = var.desired_count
  launch_type                       = "FARGATE"
  health_check_grace_period_seconds = 120

  # Paper trading keeps its simulated broker in the task's memory, so a deploy stops the old task
  # before starting the new one. Otherwise both would trade the same ledger for a while.
  deployment_minimum_healthy_percent = var.paper_trading_enabled ? 0 : 100
  deployment_maximum_percent         = var.paper_trading_enabled ? 100 : 200

  # Roll back automatically when a new task definition never becomes healthy.
  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  network_configuration {
    subnets          = var.use_nat_gateway ? aws_subnet.private[*].id : aws_subnet.public[*].id
    security_groups  = [aws_security_group.app.id]
    assign_public_ip = !var.use_nat_gateway
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.app.arn
    container_name   = "app"
    container_port   = local.app_port
  }

  depends_on = [aws_lb_listener.https]

  lifecycle {
    # A sign-in in progress lives in one task's memory, so its callback must reach that same task.
    precondition {
      condition     = !local.option_omega || var.desired_count == 1
      error_message = "Option Omega's browser sign-in needs desired_count = 1."
    }
    # Each task would run its own simulated paper broker and write the same ledger.
    precondition {
      condition     = !var.paper_trading_enabled || var.desired_count == 1
      error_message = "Paper trading inside the app needs desired_count = 1."
    }
    precondition {
      condition     = !var.paper_trading_enabled || local.unusual_whales
      error_message = "Paper trading needs unusual_whales_secret_arn for prices and ideas."
    }
  }
}
