package com.archprobe.gateway

import com.archprobe.gateway.domain.NodeKind
import com.archprobe.gateway.service.ResumeScenarioGenerator
import org.hamcrest.Matchers.*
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
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

@SpringBootTest
@AutoConfigureMockMvc
class ResumeDrivenSessionTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    private val resume = """
        주문 결제 서버를 담당하며 피크 3,000 TPS 트래픽을 처리했습니다.
        Redis 캐시로 조회 응답을 800ms에서 120ms로 줄이고, Kafka와 Outbox 패턴으로 MySQL 원장 이벤트를 발행했습니다.
        외부 PG API 장애 전파를 막기 위해 서킷브레이커를 적용해 오류율을 85% 낮췄고 일 50만 건을 처리했습니다.
    """.trimIndent()

    private fun start(title: String, text: String) = mockMvc.post("/api/v1/sessions/resume-custom") {
        contentType = MediaType.APPLICATION_JSON
        content = objectMapper.writeValueAsString(
            mapOf("projectTitle" to title, "resumeText" to text, "targetLevel" to "Staff+ Backend (6년 차+)")
        )
    }

    private fun submit(sessionId: String, answer: String, whiteboard: Any? = null): JsonNode {
        val response = mockMvc.post("/api/v1/sessions/$sessionId/turns") {
            contentType = MediaType.APPLICATION_JSON
            content = objectMapper.writeValueAsString(mapOf("candidateAnswer" to answer, "whiteboard" to whiteboard))
        }.andExpect { status { isOk() } }.andReturn().response
        return objectMapper.readTree(response.getContentAsString(Charsets.UTF_8))
    }

    @Test
    fun `이력서로 만든 맞춤 세션이 4단계를 끝까지 진행한다`() {
        val response = start("결제 승인 플랫폼 개편", resume).andExpect {
            status { isCreated() }
            jsonPath("$.scenarioId") { value(startsWith("resume-")) }
            jsonPath("$.scenarioTitle") { value("결제 승인 플랫폼 개편") }
            jsonPath("$.targetLevel") { value("Staff+ Backend (6년 차+)") }
            jsonPath("$.currentStage") { value("REQUIREMENTS") }
            jsonPath("$.currentPrompt") { value(containsString("3,000 TPS")) }
            jsonPath("$.domainBoundary.domainTag") { value(startsWith("내 이력서")) }
            jsonPath("$.domainBoundary.peakMetric") { value(containsString("3,000 TPS")) }
            jsonPath("$.domainBoundary.latencyTarget") { value(containsString("120ms")) }
            jsonPath("$.latestFindings[?(@.code == 'UNGUARDED_EXTERNAL_SYNC_CALL')]") { isNotEmpty() }
        }.andReturn().response
        val session = objectMapper.readTree(response.getContentAsString(Charsets.UTF_8))
        val sessionId = session.get("sessionId").asString()

        val afterRequirements = submit(
            sessionId,
            "피크 3,000 TPS와 p99 120ms를 부하 테스트로 측정했고, 원장 정합성은 반드시 지키되 부가 조회는 폴백으로 대체합니다.",
        )
        assertEquals("API_CONTRACT", afterRequirements.get("currentStage").asString())
        assertEquals(session.get("domainBoundary"), afterRequirements.get("domainBoundary"))

        val afterApi = submit(sessionId, "Idempotency-Key 멱등 키와 유니크 제약으로 재시도를 막고, 처리 중이면 202, 충돌이면 409 응답을 반환합니다.")
        assertEquals("HIGH_LEVEL_DESIGN", afterApi.get("currentStage").asString())

        val hldAnswer = "MySQL 원장과 Outbox를 한 트랜잭션으로 저장하고 릴레이가 Kafka로 발행하며, 외부 PG 호출은 타임아웃과 서킷브레이커로 격리합니다."
        val held = submit(sessionId, hldAnswer)
        assertEquals("HIGH_LEVEL_DESIGN", held.get("currentStage").asString())

        val board = objectMapper.convertValue(session.get("whiteboard"), Map::class.java)
        val guardedBoard = board + ("edges" to (board["edges"] as List<*>).map { (it as Map<*, *>) + ("hasTimeoutOrCb" to true) })
        assertEquals("DEEP_DIVE", submit(sessionId, hldAnswer, guardedBoard).get("currentStage").asString())

        val completed = submit(
            sessionId,
            "PG 거래 조회 결과와 내부 원장을 주기적으로 대사하고 누락 건은 재처리합니다. 핫키는 로컬 캐시와 샤딩으로 분산하고 커넥션 풀은 PG별로 분리합니다.",
        )
        assertEquals("COMPLETED", completed.get("currentStage").asString())

        // 맞춤 시나리오는 고정 문제 목록에 섞이지 않는다
        mockMvc.get("/api/v1/scenarios").andExpect { jsonPath("$.length()") { value(13) } }
    }

    @Test
    fun `짧은 경험이나 빈 제목은 400을 반환한다`() {
        start("결제 플랫폼", "Redis를 썼습니다").andExpect { status { isBadRequest() } }
        start("결제 플랫폼", "짧은 글" + " ".repeat(50)).andExpect { status { isBadRequest() } }
        start("  ", resume).andExpect { status { isBadRequest() } }
    }

    @Test
    fun `비슷한 단어를 컴포넌트로 오인하지 않고 단일 DB를 취약점으로 남긴다`() {
        val generated = ResumeScenarioGenerator().generate(
            projectTitle = "사내 관리 도구",
            resumeText = "스프링 시큐리티로 권한을 관리하고 jpg 이미지를 업로드하는 기능과 화면을 개발했습니다.",
            targetLevel = "Mid-Level Backend (2~4년 차)",
        )
        val nodes = generated.blueprint.starterWhiteboard.nodes
        assertFalse(nodes.any { it.kind == NodeKind.QUEUE || it.kind == NodeKind.EXTERNAL_API || it.kind == NodeKind.CACHE })
        assertTrue(nodes.any { it.kind == NodeKind.DATABASE && !it.redundant })
        assertTrue(generated.domainBoundary.peakMetric.startsWith("수치 없음"))
    }
}
