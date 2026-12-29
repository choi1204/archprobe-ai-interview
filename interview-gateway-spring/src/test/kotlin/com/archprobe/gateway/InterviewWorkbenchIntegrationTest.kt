package com.archprobe.gateway

import tools.jackson.databind.ObjectMapper
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post

@SpringBootTest
@AutoConfigureMockMvc
class InterviewWorkbenchIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Test
    fun `인터랙티브 화이트보드 워크벤치 정적 페이지 및 4단계 드로잉 피드백 루프가 정상 동작한다`() {
        // 1. 메인 화이트보드 워크벤치 UI 로드 확인
        mockMvc.get("/")
            .andExpect {
                status { isOk() }
            }

        mockMvc.get("/index.html")
            .andExpect {
                status { isOk() }
                content { string(containsString("ArchProbe AI")) }
                content { string(containsString("arch-svg")) }
            }

        // 2. 시나리오 카탈로그 조회
        mockMvc.get("/api/v1/scenarios")
            .andExpect {
                status { isOk() }
                jsonPath("$.length()") { value(13) }
                jsonPath("$[0].scenarioId") { value("kr-coupon-burst-isolation") }
            }

        // 3. 새 면접 세션 시작 (초기 보드에 미보호 외부 API 동기 호출 포함)
        val createRes = mockMvc.post("/api/v1/sessions") {
            contentType = MediaType.APPLICATION_JSON
            content = """{"scenarioId":"kr-coupon-burst-isolation"}"""
        }.andExpect {
            status { isCreated() }
            jsonPath("$.currentStage") { value("REQUIREMENTS") }
            jsonPath("$.latestFindings[?(@.code == 'UNGUARDED_EXTERNAL_SYNC_CALL')]") { isNotEmpty() }
        }.andReturn()

        val sessionId = objectMapper.readTree(createRes.response.contentAsString).get("sessionId").asString()

        // 4. 1단계(REQUIREMENTS) 통과 -> 2단계(API_CONTRACT) 이동
        mockMvc.post("/api/v1/sessions/$sessionId/turns") {
            contentType = MediaType.APPLICATION_JSON
            content = objectMapper.writeValueAsString(
                mapOf(
                    "candidateAnswer" to "피크 트래픽 8,000 RPS와 p99 250ms 이하를 목표로 하며, 쿠폰 초과 발급 0건 정합성을 지키되 장애 시 전시 배너는 폴백으로 가용성을 유지합니다."
                )
            )
        }.andExpect {
            status { isOk() }
            jsonPath("$.currentStage") { value("API_CONTRACT") }
        }

        // 5. 2단계(API_CONTRACT) 통과 -> 3단계(HIGH_LEVEL_DESIGN 화이트보드 설계) 진입
        mockMvc.post("/api/v1/sessions/$sessionId/turns") {
            contentType = MediaType.APPLICATION_JSON
            content = objectMapper.writeValueAsString(
                mapOf(
                    "candidateAnswer" to "(userId, couponId) 유니크 제약과 멱등 키를 헤더로 받고, 중복이나 품절 시 409/429 상태 코드와 기본값 폴백 응답을 반환합니다."
                )
            )
        }.andExpect {
            status { isOk() }
            jsonPath("$.currentStage") { value("HIGH_LEVEL_DESIGN") }
        }

        // 6. 3단계(HLD)에서 화이트보드의 미보호 외부 API 동기 호출을 방치한 채 제출하면 게이트가 차단되고 빨간색 타깃 엣지가 반환된다
        mockMvc.post("/api/v1/sessions/$sessionId/turns") {
            contentType = MediaType.APPLICATION_JSON
            content = objectMapper.writeValueAsString(
                mapOf(
                    "candidateAnswer" to "Redis 캐시에서 수량을 차감하고 Kafka 비동기 큐로 DB 원장에 적재하며 외부 API에는 서킷브레이커와 타임아웃을 겁니다."
                )
            )
        }.andExpect {
            status { isOk() }
            jsonPath("$.currentStage") { value("HIGH_LEVEL_DESIGN") }
            jsonPath("$.turns[2].advanced") { value(false) }
            jsonPath("$.latestFindings[?(@.targetEdgeTo == 'n-ext')]") { isNotEmpty() }
        }

        // 7. 화이트보드에서 실제로 Redis/Kafka/DB 노드를 그리고 외부 API 화살표에 서킷브레이커(hasTimeoutOrCb=true)를 켜서 다시 제출하면 DEEP_DIVE로 통과한다
        val fixedBoard = mapOf(
            "scenarioId" to "kr-coupon-burst-isolation",
            "nodes" to listOf(
                mapOf("id" to "n-client", "label" to "Mobile App", "kind" to "CLIENT", "redundant" to true, "x" to 70, "y" to 200),
                mapOf("id" to "n-svc", "label" to "Promotion Service", "kind" to "SERVICE", "redundant" to true, "x" to 320, "y" to 200),
                mapOf("id" to "n-redis", "label" to "Redis Counter", "kind" to "CACHE", "redundant" to true, "x" to 600, "y" to 90),
                mapOf("id" to "n-kafka", "label" to "Coupon Issue Kafka", "kind" to "QUEUE", "redundant" to true, "x" to 600, "y" to 210),
                mapOf("id" to "n-db", "label" to "MySQL Ledger", "kind" to "DATABASE", "redundant" to true, "x" to 850, "y" to 210),
                mapOf("id" to "n-ext", "label" to "External Benefit API", "kind" to "EXTERNAL_API", "redundant" to true, "x" to 600, "y" to 340),
            ),
            "edges" to listOf(
                mapOf("from" to "n-client", "to" to "n-svc", "callMode" to "SYNC", "hasTimeoutOrCb" to true),
                mapOf("from" to "n-svc", "to" to "n-redis", "callMode" to "SYNC", "hasTimeoutOrCb" to true),
                mapOf("from" to "n-svc", "to" to "n-kafka", "callMode" to "ASYNC", "hasTimeoutOrCb" to false),
                mapOf("from" to "n-kafka", "to" to "n-db", "callMode" to "ASYNC", "hasTimeoutOrCb" to false),
                mapOf("from" to "n-svc", "to" to "n-ext", "callMode" to "SYNC", "hasTimeoutOrCb" to true),
            )
        )

        mockMvc.post("/api/v1/sessions/$sessionId/turns") {
            contentType = MediaType.APPLICATION_JSON
            content = objectMapper.writeValueAsString(
                mapOf(
                    "candidateAnswer" to "화이트보드에 Redis 캐시 차감과 Kafka 비동기 큐 -> MySQL 원장 경로를 추가했고, 외부 API 동기 호출에 서킷브레이커와 타임아웃 폴백을 적용했습니다.",
                    "whiteboard" to fixedBoard,
                )
            )
        }.andExpect {
            status { isOk() }
            jsonPath("$.currentStage") { value("DEEP_DIVE") }
            jsonPath("$.turns[3].advanced") { value(true) }
        }

        // 8. 현직자 지인 클로즈드 알파 2종 피드백(턴별 질문 평가 + 종합 판정 보정) 홀드아웃 저장 확인
        mockMvc.post("/api/v1/sessions/$sessionId/feedback") {
            contentType = MediaType.APPLICATION_JSON
            content = """
                {
                  "turnRatings": [
                    {"turnIndex": 1, "probeQuality": "REALISTIC"},
                    {"turnIndex": 2, "probeQuality": "REALISTIC"}
                  ],
                  "finalCalibration": "AGREE"
                }
            """.trimIndent()
        }.andExpect {
            status { isOk() }
            jsonPath("$.acceptedNewRecord") { value(true) }
            jsonPath("$.evalOnlyHoldout") { value(true) }
            jsonPath("$.summary.totalSessions") { value(1) }
            jsonPath("$.summary.realisticProbeRate") { value(1.0) }
        }
    }
}
