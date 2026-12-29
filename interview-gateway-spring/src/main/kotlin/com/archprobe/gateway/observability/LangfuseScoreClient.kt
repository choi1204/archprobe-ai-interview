package com.archprobe.gateway.observability

import com.archprobe.gateway.feedback.ExpertAlphaFeedbackRecord
import com.archprobe.gateway.feedback.ProbeQualityRating
import com.archprobe.gateway.service.InterviewSessionView
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.util.Base64

/**
 * 현직자 피드백 신호를 Langfuse Score API(`POST /api/public/scores`)로 best-effort 전송한다.
 * 전송 실패는 경고 로그만 남기고 피드백 HTTP 요청을 실패시키지 않는다.
 */
@Component
class LangfuseScoreClient(
    private val properties: ArchProbeLangfuseProperties,
    private val restClient: RestClient,
) {
    @Autowired
    constructor(
        properties: ArchProbeLangfuseProperties,
        restClientBuilder: ObjectProvider<RestClient.Builder>,
    ) : this(properties, restClientBuilder.getIfAvailable { RestClient.builder() }.build())

    private val log = LoggerFactory.getLogger(javaClass)

    fun publishFeedbackScores(session: InterviewSessionView, record: ExpertAlphaFeedbackRecord): Int {
        if (!properties.isConfigured()) return 0

        val traceIdByTurn = session.turns.associate { it.turnIndex to it.traceId }
        var sent = 0

        record.turnRatings.forEach { rating ->
            val traceId = traceIdByTurn[rating.turnIndex] ?: return@forEach
            val value = if (rating.probeQuality == ProbeQualityRating.REALISTIC) 1.0 else 0.0
            if (postScore(
                    mapOf(
                        "traceId" to traceId,
                        "name" to PROBE_QUALITY_SCORE,
                        "value" to value,
                        "dataType" to "NUMERIC",
                        "comment" to "turn=${rating.turnIndex}, scenario=${session.scenarioId}",
                    )
                )
            ) sent++
        }

        session.turns.lastOrNull()?.traceId?.let { traceId ->
            if (postScore(
                    mapOf(
                        "traceId" to traceId,
                        "name" to FINAL_CALIBRATION_SCORE,
                        "dataType" to "CATEGORICAL",
                        "value" to record.finalCalibration.name,
                        "stringValue" to record.finalCalibration.name,
                        "comment" to "session=${session.sessionId}, scenario=${session.scenarioId}",
                    )
                )
            ) sent++
        }
        return sent
    }

    private fun postScore(body: Map<String, Any>): Boolean =
        try {
            restClient.post()
                .uri(properties.baseUrl.trimEnd('/') + SCORES_PATH)
                .header(HttpHeaders.AUTHORIZATION, basicAuth())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity()
            true
        } catch (ex: Exception) {
            log.warn("Langfuse score 전송 실패 (name={}, traceId={}): {}", body["name"], body["traceId"], ex.message)
            false
        }

    private fun basicAuth(): String =
        "Basic " + Base64.getEncoder()
            .encodeToString("${properties.publicKey}:${properties.secretKey}".toByteArray(Charsets.UTF_8))

    companion object {
        const val SCORES_PATH = "/api/public/scores"
        const val PROBE_QUALITY_SCORE = "archprobe_probe_quality"
        const val FINAL_CALIBRATION_SCORE = "archprobe_final_calibration"
    }
}
