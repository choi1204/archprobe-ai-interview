package com.archprobe.gateway.ai

import org.slf4j.LoggerFactory
import org.springframework.ai.chat.client.ChatClientRequest
import org.springframework.ai.chat.client.ChatClientResponse
import org.springframework.ai.chat.client.advisor.api.CallAdvisor
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain
import org.springframework.core.Ordered
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/**
 * RubricEvaluation JSON Schema 검증 & 자동 보정 재시도 Advisor (Spring AI 2.1 CallAdvisor).
 * 모델 출력이 필수 키를 누락했거나 깨진 JSON이면 maxSchemaRetries 범위 내에서 재호출한다.
 */
@Component
class SchemaValidationAdvisor(
    private val objectMapper: ObjectMapper,
    private val properties: ArchProbeJudgeProperties,
) : CallAdvisor {

    private val log = LoggerFactory.getLogger(javaClass)

    private val requiredKeys = listOf(
        "oralDepth",
        "evidenceGrade",
        "bluffingDetected",
        "nextProbeLens",
        "stageGatePassed",
        "followupQuestion",
    )

    override fun getName(): String = "ArchProbeSchemaValidationAdvisor"

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 20

    override fun adviseCall(
        chatClientRequest: ChatClientRequest,
        callAdvisorChain: CallAdvisorChain,
    ): ChatClientResponse {
        var attempt = 0
        val maxAttempts = (properties.maxSchemaRetries.coerceAtLeast(0)) + 1
        var lastResponse: ChatClientResponse? = null

        while (attempt < maxAttempts) {
            attempt++
            val response = callAdvisorChain.nextCall(chatClientRequest)
            lastResponse = response
            val raw = response.chatResponse()?.result?.output?.text.orEmpty()
            if (isValidRubricJson(raw)) {
                return response
            }
            log.warn(
                "SchemaValidationAdvisor invalid JSON on attempt {}/{} (len={})",
                attempt,
                maxAttempts,
                raw.length,
            )
        }
        return lastResponse ?: error("SchemaValidationAdvisor received no response from advisor chain")
    }

    internal fun isValidRubricJson(raw: String): Boolean {
        val cleaned = extractJsonObject(raw) ?: return false
        return try {
            val node = objectMapper.readTree(cleaned)
            node.isObject && requiredKeys.all { node.has(it) }
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        fun extractJsonObject(raw: String): String? {
            val trimmed = raw.trim()
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return trimmed.substring(start, end + 1)
        }
    }
}
