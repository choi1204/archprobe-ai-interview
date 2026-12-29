package com.archprobe.gateway.service

import com.archprobe.gateway.domain.InterviewStage
import com.archprobe.gateway.domain.RubricEvaluation
import com.archprobe.gateway.engine.StageTransitionResult

/**
 * 티칭 모드: MVP에서 출발해 단계마다 규모·장애 제약을 하나씩 추가한다.
 * 1단계는 단순 MVP로 시작하고, 2~4단계는 각 시나리오 본래의 도메인 루브릭·질문에
 * 점진적 확장(Scale-Up) 코칭 프레이밍을 결합해 질문과 채점 기준이 어긋나지 않게 유지한다.
 */
object TeachingScaleUpGuide {

    private const val MVP_PROMPT =
        "Step 1 (MVP · 동접 100명): 오버엔지니어링 금지! 가장 단순한 단일 서버 + 단일 DB 구조에서 핵심 기능이 어떻게 동작하는지만 먼저 설명해 주세요."

    private val stageScalePrefixes = mapOf(
        InterviewStage.API_CONTRACT to "Step 2 (규모 10배 확장): 좋아요! MVP는 충분해요. 이제 유저가 10배 늘고 요청이 몰리기 시작합니다. ",
        InterviewStage.HIGH_LEVEL_DESIGN to "Step 3 (피크 트래픽 확장): 이제 정각 트래픽이 몰리며 DB CPU가 95%를 찍습니다! 화이트보드에 캐시·큐·격리 요소를 추가하며 확장해 보세요. ",
        InterviewStage.DEEP_DIVE to "Step 4 (장애·극한 상황): 확장된 구조에서 장애와 병목이 터졌습니다. 마지막으로 이 실패 경계를 방어해 볼까요? ",
    )

    /** 1단계는 MVP만 묻으므로 피크 RPS·폴백 대신 단순 구조의 동작 설명을 채점한다. */
    private val mvpCheckpoints = listOf(
        "요청을 받는 단일 서버의 역할" to listOf("서버", "server", "애플리케이션", "인스턴스", "모놀리"),
        "단일 DB에 저장하는 핵심 데이터" to listOf("db", "디비", "데이터베이스", "테이블", "mysql", "postgres"),
        "핵심 기능의 요청 처리 순서" to listOf("요청", "조회", "확인", "검증", "응답", "반환", "차감", "insert", "update"),
    )

    private val leadingTag = Regex("""^\s*\[[^\]]{1,40}]\s*""")

    fun adapt(bp: ScenarioBlueprint): ScenarioBlueprint {
        val adaptedPrompts = buildMap {
            put(InterviewStage.REQUIREMENTS, MVP_PROMPT)
            listOf(
                InterviewStage.API_CONTRACT,
                InterviewStage.HIGH_LEVEL_DESIGN,
                InterviewStage.DEEP_DIVE,
            ).forEach { stage ->
                val basePrompt = bp.stagePrompts[stage].orEmpty().replace(leadingTag, "")
                val prefix = stageScalePrefixes.getValue(stage)
                put(stage, "$prefix$basePrompt")
            }
        }
        return bp.copy(
            stagePrompts = adaptedPrompts,
            stageKeywordGroups = bp.stageKeywordGroups + (InterviewStage.REQUIREMENTS to mvpCheckpoints),
        )
    }

    /** 판정 값은 그대로 두고 [RubricEvaluation.followupQuestion]만 코칭 말투로 바꾼다. */
    fun coach(
        evaluation: RubricEvaluation,
        transition: StageTransitionResult,
        adaptedBlueprint: ScenarioBlueprint? = null,
    ): RubricEvaluation {
        val question = evaluation.followupQuestion.replace(leadingTag, "")
        val coached = when {
            transition.currentStage == InterviewStage.COMPLETED ->
                "훌륭해요! 단순한 MVP에서 시작해 피크 트래픽과 장애까지 견디는 구조로 직접 확장해 냈어요."
            transition.advanced -> {
                val nextPrompt = adaptedBlueprint?.stagePrompts?.get(transition.currentStage)
                    ?: stageScalePrefixes[transition.currentStage].orEmpty()
                "핵심을 잘 짚었어요. 다음 확장 단계로 가 볼게요. $nextPrompt"
            }
            evaluation.bluffingDetected ->
                "많이 헷갈리는 지점이에요. 넘어가기 전에 이 부분을 정확히 바로잡아 봐요. $question"
            evaluation.abstained ->
                "짧게라도 시작한 건 좋아요. 조금만 더 풀어서 써 볼까요? $question"
            evaluation.stageGatePassed ->
                "거의 다 왔어요. 다음 단계로 가려면 이 부분을 먼저 보완해야 해요. ${transition.holdReason.orEmpty()}"
            transition.previousStage == InterviewStage.REQUIREMENTS -> {
                val missing = evaluation.detectedGaps.firstOrNull()
                if (missing != null) {
                    "좋은 출발이에요. 지금은 동접 100명 MVP 단계니까 '$missing' 부분만 단일 서버·단일 DB 기준으로 단순하게 덧붙여 볼까요?"
                } else {
                    "좋은 출발이에요. 동접 100명 MVP 기준으로 서버와 DB가 요청을 처리하는 흐름을 한 줄만 더 구체적으로 적어 볼까요?"
                }
            }
            else ->
                "좋은 출발이에요. 다음 단계로 가기 전에 하나만 더 보완해 봐요. $question"
        }
        return evaluation.copy(followupQuestion = coached)
    }
}
