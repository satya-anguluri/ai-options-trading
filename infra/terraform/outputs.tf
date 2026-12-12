output "load_balancer_dns_name" {
  description = "Point your DNS record (matching the certificate) at this name."
  value       = aws_lb.this.dns_name
}

output "app_url" {
  description = "Where the app is served when domain_name is set."
  value       = local.use_domain ? "https://${var.domain_name}" : null
}

output "ecr_repository_url" {
  description = "Push application images here."
  value       = aws_ecr_repository.app.repository_url
}

output "database_endpoint" {
  description = "RDS endpoint (private)."
  value       = aws_db_instance.this.address
}

output "database_master_secret_arn" {
  description = "Secrets Manager secret holding the RDS-managed master credentials."
  value       = aws_db_instance.this.master_user_secret[0].secret_arn
}

output "log_group" {
  description = "CloudWatch log group for application logs."
  value       = aws_cloudwatch_log_group.app.name
}

output "alarm_topic_arn" {
  description = "SNS topic that receives alarm notifications."
  value       = aws_sns_topic.alarms.arn
}

output "github_deploy_role_arn" {
  description = "Role GitHub Actions assumes to deploy; set it as the AWS_DEPLOY_ROLE_ARN variable."
  value       = local.github_deploy ? aws_iam_role.github_deploy[0].arn : null
}

output "container_image" {
  description = "The image last applied; pass it back with -var when applying from your machine."
  value       = var.container_image
}

output "ecs_cluster_name" {
  description = "ECS cluster that runs the app."
  value       = aws_ecs_cluster.this.name
}

output "ecs_service_name" {
  description = "ECS service that runs the app."
  value       = aws_ecs_service.app.name
}

output "task_definition_arn" {
  description = "Task definition revision the service should be running."
  value       = aws_ecs_task_definition.app.arn
}
