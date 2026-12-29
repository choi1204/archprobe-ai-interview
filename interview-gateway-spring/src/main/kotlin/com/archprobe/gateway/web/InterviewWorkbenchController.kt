package com.archprobe.gateway.web

import com.archprobe.gateway.domain.SessionMode
import com.archprobe.gateway.domain.WhiteboardGraph
import com.archprobe.gateway.engine.WhiteboardAuditFinding
import com.archprobe.gateway.feedback.*
import com.archprobe.gateway.observability.LangfuseScoreClient
import com.archprobe.gateway.service.InterviewSessionService
import com.archprobe.gateway.service.InterviewSessionView
import com.archprobe.gateway.service.ParsedResumeResponse
import com.archprobe.gateway.service.ResumePdfParserService
import com.archprobe.gateway.service.ScenarioCatalogService
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

data class ScenarioSummaryDto(
    val scenarioId: String,
    val title: String,
    val targetLevel: String,
    val problemBrief: String,
    val domainBoundary: com.archprobe.gateway.service.DomainBoundarySpec,
)

data class StartSessionRequest(
    val scenarioId: String,
    val mode: SessionMode = SessionMode.INTERVIEW,
)

data class StartResumeSessionRequest(
    val projectTitle: String,
    val resumeText: String,
    val targetLevel: String = "Senior Backend (4~6년 차)",
)

data class SubmitTurnRequest(
    val candidateAnswer: String,
    val whiteboard: WhiteboardGraph? = null,
)

data class SubmitFeedbackRequest(
    val turnRatings: List<TurnProbeRating>,
    val finalCalibration: FinalJudgmentCalibration,
)

data class SubmitFeedbackResponse(
    val acceptedNewRecord: Boolean,
    val evalOnlyHoldout: Boolean,
    val summary: AlphaCalibrationSummary,
    val langfuseScoresPublished: Int = 0,
)

@RestController
@RequestMapping("/api/v1")
class InterviewWorkbenchController(
    private val catalogService: ScenarioCatalogService,
    private val sessionService: InterviewSessionService,
    private val langfuseScoreClient: LangfuseScoreClient,
    private val resumePdfParserService: ResumePdfParserService,
) {
    private val feedbackCollector = ExpertCalibrationCollector()

    @GetMapping("/scenarios")
    fun listScenarios(): List<ScenarioSummaryDto> =
        catalogService.listScenarios().map {
            ScenarioSummaryDto(
                scenarioId = it.scenarioId,
                title = it.title,
                targetLevel = it.targetLevel,
                problemBrief = it.problemBrief,
                domainBoundary = com.archprobe.gateway.service.DomainBoundaryCatalog.forScenario(it.scenarioId),
            )
        }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    fun startSession(@RequestBody request: StartSessionRequest): InterviewSessionView =
        try {
            sessionService.startSession(request.scenarioId, request.mode)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }

    @PostMapping("/sessions/resume-custom")
    @ResponseStatus(HttpStatus.CREATED)
    fun startResumeCustomSession(@RequestBody request: StartResumeSessionRequest): InterviewSessionView =
        try {
            sessionService.startResumeCustomSession(
                projectTitle = request.projectTitle,
                resumeText = request.resumeText,
                targetLevel = request.targetLevel,
            )
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }

    @PostMapping("/resume/parse-pdf")
    fun parseResumePdf(@RequestParam("file") file: MultipartFile): ParsedResumeResponse =
        try {
            resumePdfParserService.parse(file.originalFilename.orEmpty(), file.bytes)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }

    @GetMapping("/sessions/{sessionId}")
    fun getSession(@PathVariable sessionId: String): InterviewSessionView =
        try {
            sessionService.getSession(sessionId)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, ex.message)
        }

    @PostMapping("/sessions/{sessionId}/turns")
    fun submitTurn(
        @PathVariable sessionId: String,
        @RequestBody request: SubmitTurnRequest,
    ): InterviewSessionView =
        try {
            sessionService.submitTurn(
                sessionId = sessionId,
                candidateAnswer = request.candidateAnswer,
                updatedWhiteboard = request.whiteboard,
            )
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }

    @PostMapping("/whiteboard/audit")
    fun auditWhiteboardOnly(@RequestBody graph: WhiteboardGraph): List<WhiteboardAuditFinding> =
        sessionService.inspectWhiteboardOnly(graph)

    @PostMapping("/sessions/{sessionId}/feedback")
    fun submitFeedback(
        @PathVariable sessionId: String,
        @RequestBody request: SubmitFeedbackRequest,
    ): SubmitFeedbackResponse {
        val session = try {
            sessionService.getSession(sessionId)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, ex.message)
        }
        val record = try {
            ExpertAlphaFeedbackRecord(
                feedbackId = "fb-" + UUID.randomUUID().toString().substring(0, 8),
                sessionId = session.sessionId,
                scenarioId = session.scenarioId,
                turnRatings = request.turnRatings,
                finalCalibration = request.finalCalibration,
                evalOnlyHoldout = true,
            )
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }
        val accepted = feedbackCollector.recordIdempotent(record)
        val published = if (accepted) langfuseScoreClient.publishFeedbackScores(session, record) else 0
        return SubmitFeedbackResponse(
            acceptedNewRecord = accepted,
            evalOnlyHoldout = true,
            summary = feedbackCollector.summarize(),
            langfuseScoresPublished = published,
        )
    }

    @GetMapping("/feedback/summary")
    fun getFeedbackSummary(): AlphaCalibrationSummary =
        feedbackCollector.summarize()
}
