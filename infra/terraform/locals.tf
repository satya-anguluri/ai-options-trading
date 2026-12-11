locals {
  name          = "aot-${var.environment}"
  app_port      = 8080
  db_name       = "options_trading"
  db_port       = 3306
  azs           = slice(data.aws_availability_zones.available.names, 0, 2)
  health_path   = "/actuator/health/readiness"
  inject_broker = var.paper_broker_secret_arn != null

  # Bits added to the VPC prefix so every subnet is a /24 (a /16 VPC adds 8, a /20 adds 4).
  subnet_newbits = 24 - tonumber(split("/", var.vpc_cidr)[1])
}

data "aws_availability_zones" "available" {
  state = "available"
}
