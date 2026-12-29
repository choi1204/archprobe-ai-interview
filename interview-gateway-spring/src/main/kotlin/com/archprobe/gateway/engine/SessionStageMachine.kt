package com.archprobe.gateway.engine

import com.archprobe.gateway.domain.InterviewStage
import com.archprobe.gateway.domain.OralDepth
import com.archprobe.gateway.domain.RubricEvaluation
import com.archprobe.gateway.domain.WhiteboardGraph

data class StageTransitionResult(
    val previousStage: InterviewStage,
    val currentStage: InterviewStage,
    val advanced: Boolean,
    val holdReason: String?,
    val deferredDeepDiveTopics: List<String>,
)

class SessionStageMachine(
    private val whiteboardAnalyzer: WhiteboardGraphAnalyzer = WhiteboardGraphAnalyzer(),
) {

    fun applyTurn(
        currentStage: InterviewStage,
        evaluation: RubricEvaluation,
        whiteboard: WhiteboardGraph? = null,
        deferredTopics: List<String> = emptyList(),
    ): StageTransitionResult {
        if (currentStage == InterviewStage.COMPLETED) {
            return StageTransitionResult(
                previousStage = currentStage,
                currentStage = InterviewStage.COMPLETED,
                advanced = false,
                holdReason = "이미 종료된 면접 세션입니다.",
                deferredDeepDiveTopics = deferredTopics,
            )
        }

        require(evaluation.stage == currentStage) {
            "현재 단계($currentStage)와 Judge 평가 단계(${evaluation.stage})가 일치하지 않습니다."
        }

        // 과장 답변(Bluffing)이 감지되면 단계 통과 플래그와 무관하게 즉시 현재 단계에서 근거 압박
        if (evaluation.bluffingDetected) {
            return StageTransitionResult(
                previousStage = currentStage,
                currentStage = currentStage,
                advanced = false,
                holdReason = "검증되지 않은 가정을 확정 사실처럼 표현해(Bluffing) 원리 재검증이 필요합니다.",
                deferredDeepDiveTopics = deferredTopics,
            )
        }

        // Judge가 판정을 보류(ABSTAIN)하면 단계 통과 플래그와 무관하게 현재 단계에서 추가 설명을 요청
        if (evaluation.abstained) {
            return StageTransitionResult(
                previousStage = currentStage,
                currentStage = currentStage,
                advanced = false,
                holdReason = "답변에 판정할 근거가 부족해 평가를 보류했습니다. 설계를 더 구체적으로 설명해 주세요.",
                deferredDeepDiveTopics = deferredTopics,
            )
        }

        // HLD 단계는 화이트보드 제출 및 치명적 격리 누락 해소가 필수
        if (currentStage == InterviewStage.HIGH_LEVEL_DESIGN) {
            if (whiteboard == null) {
                return StageTransitionResult(
                    previousStage = currentStage,
                    currentStage = currentStage,
                    advanced = false,
                    holdReason = "HIGH_LEVEL_DESIGN 통과 전 아키텍처 화이트보드 제출이 필요합니다.",
                    deferredDeepDiveTopics = deferredTopics,
                )
            }
            val findings = whiteboardAnalyzer.analyze(whiteboard)
            val blocker = findings.firstOrNull { it.blocksHldGate }
            if (blocker != null) {
                return StageTransitionResult(
                    previousStage = currentStage,
                    currentStage = currentStage,
                    advanced = false,
                    holdReason = blocker.description,
                    deferredDeepDiveTopics = deferredTopics,
                )
            }
            val nonBlockingNotes = findings.filter { !it.blocksHldGate }.map { it.description }
            val mergedDeferred = (deferredTopics + nonBlockingNotes).distinct()

            if (evaluation.stageGatePassed && evaluation.oralDepth.rank >= OralDepth.I3.rank) {
                return StageTransitionResult(
                    previousStage = currentStage,
                    currentStage = currentStage.nextStage(),
                    advanced = true,
                    holdReason = null,
                    deferredDeepDiveTopics = mergedDeferred,
                )
            }
            return StageTransitionResult(
                previousStage = currentStage,
                currentStage = currentStage,
                advanced = false,
                holdReason = "HLD 핵심 데이터·제어 흐름 설명 깊이가 I3 미만입니다.",
                deferredDeepDiveTopics = mergedDeferred,
            )
        }

        // DEEP_DIVE 단계는 최소 I4(실패 경계·대안·관측) 이상이어야 최종 통과
        val minDepth = if (currentStage == InterviewStage.DEEP_DIVE) OralDepth.I4 else OralDepth.I2
        if (!evaluation.stageGatePassed || evaluation.oralDepth.rank < minDepth.rank) {
            return StageTransitionResult(
                previousStage = currentStage,
                currentStage = currentStage,
                advanced = false,
                holdReason = "${currentStage} 통과 최소 깊이($minDepth) 또는 필수 체크포인트 미충족",
                deferredDeepDiveTopics = deferredTopics,
            )
        }

        return StageTransitionResult(
            previousStage = currentStage,
            currentStage = currentStage.nextStage(),
            advanced = true,
            holdReason = null,
            deferredDeepDiveTopics = deferredTopics,
        )
    }
}
