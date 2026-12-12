locals {
  name           = "aot-${var.environment}"
  app_port       = 8080
  db_name        = "options_trading"
  db_port        = 3306
  azs            = slice(data.aws_availability_zones.available.names, 0, 2)
  health_path    = "/actuator/health/readiness"
  inject_broker  = var.paper_broker_secret_arn != null
  inject_api     = var.api_bootstrap_secret_arn != null
  use_domain     = var.domain_name != null
  option_omega   = var.option_omega_secret_arn != null && local.use_domain # its callback needs the domain
  unusual_whales = var.unusual_whales_secret_arn != null

  # Bits added to the VPC prefix for each subnet. /16 to /19 VPCs keep the original 8, so their
  # subnets never change; smaller VPCs add fewer so every subnet is at least the /27 an ALB needs.
  subnet_newbits = min(8, 27 - tonumber(split("/", var.vpc_cidr)[1]))
}

data "aws_availability_zones" "available" {
  state = "available"
}
