package com.archprobe.gateway.feedback

import java.util.concurrent.ConcurrentHashMap

enum class ProbeQualityRating {
    REALISTIC,
    OFF_TARGET,
}

enum class FinalJudgmentCalibration {
    AGREE,
    TOO_LENIENT,
    TOO_STRICT,
}

data class TurnProbeRating(
    val turnIndex: Int,
    val probeQuality: ProbeQualityRating,
    val note: String? = null,
)

data class ExpertAlphaFeedbackRecord(
    val feedbackId: String,
    val sessionId: String,
    val scenarioId: String,
    val turnRatings: List<TurnProbeRating>,
    val finalCalibration: FinalJudgmentCalibration,
    val evalOnlyHoldout: Boolean = true,
) {
    init {
        require(evalOnlyHoldout) {
            "네카라쿠배 현직자 알파 피드백은 학습셋 오염 방지를 위해 반드시 evalOnlyHoldout=true 여야 합니다."
        }
        require(turnRatings.isNotEmpty()) {
            "최소 1개 이상의 턴 질문 품질 평가가 필요합니다."
        }
    }
}

data class AlphaCalibrationSummary(
    val totalSessions: Int,
    val totalTurnRatings: Int,
    val realisticProbeRate: Double,
    val judgmentAgreementRate: Double,
    val tooLenientRate: Double,
)

class ExpertCalibrationCollector {
    private val recordsBySession = ConcurrentHashMap<String, ExpertAlphaFeedbackRecord>()

    fun recordIdempotent(record: ExpertAlphaFeedbackRecord): Boolean {
        return recordsBySession.putIfAbsent(record.sessionId, record) == null
    }

    fun exportHoldoutRecords(): List<ExpertAlphaFeedbackRecord> =
        recordsBySession.values.sortedBy { it.sessionId }

    fun summarize(): AlphaCalibrationSummary {
        val records = recordsBySession.values.toList()
        if (records.isEmpty()) {
            return AlphaCalibrationSummary(0, 0, 0.0, 0.0, 0.0)
        }
        val allTurns = records.flatMap { it.turnRatings }
        val realisticTurns = allTurns.count { it.probeQuality == ProbeQualityRating.REALISTIC }
        val agreed = records.count { it.finalCalibration == FinalJudgmentCalibration.AGREE }
        val lenient = records.count { it.finalCalibration == FinalJudgmentCalibration.TOO_LENIENT }

        return AlphaCalibrationSummary(
            totalSessions = records.size,
            totalTurnRatings = allTurns.size,
            realisticProbeRate = realisticTurns.toDouble() / allTurns.size,
            judgmentAgreementRate = agreed.toDouble() / records.size,
            tooLenientRate = lenient.toDouble() / records.size,
        )
    }
}
