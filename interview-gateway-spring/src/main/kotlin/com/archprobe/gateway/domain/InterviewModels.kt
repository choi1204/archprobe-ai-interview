package com.archprobe.gateway.domain

enum class InterviewStage {
    REQUIREMENTS,
    API_CONTRACT,
    HIGH_LEVEL_DESIGN,
    DEEP_DIVE,
    COMPLETED;

    fun nextStage(): InterviewStage = when (this) {
        REQUIREMENTS -> API_CONTRACT
        API_CONTRACT -> HIGH_LEVEL_DESIGN
        HIGH_LEVEL_DESIGN -> DEEP_DIVE
        DEEP_DIVE -> COMPLETED
        COMPLETED -> COMPLETED
    }
}

enum class SessionMode {
    INTERVIEW, // 실전 압박 면접
    TEACHING_SCALE_UP, // MVP에서 시작해 단계마다 규모·장애 제약을 추가하는 코칭
}

enum class OralDepth(val rank: Int) {
    I1(1),
    I2(2),
    I3(3),
    I4(4),
    I5(5),
}

enum class EvidenceGrade {
    E, // 직접 경험 및 확인 가능한 근거
    A, // 인접 경험으로부터의 타당한 추론
    S, // 학습·이론 수준의 이해
    U, // 근거 불명 또는 오개념
}

enum class ProbeLens {
    ANCHOR,
    MECHANISM,
    PRINCIPLE,
    FAILURE,
    OPERATION,
    ALTERNATIVE,
    TRANSFER,
    CROSS_LAYER_CONSISTENCY,
}

data class RubricEvaluation(
    val scenarioId: String,
    val stage: InterviewStage,
    val oralDepth: OralDepth,
    val evidenceGrade: EvidenceGrade,
    val bluffingDetected: Boolean,
    val satisfiedCheckpoints: List<String>,
    val detectedGaps: List<String>,
    val nextProbeLens: ProbeLens,
    val stageGatePassed: Boolean,
    val followupQuestion: String,
    val abstained: Boolean = false,
    val abstainReason: String? = null,
)

enum class NodeKind {
    CLIENT,
    GATEWAY,
    SERVICE,
    CACHE,
    DATABASE,
    QUEUE,
    EXTERNAL_API,
}

enum class CallMode {
    SYNC,
    ASYNC,
    REPLICATION,
}

data class WhiteboardNode(
    val id: String,
    val label: String,
    val kind: NodeKind,
    val redundant: Boolean,
    val x: Double = 120.0,
    val y: Double = 120.0,
)

data class WhiteboardEdge(
    val from: String,
    val to: String,
    val callMode: CallMode,
    val hasTimeoutOrCb: Boolean,
    val label: String? = null,
)

data class WhiteboardGraph(
    val scenarioId: String,
    val nodes: List<WhiteboardNode>,
    val edges: List<WhiteboardEdge>,
)
