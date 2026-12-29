package com.archprobe.gateway

import com.archprobe.gateway.domain.*
import com.archprobe.gateway.engine.SessionStageMachine
import com.archprobe.gateway.service.DomainBoundaryCatalog
import com.archprobe.gateway.service.InterviewSessionService
import com.archprobe.gateway.service.InterviewSessionView
import com.archprobe.gateway.service.ScenarioCatalogService
import com.archprobe.gateway.service.TeachingScaleUpGuide
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
class TeachingModeSessionTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var sessionService: InterviewSessionService

    @Autowired
    private lateinit var catalogService: ScenarioCatalogService

    private val mvpAnswer = "단일 서버가 발급 요청을 받으면 DB에서 남은 수량을 확인하고 차감한 뒤 결과를 응답합니다."
    private val apiAnswer = "(userId, couponId) 유니크 제약과 멱등 키로 중복을 막고, 품절이면 409, 과다 요청이면 429 상태 코드를 반환합니다."
    private val hldAnswer = "Redis에서 수량을 차감하고 Kafka 비동기 큐로 DB 원장에 적재하며, 외부 API는 서킷브레이커와 타임아웃으로 격리합니다."
    private val deepDiveAnswer = "Outbox와 주기적 대사 배치로 Redis와 원장의 불일치를 찾아 재처리하고, 핫키는 샤딩과 로컬 캐시로 분산하며 외부 호출은 세마포어로 격리합니다."

    private fun startTeaching(): InterviewSessionView = sessionService.startSession(COUPON, SessionMode.TEACHING_SCALE_UP)

    private fun startSession(body: String) = mockMvc.post("/api/v1/sessions") {
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    private fun lastFollowup(view: InterviewSessionView) = view.turns.last().evaluation.followupQuestion

    @Test
    fun `티칭 모드는 MVP 질문과 유저 플로우로 시작한다`() {
        startSession("""{"scenarioId":"$COUPON","mode":"TEACHING_SCALE_UP"}""").andExpect {
            status { isCreated() }
            jsonPath("$.sessionMode") { value("TEACHING_SCALE_UP") }
            jsonPath("$.currentStage") { value("REQUIREMENTS") }
            jsonPath("$.currentPrompt") { value(startsWith("Step 1 (MVP · 동접 100명)")) }
            jsonPath("$.domainBoundary.userFlows[0]") { value(startsWith("1. 유저가 메인 진입 시")) }
        }
    }

    @Test
    fun `mode를 생략하면 기존 실전 면접으로 시작하고 알 수 없는 mode는 400이다`() {
        startSession("""{"scenarioId":"$COUPON"}""").andExpect {
            status { isCreated() }
            jsonPath("$.sessionMode") { value("INTERVIEW") }
            jsonPath("$.currentPrompt") { value(containsString("[1단계: 요구사항 확정]")) }
        }
        startSession("""{"scenarioId":"$COUPON","mode":"UNKNOWN"}""").andExpect { status { isBadRequest() } }
    }

    @Test
    fun `13개 문제 모두 번호가 이어지는 유저 플로우를 제공한다`() {
        mockMvc.get("/api/v1/scenarios").andExpect {
            jsonPath("$.length()") { value(13) }
            jsonPath("$[12].domainBoundary.userFlows[0]") { value(startsWith("1. ")) }
        }
        val flowsByScenario = catalogService.listScenarios().associate {
            it.scenarioId to DomainBoundaryCatalog.forScenario(it.scenarioId).userFlows
        }
        flowsByScenario.forEach { (scenarioId, flows) ->
            assertTrue(flows.size >= 3, scenarioId)
            flows.forEachIndexed { i, flow -> assertTrue(flow.startsWith("${i + 1}. "), "$scenarioId: $flow") }
        }
        assertEquals(13, flowsByScenario.values.distinct().size)
    }

    @Test
    fun `MVP에서 시작해 제약을 하나씩 추가하며 4단계를 완료한다`() {
        val started = startTeaching()
        val id = started.sessionId

        val api = sessionService.submitTurn(id, mvpAnswer, null)
        assertEquals(InterviewStage.API_CONTRACT, api.currentStage)
        assertTrue(api.currentPrompt.contains("유저가 10배 늘고"))
        // 워크벤치는 응답에서 다음 질문을 떼어 따로 보여주므로 원문이 그대로 들어 있어야 한다
        assertTrue(lastFollowup(api).endsWith(api.currentPrompt))

        val hld = sessionService.submitTurn(id, apiAnswer, null)
        assertEquals(InterviewStage.HIGH_LEVEL_DESIGN, hld.currentStage)
        assertTrue(hld.currentPrompt.contains("DB CPU가 95%"))

        // 말로는 서킷브레이커를 설명해도 보드의 외부 호출이 미보호면 통과하지 못한다
        val held = sessionService.submitTurn(id, hldAnswer, null)
        assertEquals(InterviewStage.HIGH_LEVEL_DESIGN, held.currentStage)
        assertFalse(held.turns.last().advanced)
        assertTrue(lastFollowup(held).startsWith("좋은 출발이에요"))

        val starter = started.whiteboard
        val scaledBoard = starter.copy(
            nodes = starter.nodes + listOf(
                WhiteboardNode("n-redis", "Redis Counter", NodeKind.CACHE, redundant = true),
                WhiteboardNode("n-kafka", "Issue Kafka", NodeKind.QUEUE, redundant = true),
                WhiteboardNode("n-db", "MySQL Ledger", NodeKind.DATABASE, redundant = true),
            ),
            edges = starter.edges.map { it.copy(hasTimeoutOrCb = true) } + listOf(
                WhiteboardEdge("n-svc", "n-redis", CallMode.SYNC, hasTimeoutOrCb = true),
                WhiteboardEdge("n-svc", "n-kafka", CallMode.ASYNC, hasTimeoutOrCb = false),
                WhiteboardEdge("n-kafka", "n-db", CallMode.ASYNC, hasTimeoutOrCb = false),
            ),
        )
        val deepDive = sessionService.submitTurn(id, hldAnswer, scaledBoard)
        assertEquals(InterviewStage.DEEP_DIVE, deepDive.currentStage)
        assertTrue(deepDive.currentPrompt.contains("Step 4 (장애·극한 상황)"))
        assertTrue(deepDive.currentPrompt.contains("핫 쿠폰"))

        val completed = sessionService.submitTurn(id, deepDiveAnswer, null)
        assertEquals(InterviewStage.COMPLETED, completed.currentStage)
        assertEquals(SessionMode.TEACHING_SCALE_UP, completed.sessionMode)
        assertEquals(5, completed.turns.size)
        assertTrue(lastFollowup(completed).contains("훌륭해요!"))

        // 비쿠폰 시나리오도 2단계 도메인 고유 질문(커서 페이지네이션)을 보존하는지 검증
        val feedStarted = sessionService.startSession("kr-global-feed-cache-stampede", SessionMode.TEACHING_SCALE_UP)
        val feedStage2 = sessionService.submitTurn(feedStarted.sessionId, mvpAnswer, null)
        assertEquals(InterviewStage.API_CONTRACT, feedStage2.currentStage)
        assertTrue(feedStage2.currentPrompt.contains("커서 페이지네이션"))
    }

    @Test
    fun `코칭 말투여도 과장 답변은 통과시키지 않는다`() {
        val view = sessionService.submitTurn(
            startTeaching().sessionId,
            "$mvpAnswer Kafka Exactly-Once를 쓰면 Redis와 MySQL도 100% 원자적으로 처리됩니다.",
            null,
        )
        assertEquals(InterviewStage.REQUIREMENTS, view.currentStage)
        assertTrue(view.turns.last().evaluation.bluffingDetected)
        assertTrue(lastFollowup(view).startsWith("많이 헷갈리는 지점이에요"))
    }

    @Test
    fun `Judge가 통과시켜도 화이트보드 블로커가 있으면 막힌 이유를 안내한다`() {
        val evaluation = RubricEvaluation(
            scenarioId = COUPON,
            stage = InterviewStage.HIGH_LEVEL_DESIGN,
            oralDepth = OralDepth.I4,
            evidenceGrade = EvidenceGrade.A,
            bluffingDetected = false,
            satisfiedCheckpoints = emptyList(),
            detectedGaps = emptyList(),
            nextProbeLens = ProbeLens.TRANSFER,
            stageGatePassed = true,
            followupQuestion = "완벽합니다.",
        )
        val board = catalogService.getScenario(COUPON).starterWhiteboard
        val transition = SessionStageMachine().applyTurn(InterviewStage.HIGH_LEVEL_DESIGN, evaluation, board)

        assertFalse(transition.advanced)
        assertTrue(TeachingScaleUpGuide.coach(evaluation, transition).followupQuestion.endsWith(transition.holdReason!!))
    }

    private companion object {
        const val COUPON = "kr-coupon-burst-isolation"
    }
}
