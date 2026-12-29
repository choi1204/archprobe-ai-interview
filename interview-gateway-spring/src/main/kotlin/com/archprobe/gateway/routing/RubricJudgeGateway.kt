package com.archprobe.gateway.routing

import com.archprobe.gateway.domain.InterviewStage
import com.archprobe.gateway.domain.RubricEvaluation
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class JudgeRequest(
    val scenarioId: String,
    val stage: InterviewStage,
    val candidateAnswer: String,
)

enum class JudgeProviderRoute {
    LOCAL_VLLM_DISTILLED,
    FRONTIER_API_FALLBACK,
}

data class RoutedJudgeResponse(
    val evaluation: RubricEvaluation,
    val route: JudgeProviderRoute,
    val fallbackReason: String?,
)

fun interface JudgeBackendClient {
    fun evaluate(request: JudgeRequest): RubricEvaluation
}

class RubricJudgeGateway(
    private val localVllmClient: JudgeBackendClient,
    private val frontierFallbackClient: JudgeBackendClient,
    maxLocalInFlight: Int = 4,
    private val failureThreshold: Int = 3,
    private val openCooldown: Duration = Duration.ofSeconds(30),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val localSlots = Semaphore(maxLocalInFlight)
    private val consecutiveFailures = AtomicInteger(0)
    private val circuitOpenedUntil = AtomicReference<Instant?>(null)

    fun evaluateWithFallback(request: JudgeRequest): RoutedJudgeResponse {
        val now = clock.instant()
        val openedUntil = circuitOpenedUntil.get()
        if (openedUntil != null && now.isBefore(openedUntil)) {
            return RoutedJudgeResponse(
                evaluation = frontierFallbackClient.evaluate(request),
                route = JudgeProviderRoute.FRONTIER_API_FALLBACK,
                fallbackReason = "CIRCUIT_OPEN",
            )
        }

        if (!localSlots.tryAcquire()) {
            return RoutedJudgeResponse(
                evaluation = frontierFallbackClient.evaluate(request),
                route = JudgeProviderRoute.FRONTIER_API_FALLBACK,
                fallbackReason = "LOCAL_KV_QUEUE_SATURATED",
            )
        }

        try {
            val result = localVllmClient.evaluate(request)
            consecutiveFailures.set(0)
            circuitOpenedUntil.set(null)
            return RoutedJudgeResponse(
                evaluation = result,
                route = JudgeProviderRoute.LOCAL_VLLM_DISTILLED,
                fallbackReason = null,
            )
        } catch (ex: RuntimeException) {
            val failures = consecutiveFailures.incrementAndGet()
            if (failures >= failureThreshold) {
                circuitOpenedUntil.set(now.plus(openCooldown))
            }
            return RoutedJudgeResponse(
                evaluation = frontierFallbackClient.evaluate(request),
                route = JudgeProviderRoute.FRONTIER_API_FALLBACK,
                fallbackReason = "LOCAL_JUDGE_ERROR:${ex.javaClass.simpleName}",
            )
        } finally {
            localSlots.release()
        }
    }
}
