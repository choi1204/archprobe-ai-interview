package com.archprobe.gateway.service

import com.archprobe.gateway.domain.InterviewStage
import com.archprobe.gateway.domain.RubricEvaluation
import com.archprobe.gateway.engine.StageTransitionResult

/**
 * 티칭 모드: MVP에서 출발해 단계마다 규모·장애 제약을 하나씩 추가한다.
 * 질문과 말투만 바꾸며, 단계 통과 여부는 실전 면접과 같은 SessionStageMachine이 결정한다.
 */
object TeachingScaleUpGuide {

    private val stagePrompts = mapOf(
        InterviewStage.REQUIREMENTS to "Step 1 (MVP · 동접 100명): 오버엔지니어링 금지! 가장 단순한 단일 서버 + 단일 DB 구조에서 핵심 기능이 어떻게 동작하는지만 먼저 설명해 주세요.",
        InterviewStage.API_CONTRACT to "좋아요! 이제 유저가 10배 늘고 중복 클릭/재시도가 들어옵니다. 중복 방지 키와 실패 응답 계약을 어떻게 추가할까요?",
        InterviewStage.HIGH_LEVEL_DESIGN to "이제 정각 피크 트래픽이 몰리며 DB CPU가 95%를 찍습니다! 화이트보드에 캐시/큐/장애 격리(CB)를 단계적으로 추가해 아키텍처를 확장해 보세요.",
        InterviewStage.DEEP_DIVE to "확장된 구조에서 캐시-DB 불일치나 외부 API 3초 지연, 핫키 집중이 터졌습니다. 마지막으로 이 실패 경계를 어떻게 방어할까요?",
    )

    /** 1단계는 MVP만 묻으므로 피크 RPS·폴백 대신 단순 구조의 동작 설명을 채점한다. */
    private val mvpCheckpoints = listOf(
        "요청을 받는 단일 서버의 역할" to listOf("서버", "server", "애플리케이션", "인스턴스", "모놀리"),
        "단일 DB에 저장하는 핵심 데이터" to listOf("db", "디비", "데이터베이스", "테이블", "mysql", "postgres"),
        "핵심 기능의 요청 처리 순서" to listOf("요청", "조회", "확인", "검증", "응답", "반환", "차감", "insert", "update"),
    )

    private val leadingTag = Regex("""^\s*\[[^\]]{1,40}]\s*""")

    fun adapt(bp: ScenarioBlueprint): ScenarioBlueprint = bp.copy(
        stagePrompts = stagePrompts,
        stageKeywordGroups = bp.stageKeywordGroups + (InterviewStage.REQUIREMENTS to mvpCheckpoints),
    )

    /** 판정 값은 그대로 두고 [RubricEvaluation.followupQuestion]만 코칭 말투로 바꾼다. */
    fun coach(evaluation: RubricEvaluation, transition: StageTransitionResult): RubricEvaluation {
        val question = evaluation.followupQuestion.replace(leadingTag, "")
        val coached = when {
            transition.currentStage == InterviewStage.COMPLETED ->
                "훌륭해요! 단순한 MVP에서 시작해 피크 트래픽과 장애까지 견디는 구조로 직접 확장해 냈어요."
            transition.advanced ->
                "핵심을 잘 짚었어요. 다음 확장 단계로 가 볼게요. ${stagePrompts.getValue(transition.currentStage)}"
            evaluation.bluffingDetected ->
                "많이 헷갈리는 지점이에요. 넘어가기 전에 이 부분을 정확히 바로잡아 봐요. $question"
            evaluation.abstained ->
                "짧게라도 시작한 건 좋아요. 조금만 더 풀어서 써 볼까요? $question"
            // Judge는 통과시켰지만 화이트보드 블로커나 최소 깊이 때문에 막힌 경우, 막힌 이유를 알려준다
            evaluation.stageGatePassed ->
                "거의 다 왔어요. 다음 단계로 가려면 이 부분을 먼저 보완해야 해요. ${transition.holdReason.orEmpty()}"
            else ->
                "좋은 출발이에요. 다음 단계로 가기 전에 하나만 더 보완해 봐요. $question"
        }
        return evaluation.copy(followupQuestion = coached)
    }
}
