locals {
  name          = "aot-${var.environment}"
  app_port      = 8080
  db_name       = "options_trading"
  db_port       = 3306
  azs           = slice(data.aws_availability_zones.available.names, 0, 2)
  health_path   = "/actuator/health/readiness"
  inject_broker = var.paper_broker_secret_arn != null
}

data "aws_availability_zones" "available" {
  state = "available"
}
