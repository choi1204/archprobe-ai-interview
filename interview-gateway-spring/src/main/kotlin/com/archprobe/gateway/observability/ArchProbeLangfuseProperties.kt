package com.archprobe.gateway.observability

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "archprobe.langfuse")
data class ArchProbeLangfuseProperties(
    val enabled: Boolean = false,
    val baseUrl: String = "http://localhost:3000",
    val publicKey: String = "",
    val secretKey: String = "",
) {
    fun isConfigured(): Boolean = enabled && publicKey.isNotBlank() && secretKey.isNotBlank()
}
