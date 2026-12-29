package com.archprobe.gateway.service

import com.archprobe.gateway.domain.InterviewStage
import com.archprobe.gateway.domain.OralDepth
import com.archprobe.gateway.engine.SessionStageMachine
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScenarioCatalogServiceTest {

    private val catalog = ScenarioCatalogService()
    private val interviewStages = InterviewStage.entries.filter { it != InterviewStage.COMPLETED }.toSet()

    @Test
    fun `카탈로그의 시나리오 13개가 Python 시드 루브릭 ID와 정확히 일치한다`() {
        val scenarioIds = catalog.listScenarios().map { it.scenarioId }

        assertEquals(13, scenarioIds.size)
        assertEquals(readRuntimeData("seed_rubrics.json").map { it.get("scenario_id").asString() }, scenarioIds)
    }

    @Test
    fun `모든 시나리오가 4단계 프롬프트와 키워드 그룹 및 스타터 화이트보드를 갖춘다`() {
        catalog.listScenarios().forEach { bp ->
            val id = bp.scenarioId
            assertTrue(bp.title.isNotBlank() && bp.targetLevel.isNotBlank() && bp.problemBrief.isNotBlank(), id)

            assertEquals(interviewStages, bp.stagePrompts.keys, id)
            assertTrue(bp.stagePrompts.values.all { it.isNotBlank() }, id)

            assertEquals(interviewStages, bp.stageKeywordGroups.keys, id)
            bp.stageKeywordGroups.values.forEach { groups ->
                assertTrue(groups.isNotEmpty(), id)
                assertTrue(groups.all { (label, tokens) -> label.isNotBlank() && tokens.isNotEmpty() && tokens.none(String::isBlank) }, id)
            }

            assertTrue(bp.bluffingPatterns.isNotEmpty(), id)
            assertTrue(bp.bluffingPatterns.all { (label, tokens) -> label.isNotBlank() && tokens.isNotEmpty() }, id)

            val board = bp.starterWhiteboard
            val nodeIds = board.nodes.map { it.id }
            assertEquals(id, board.scenarioId)
            assertTrue(board.nodes.isNotEmpty() && board.edges.isNotEmpty(), id)
            assertEquals(nodeIds.size, nodeIds.toSet().size, id)
            assertTrue(board.edges.all { it.from in nodeIds && it.to in nodeIds }, id)
        }
    }

    @Test
    fun `신규 시나리오의 골든 케이스를 Python 기준과 동일하게 통과 또는 과장으로 판정한다`() {
        val newCases = readRuntimeData("golden_eval_cases.json").filter { it.get("case_id").asString() >= "eval-009" }
        assertEquals(20, newCases.size)

        newCases.forEach { case ->
            val caseId = case.get("case_id").asString()
            val result = catalog.evaluateTurnWithWhiteboard(
                scenarioId = case.get("scenario_id").asString(),
                stage = InterviewStage.valueOf(case.get("stage").asString()),
                candidateAnswer = case.get("candidate_answer").asString(),
                whiteboard = null,
            )

            assertEquals(case.get("expected_bluffing").asBoolean(), result.bluffingDetected, caseId)
            assertEquals(case.get("expected_stage_gate_passed").asBoolean(), result.stageGatePassed, "$caseId: ${result.detectedGaps}")
            if (result.stageGatePassed) {
                assertEquals(OralDepth.I4, result.oralDepth, caseId)
            }
        }
    }

    @Test
    fun `단계별 질문 문구를 그대로 답해도 과장으로 오탐하지 않는다`() {
        catalog.listScenarios().forEach { bp ->
            bp.stagePrompts.forEach { (stage, prompt) ->
                val result = catalog.evaluateTurnWithWhiteboard(bp.scenarioId, stage, prompt, null)
                assertFalse(result.bluffingDetected, "${bp.scenarioId}/$stage")
            }
        }
    }

    @Test
    fun `20자 미만의 짧은 답변은 판정을 보류하고 단계 진입을 차단한다`() {
        val scenarioId = "kr-coupon-burst-isolation"
        interviewStages.forEach { stage ->
            val result = catalog.evaluateTurnWithWhiteboard(scenarioId, stage, "  Redis 쓰면 됩니다" + " ".repeat(20), null)

            assertTrue(result.abstained, "$stage")
            assertEquals("INSUFFICIENT_SIGNAL", result.abstainReason)
            assertFalse(result.stageGatePassed)
            assertTrue(result.followupQuestion.contains("구체적으로"))

            // Judge가 통과 플래그를 잘못 켜도 보류 판정이면 진입하지 못한다
            val transition = SessionStageMachine().applyTurn(
                stage,
                result.copy(stageGatePassed = true, oralDepth = OralDepth.I4),
                catalog.getScenario(scenarioId).starterWhiteboard,
            )
            assertFalse(transition.advanced)
            assertEquals(stage, transition.currentStage)
            assertTrue(transition.holdReason!!.contains("보류"))
        }
    }

    @Test
    fun `정확히 20자인 답변부터는 보류하지 않고 판정한다`() {
        fun judge(length: Int) = catalog.evaluateTurnWithWhiteboard(
            "kr-coupon-burst-isolation", InterviewStage.REQUIREMENTS, "가".repeat(length), null,
        )
        assertTrue(judge(19).abstained)
        assertFalse(judge(20).abstained)
        assertEquals(null, judge(20).abstainReason)
    }

    private fun readRuntimeData(fileName: String): List<JsonNode> {
        val path = Path.of("..", "rubric-runtime", "src", "archprobe_ai", "data", fileName)
        return ObjectMapper().readTree(Files.readString(path)).toList()
    }
}
