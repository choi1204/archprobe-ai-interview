package com.archprobe.gateway.ai

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "archprobe.judge")
data class ArchProbeJudgeProperties(
    val mode: String = "deterministic",
    val maxSchemaRetries: Int = 2,
) {
    fun isSpringAiEnabled(): Boolean = mode.equals("spring-ai", ignoreCase = true)
}
