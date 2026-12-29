package com.archprobe.gateway.service

import com.archprobe.gateway.ai.ArchProbeJudgeProperties
import com.archprobe.gateway.ai.SpringAiRubricJudgeClient
import com.archprobe.gateway.domain.*
import com.archprobe.gateway.engine.SessionStageMachine
import com.archprobe.gateway.engine.WhiteboardAuditFinding
import com.archprobe.gateway.engine.WhiteboardGraphAnalyzer
import com.archprobe.gateway.routing.JudgeProviderRoute
import com.archprobe.gateway.routing.JudgeRequest
import com.archprobe.gateway.routing.RubricJudgeGateway
import io.micrometer.tracing.Tracer
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class TurnRecord(
    val turnIndex: Int,
    val stageAtSubmission: InterviewStage,
    val stageAfterEvaluation: InterviewStage,
    val advanced: Boolean,
    val holdReason: String?,
    val candidateAnswer: String,
    val evaluation: RubricEvaluation,
    val whiteboardFindings: List<WhiteboardAuditFinding>,
    val judgeRoute: JudgeProviderRoute,
    val createdAt: Instant = Instant.now(),
    val traceId: String? = null,
)

data class InterviewSessionView(
    val sessionId: String,
    val scenarioId: String,
    val scenarioTitle: String,
    val targetLevel: String,
    val problemBrief: String,
    val domainBoundary: DomainBoundarySpec = DomainBoundaryCatalog.forScenario(scenarioId),
    val currentStage: InterviewStage,
    val currentPrompt: String,
    val whiteboard: WhiteboardGraph,
    val latestFindings: List<WhiteboardAuditFinding>,
    val deferredDeepDiveTopics: List<String>,
    val turns: List<TurnRecord>,
    val sessionMode: SessionMode = SessionMode.INTERVIEW,
)

@Service
class InterviewSessionService(
    private val catalogService: ScenarioCatalogService,
    private val resumeScenarioGenerator: ResumeScenarioGenerator,
    private val judgeProperties: ArchProbeJudgeProperties,
    private val springAiJudgeClient: SpringAiRubricJudgeClient,
    private val tracerProvider: ObjectProvider<Tracer>,
) {
    private val stageMachine = SessionStageMachine()
    private val boardAnalyzer = WhiteboardGraphAnalyzer()
    private val sessions = ConcurrentHashMap<String, MutableSessionState>()

    private data class MutableSessionState(
        val sessionId: String,
        val scenarioId: String,
        val mode: SessionMode,
        var currentStage: InterviewStage,
        var whiteboard: WhiteboardGraph,
        var latestFindings: List<WhiteboardAuditFinding>,
        var deferredTopics: List<String>,
        val turns: MutableList<TurnRecord> = mutableListOf(),
    )

    fun startSession(scenarioId: String, mode: SessionMode = SessionMode.INTERVIEW): InterviewSessionView =
        openSession(catalogService.getScenario(scenarioId), mode)

    fun startResumeCustomSession(
        projectTitle: String,
        resumeText: String,
        targetLevel: String,
    ): InterviewSessionView {
        require(projectTitle.isNotBlank()) { "프로젝트 제목을 입력해 주세요." }
        require(resumeText.trim().length >= MIN_RESUME_TEXT_LENGTH) {
            "프로젝트 경험을 ${MIN_RESUME_TEXT_LENGTH}자 이상 입력해 주세요."
        }
        val generated = resumeScenarioGenerator.generate(projectTitle, resumeText, targetLevel)
        DomainBoundaryCatalog.registerDynamic(generated.blueprint.scenarioId, generated.domainBoundary)
        catalogService.registerDynamicScenario(generated.blueprint)
        return openSession(generated.blueprint)
    }

    private fun openSession(bp: ScenarioBlueprint, mode: SessionMode = SessionMode.INTERVIEW): InterviewSessionView {
        val sessionId = "sess-" + UUID.randomUUID().toString().substring(0, 8)
        val initialFindings = boardAnalyzer.analyze(bp.starterWhiteboard)
        val state = MutableSessionState(
            sessionId = sessionId,
            scenarioId = bp.scenarioId,
            mode = mode,
            currentStage = InterviewStage.REQUIREMENTS,
            whiteboard = bp.starterWhiteboard,
            latestFindings = initialFindings,
            deferredTopics = emptyList(),
        )
        sessions[sessionId] = state
        return toView(state)
    }

    fun getSession(sessionId: String): InterviewSessionView {
        val state = sessions[sessionId]
            ?: throw IllegalArgumentException("존재하지 않는 세션입니다: $sessionId")
        return synchronized(state) { toView(state) }
    }

    fun submitTurn(
        sessionId: String,
        candidateAnswer: String,
        updatedWhiteboard: WhiteboardGraph?,
    ): InterviewSessionView {
        require(candidateAnswer.isNotBlank()) { "설계 설명 답변을 입력해 주세요." }
        val state = sessions[sessionId]
            ?: throw IllegalArgumentException("존재하지 않는 세션입니다: $sessionId")

        return synchronized(state) {
            val board = updatedWhiteboard?.copy(scenarioId = state.scenarioId) ?: state.whiteboard
            state.whiteboard = board
            val findings = boardAnalyzer.analyze(board)
            state.latestFindings = findings

            // 로컬 vLLM/Basalt Spring AI Judge 게이트웨이 경유 (deterministic 모드에서는 오프라인 루브릭 사용)
            val blueprint = blueprintFor(state)
            val deterministicEval: (JudgeRequest) -> RubricEvaluation = { req ->
                catalogService.evaluateTurnWithWhiteboard(
                    scenarioId = req.scenarioId,
                    stage = req.stage,
                    candidateAnswer = req.candidateAnswer,
                    whiteboard = board,
                    bp = blueprint,
                )
            }
            val gateway = RubricJudgeGateway(
                localVllmClient = { req ->
                    if (judgeProperties.isSpringAiEnabled()) {
                        springAiJudgeClient.evaluate(req, blueprint, board)
                    } else {
                        deterministicEval(req)
                    }
                },
                frontierFallbackClient = { req -> deterministicEval(req) },
            )

            val routed = gateway.evaluateWithFallback(
                JudgeRequest(
                    scenarioId = state.scenarioId,
                    stage = state.currentStage,
                    candidateAnswer = candidateAnswer,
                )
            )

            val transition = stageMachine.applyTurn(
                currentStage = state.currentStage,
                evaluation = routed.evaluation,
                whiteboard = board,
                deferredTopics = state.deferredTopics,
            )

            val evaluation = when (state.mode) {
                SessionMode.INTERVIEW -> routed.evaluation
                SessionMode.TEACHING_SCALE_UP -> TeachingScaleUpGuide.coach(routed.evaluation, transition, blueprint)
            }

            val turnRecord = TurnRecord(
                turnIndex = state.turns.size + 1,
                stageAtSubmission = transition.previousStage,
                stageAfterEvaluation = transition.currentStage,
                advanced = transition.advanced,
                holdReason = transition.holdReason,
                candidateAnswer = candidateAnswer,
                evaluation = evaluation,
                whiteboardFindings = findings,
                judgeRoute = routed.route,
                traceId = tracerProvider.ifAvailable?.currentSpan()?.context()?.traceId(),
            )

            state.currentStage = transition.currentStage
            state.deferredTopics = transition.deferredDeepDiveTopics
            state.turns += turnRecord
            toView(state)
        }
    }

    fun inspectWhiteboardOnly(whiteboard: WhiteboardGraph): List<WhiteboardAuditFinding> =
        boardAnalyzer.analyze(whiteboard)

    private fun blueprintFor(state: MutableSessionState): ScenarioBlueprint {
        val bp = catalogService.getScenario(state.scenarioId)
        return when (state.mode) {
            SessionMode.INTERVIEW -> bp
            SessionMode.TEACHING_SCALE_UP -> TeachingScaleUpGuide.adapt(bp)
        }
    }

    private fun toView(state: MutableSessionState): InterviewSessionView {
        val bp = blueprintFor(state)
        val prompt = if (state.currentStage == InterviewStage.COMPLETED) {
            "모든 단계가 완료되었습니다. 아키텍처 리포트와 화이트보드 피드백을 확인하고 현직자 판정 평가를 남겨 주세요."
        } else {
            bp.stagePrompts[state.currentStage].orEmpty()
        }
        return InterviewSessionView(
            sessionId = state.sessionId,
            scenarioId = state.scenarioId,
            scenarioTitle = bp.title,
            targetLevel = bp.targetLevel,
            problemBrief = bp.problemBrief,
            domainBoundary = DomainBoundaryCatalog.forScenario(state.scenarioId),
            currentStage = state.currentStage,
            currentPrompt = prompt,
            whiteboard = state.whiteboard,
            latestFindings = state.latestFindings,
            deferredDeepDiveTopics = state.deferredTopics,
            turns = state.turns.toList(),
            sessionMode = state.mode,
        )
    }

    private companion object {
        const val MIN_RESUME_TEXT_LENGTH = 30
    }
}
