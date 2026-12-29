package com.archprobe.gateway.observability

import com.archprobe.gateway.domain.*
import com.archprobe.gateway.feedback.ExpertAlphaFeedbackRecord
import com.archprobe.gateway.feedback.FinalJudgmentCalibration
import com.archprobe.gateway.feedback.ProbeQualityRating
import com.archprobe.gateway.feedback.TurnProbeRating
import com.archprobe.gateway.routing.JudgeProviderRoute
import com.archprobe.gateway.service.InterviewSessionView
import com.archprobe.gateway.service.TurnRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.util.Base64

class LangfuseScoreClientTest {

    private val enabledProps = ArchProbeLangfuseProperties(
        enabled = true,
        baseUrl = "http://langfuse.test/",
        publicKey = "pk-lf-test",
        secretKey = "sk-lf-test",
    )
    private val scoresUrl = "http://langfuse.test/api/public/scores"
    private val expectedAuth = "Basic " + Base64.getEncoder().encodeToString("pk-lf-test:sk-lf-test".toByteArray())

    private fun clientWithServer(props: ArchProbeLangfuseProperties): Pair<LangfuseScoreClient, MockRestServiceServer> {
        val builder = RestClient.builder()
        val server = MockRestServiceServer.bindTo(builder).build()
        return LangfuseScoreClient(props, builder.build()) to server
    }

    private fun turn(index: Int, traceId: String?) = TurnRecord(
        turnIndex = index,
        stageAtSubmission = InterviewStage.REQUIREMENTS,
        stageAfterEvaluation = InterviewStage.API_CONTRACT,
        advanced = true,
        holdReason = null,
        candidateAnswer = "answer-$index",
        evaluation = RubricEvaluation(
            scenarioId = "coupon",
            stage = InterviewStage.REQUIREMENTS,
            oralDepth = OralDepth.I2,
            evidenceGrade = EvidenceGrade.A,
            bluffingDetected = false,
            satisfiedCheckpoints = emptyList(),
            detectedGaps = emptyList(),
            nextProbeLens = ProbeLens.MECHANISM,
            stageGatePassed = true,
            followupQuestion = "q",
        ),
        whiteboardFindings = emptyList(),
        judgeRoute = JudgeProviderRoute.LOCAL_VLLM_DISTILLED,
        traceId = traceId,
    )

    private fun session(vararg turns: TurnRecord) = InterviewSessionView(
        sessionId = "sess-1",
        scenarioId = "coupon",
        scenarioTitle = "t",
        targetLevel = "L4",
        problemBrief = "b",
        currentStage = InterviewStage.COMPLETED,
        currentPrompt = "p",
        whiteboard = WhiteboardGraph("coupon", emptyList(), emptyList()),
        latestFindings = emptyList(),
        deferredDeepDiveTopics = emptyList(),
        turns = turns.toList(),
    )

    private val record = ExpertAlphaFeedbackRecord(
        feedbackId = "fb-1",
        sessionId = "sess-1",
        scenarioId = "coupon",
        turnRatings = listOf(
            TurnProbeRating(1, ProbeQualityRating.REALISTIC),
            TurnProbeRating(2, ProbeQualityRating.OFF_TARGET),
        ),
        finalCalibration = FinalJudgmentCalibration.TOO_LENIENT,
    )

    @Test
    fun `비활성화 또는 키 누락 시 전송하지 않고 0을 반환한다`() {
        listOf(
            enabledProps.copy(enabled = false),
            enabledProps.copy(publicKey = ""),
            enabledProps.copy(secretKey = " "),
        ).forEach { props ->
            val (client, server) = clientWithServer(props)
            assertEquals(0, client.publishFeedbackScores(session(turn(1, "trace-a")), record))
            server.verify()
        }
    }

    @Test
    fun `활성화 시 Basic Auth와 Score JSON 페이로드를 전송한다`() {
        val (client, server) = clientWithServer(enabledProps)
        server.expect(requestTo(scoresUrl))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedAuth))
            .andExpect(jsonPath("$.traceId").value("trace-a"))
            .andExpect(jsonPath("$.name").value("archprobe_probe_quality"))
            .andExpect(jsonPath("$.value").value(1.0))
            .andExpect(jsonPath("$.comment").value("turn=1, scenario=coupon"))
            .andRespond(withSuccess())
        server.expect(requestTo(scoresUrl))
            .andExpect(jsonPath("$.traceId").value("trace-b"))
            .andExpect(jsonPath("$.value").value(0.0))
            .andRespond(withSuccess())
        server.expect(requestTo(scoresUrl))
            .andExpect(header(HttpHeaders.AUTHORIZATION, expectedAuth))
            .andExpect(jsonPath("$.traceId").value("trace-b"))
            .andExpect(jsonPath("$.name").value("archprobe_final_calibration"))
            .andExpect(jsonPath("$.dataType").value("CATEGORICAL"))
            .andExpect(jsonPath("$.stringValue").value("TOO_LENIENT"))
            .andRespond(withSuccess())

        val sent = client.publishFeedbackScores(session(turn(1, "trace-a"), turn(2, "trace-b")), record)

        assertEquals(3, sent)
        server.verify()
    }

    @Test
    fun `traceId가 없는 턴은 건너뛴다`() {
        val (client, server) = clientWithServer(enabledProps)
        server.expect(requestTo(scoresUrl))
            .andExpect(jsonPath("$.traceId").value("trace-a"))
            .andRespond(withSuccess())

        // turn 2(마지막 턴)는 traceId 없음 → turn 1 점수만 전송, 최종 판정은 생략
        assertEquals(1, client.publishFeedbackScores(session(turn(1, "trace-a"), turn(2, null)), record))
        server.verify()
    }

    @Test
    fun `HTTP 실패는 예외 없이 삼키고 성공 건수만 반환한다`() {
        val (client, server) = clientWithServer(enabledProps)
        server.expect(ExpectedCount.times(3), requestTo(scoresUrl)).andRespond(withServerError())

        assertEquals(0, client.publishFeedbackScores(session(turn(1, "trace-a"), turn(2, "trace-b")), record))
        server.verify()
    }
}
