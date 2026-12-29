package com.archprobe.gateway

import com.archprobe.gateway.domain.*
import com.archprobe.gateway.engine.SessionStageMachine
import com.archprobe.gateway.feedback.*
import com.archprobe.gateway.routing.JudgeProviderRoute
import com.archprobe.gateway.routing.JudgeRequest
import com.archprobe.gateway.routing.RubricJudgeGateway
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArchProbeControlPlaneTest {

    private fun sampleEval(
        stage: InterviewStage,
        depth: OralDepth,
        passed: Boolean,
        bluffing: Boolean = false,
    ) = RubricEvaluation(
        scenarioId = "kr-coupon-burst-isolation",
        stage = stage,
        oralDepth = depth,
        evidenceGrade = EvidenceGrade.E,
        bluffingDetected = bluffing,
        satisfiedCheckpoints = listOf("기본 요구사항 확인"),
        detectedGaps = emptyList(),
        nextProbeLens = ProbeLens.FAILURE,
        stageGatePassed = passed,
        followupQuestion = "Redis 차감 직후 비동기 이벤트 발행이 실패하면 어떻게 복구하나요?",
    )

    @Test
    fun `과장 답변(Bluffing)이 감지되면 stageGatePassed가 true여도 다음 단계 진입을 차단한다`() {
        val machine = SessionStageMachine()
        val result = machine.applyTurn(
            currentStage = InterviewStage.API_CONTRACT,
            evaluation = sampleEval(InterviewStage.API_CONTRACT, OralDepth.I3, passed = true, bluffing = true),
        )
        assertFalse(result.advanced)
        assertEquals(InterviewStage.API_CONTRACT, result.currentStage)
    }

    @Test
    fun `HLD 단계에서 서킷브레이커 없는 외부 API 동기 호출이 화이트보드에 있으면 통과를 차단한다`() {
        val machine = SessionStageMachine()
        val riskyBoard = WhiteboardGraph(
            scenarioId = "kr-coupon-burst-isolation",
            nodes = listOf(
                WhiteboardNode("svc", "Exhibition Service", NodeKind.SERVICE, redundant = true),
                WhiteboardNode("redis", "Redis Cache", NodeKind.CACHE, redundant = false),
                WhiteboardNode("ext", "External Coupon API", NodeKind.EXTERNAL_API, redundant = true),
            ),
            edges = listOf(
                WhiteboardEdge("svc", "ext", CallMode.SYNC, hasTimeoutOrCb = false),
            ),
        )

        val blocked = machine.applyTurn(
            currentStage = InterviewStage.HIGH_LEVEL_DESIGN,
            evaluation = sampleEval(InterviewStage.HIGH_LEVEL_DESIGN, OralDepth.I3, passed = true),
            whiteboard = riskyBoard,
        )
        assertFalse(blocked.advanced)
        assertTrue(blocked.holdReason!!.contains("서킷브레이커"))

        val guardedBoard = riskyBoard.copy(
            edges = listOf(WhiteboardEdge("svc", "ext", CallMode.SYNC, hasTimeoutOrCb = true))
        )
        val passed = machine.applyTurn(
            currentStage = InterviewStage.HIGH_LEVEL_DESIGN,
            evaluation = sampleEval(InterviewStage.HIGH_LEVEL_DESIGN, OralDepth.I3, passed = true),
            whiteboard = guardedBoard,
        )
        assertTrue(passed.advanced)
        assertEquals(InterviewStage.DEEP_DIVE, passed.currentStage)
        // 단일 인스턴스 Redis SPOF 및 미연결/영속 원장 누락 경고는 차단이 아닌 DEEP_DIVE 심화 질문 대기열로 이관됨
        assertTrue(passed.deferredDeepDiveTopics.any { it.contains("단일 인스턴스") })
        assertTrue(passed.deferredDeepDiveTopics.any { it.contains("원장 복구") })
    }

    @Test
    fun `로컬 vLLM Judge 연속 실패 시 서킷브레이커가 열리고 상용 API 폴백으로 무중단 전환된다`() {
        val fixedClock = Clock.fixed(Instant.parse("2026-12-24T06:00:00Z"), ZoneOffset.UTC)
        var localCalls = 0
        val gateway = RubricJudgeGateway(
            localVllmClient = {
                localCalls++
                throw IllegalStateException("vLLM timeout > 300ms")
            },
            frontierFallbackClient = { req ->
                sampleEval(req.stage, OralDepth.I4, passed = true)
            },
            maxLocalInFlight = 2,
            failureThreshold = 2,
            openCooldown = Duration.ofSeconds(30),
            clock = fixedClock,
        )

        val req = JudgeRequest("kr-coupon-burst-isolation", InterviewStage.DEEP_DIVE, "대사 배치 및 서킷브레이커 적용")
        val r1 = gateway.evaluateWithFallback(req)
        val r2 = gateway.evaluateWithFallback(req)
        val r3 = gateway.evaluateWithFallback(req)

        assertEquals(JudgeProviderRoute.FRONTIER_API_FALLBACK, r1.route)
        assertEquals(JudgeProviderRoute.FRONTIER_API_FALLBACK, r2.route)
        assertEquals("CIRCUIT_OPEN", r3.fallbackReason)
        // 2회 실패 후 서킷이 열려 3번째 호출은 로컬 vLLM을 치지 않고 즉시 폴백
        assertEquals(2, localCalls)
    }

    @Test
    fun `현직자 알파 피드백은 홀드아웃 강제 및 세션 단위 멱등 집계를 보장한다`() {
        assertFailsWith<IllegalArgumentException> {
            ExpertAlphaFeedbackRecord(
                feedbackId = "fb-bad",
                sessionId = "s-0",
                scenarioId = "kr-coupon-burst-isolation",
                turnRatings = listOf(TurnProbeRating(1, ProbeQualityRating.REALISTIC)),
                finalCalibration = FinalJudgmentCalibration.AGREE,
                evalOnlyHoldout = false,
            )
        }

        val collector = ExpertCalibrationCollector()
        val first = ExpertAlphaFeedbackRecord(
            feedbackId = "fb-1",
            sessionId = "s-1",
            scenarioId = "kr-coupon-burst-isolation",
            turnRatings = listOf(
                TurnProbeRating(1, ProbeQualityRating.REALISTIC),
                TurnProbeRating(2, ProbeQualityRating.REALISTIC),
            ),
            finalCalibration = FinalJudgmentCalibration.AGREE,
        )
        val second = ExpertAlphaFeedbackRecord(
            feedbackId = "fb-2",
            sessionId = "s-2",
            scenarioId = "kr-global-feed-cache-stampede",
            turnRatings = listOf(
                TurnProbeRating(1, ProbeQualityRating.REALISTIC),
                TurnProbeRating(2, ProbeQualityRating.OFF_TARGET),
            ),
            finalCalibration = FinalJudgmentCalibration.TOO_LENIENT,
        )

        assertTrue(collector.recordIdempotent(first))
        assertFalse(collector.recordIdempotent(first)) // 중복 제출 무시
        assertTrue(collector.recordIdempotent(second))

        val summary = collector.summarize()
        assertEquals(2, summary.totalSessions)
        assertEquals(0.75, summary.realisticProbeRate)
        assertEquals(0.5, summary.judgmentAgreementRate)
        assertEquals(0.5, summary.tooLenientRate)
    }
}
