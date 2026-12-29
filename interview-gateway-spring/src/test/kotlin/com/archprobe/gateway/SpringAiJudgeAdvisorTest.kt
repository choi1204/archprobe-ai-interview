package com.archprobe.gateway

import com.archprobe.gateway.ai.ArchProbeJudgeProperties
import com.archprobe.gateway.ai.SchemaValidationAdvisor
import com.archprobe.gateway.ai.SpringAiRubricJudgeClient
import com.archprobe.gateway.domain.EvidenceGrade
import com.archprobe.gateway.domain.InterviewStage
import com.archprobe.gateway.domain.OralDepth
import com.archprobe.gateway.domain.ProbeLens
import com.archprobe.gateway.routing.JudgeRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import tools.jackson.databind.ObjectMapper

@SpringBootTest
class SpringAiJudgeAdvisorTest {

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var springAiRubricJudgeClient: SpringAiRubricJudgeClient

    @Test
    fun `SchemaValidationAdvisor는 필수 키가 모두 있는 JSON만 통과시킨다`() {
        val advisor = SchemaValidationAdvisor(objectMapper, ArchProbeJudgeProperties(mode = "spring-ai", maxSchemaRetries = 2))
        val validJson = """
            {
              "oralDepth": "I3",
              "evidenceGrade": "A",
              "bluffingDetected": false,
              "satisfiedCheckpoints": ["멱등 키 설계"],
              "detectedGaps": ["핫키 샤딩"],
              "nextProbeLens": "FAILURE",
              "stageGatePassed": true,
              "followupQuestion": "특정 핫 쿠폰에 트래픽이 몰릴 때 완화책은 무엇인가요?"
            }
        """.trimIndent()

        assertTrue(advisor.isValidRubricJson(validJson))
        assertFalse(advisor.isValidRubricJson("""{"oralDepth":"I3"}"""))
        assertFalse(advisor.isValidRubricJson("not json at all"))
    }

    @Test
    fun `SpringAiRubricJudgeClient는 코드펜스가 섞인 JSON 응답도 RubricEvaluation으로 안전하게 파싱한다`() {
        val raw = """
            ```json
            {
              "oralDepth": "I4",
              "evidenceGrade": "E",
              "bluffingDetected": false,
              "satisfiedCheckpoints": ["Redis 원자 차감", "Outbox 대사"],
              "detectedGaps": [],
              "nextProbeLens": "TRANSFER",
              "stageGatePassed": true,
              "followupQuestion": "다음 단계로 넘어가겠습니다."
            }
            ```
        """.trimIndent()

        val eval = springAiRubricJudgeClient.parseEvaluation(
            rawText = raw,
            request = JudgeRequest(
                scenarioId = "kr-coupon-burst-isolation",
                stage = InterviewStage.DEEP_DIVE,
                candidateAnswer = "테스트 답변",
            ),
        )

        assertEquals(OralDepth.I4, eval.oralDepth)
        assertEquals(EvidenceGrade.E, eval.evidenceGrade)
        assertEquals(ProbeLens.TRANSFER, eval.nextProbeLens)
        assertTrue(eval.stageGatePassed)
        assertEquals(2, eval.satisfiedCheckpoints.size)
        assertFalse(eval.abstained)
        assertEquals(null, eval.abstainReason)
    }

    @Test
    fun `SpringAiRubricJudgeClient는 abstained 응답을 파싱하고 단계 통과를 강제로 끈다`() {
        fun parse(abstained: Boolean, reason: String) = springAiRubricJudgeClient.parseEvaluation(
            rawText = """
                {
                  "oralDepth": "I1",
                  "evidenceGrade": "U",
                  "bluffingDetected": false,
                  "nextProbeLens": "ANCHOR",
                  "stageGatePassed": true,
                  "followupQuestion": "구체적인 구조를 설명해 주세요.",
                  "abstained": $abstained,
                  "abstainReason": $reason
                }
            """.trimIndent(),
            request = JudgeRequest("kr-coupon-burst-isolation", InterviewStage.DEEP_DIVE, "음..."),
        )

        val held = parse(true, "\"INSUFFICIENT_SIGNAL\"")
        assertTrue(held.abstained)
        assertEquals("INSUFFICIENT_SIGNAL", held.abstainReason)
        assertFalse(held.stageGatePassed)

        val judged = parse(false, "null")
        assertFalse(judged.abstained)
        assertEquals(null, judged.abstainReason)
        assertTrue(judged.stageGatePassed)
    }
}
