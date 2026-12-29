package com.archprobe.gateway.ai

import com.archprobe.gateway.domain.*
import com.archprobe.gateway.routing.JudgeRequest
import com.archprobe.gateway.service.ScenarioBlueprint
import org.springframework.ai.chat.client.ChatClient
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/**
 * Spring AI 2.1 ChatClient + Advisor 체인 기반 전용 Rubric Judge 어댑터 (ADR-003).
 * 로컬 Basalt/vLLM 또는 상용 OpenAI 호환 API에 구조화 JSON 판정을 요청하며,
 * Spring Boot 4 OpenTelemetry(OTLP)를 통해 Langfuse로 자동 트레이싱된다.
 */
@Component
class SpringAiRubricJudgeClient(
    chatClientBuilder: ChatClient.Builder,
    spoilerGuardAdvisor: SpoilerGuardAdvisor,
    schemaValidationAdvisor: SchemaValidationAdvisor,
    private val objectMapper: ObjectMapper,
) {
    private val chatClient: ChatClient = chatClientBuilder
        .defaultAdvisors(spoilerGuardAdvisor, schemaValidationAdvisor)
        .build()

    fun evaluate(
        request: JudgeRequest,
        blueprint: ScenarioBlueprint,
        whiteboard: WhiteboardGraph?,
    ): RubricEvaluation {
        val systemPrompt = buildSystemPrompt(blueprint, request.stage)
        val userPrompt = buildUserPrompt(request, whiteboard)

        val rawText = chatClient.prompt()
            .system(systemPrompt)
            .user(userPrompt)
            .call()
            .content()
            ?: throw IllegalStateException("Spring AI Judge returned empty response")

        return parseEvaluation(rawText, request)
    }

    private fun buildSystemPrompt(bp: ScenarioBlueprint, stage: InterviewStage): String {
        val checkpoints = bp.stageKeywordGroups[stage].orEmpty().joinToString("\n") { "- ${it.first}" }
        val bluffs = bp.bluffingPatterns.joinToString("\n") { "- ${it.first}" }
        return """
            당신은 한국 빅테크 시니어 백엔드 시스템 디자인 면접의 엄격한 전용 Rubric Judge입니다.
            반드시 아래 JSON 스키마에 맞는 단일 JSON 객체만 출력하세요. 설명이나 마크다운 코드펜스를 붙이지 마세요.
            절대로 정답이나 다음 단계 모범 답안을 먼저 스포일러하지 마세요.
            답변이 너무 짧거나 모호해 평가할 아키텍처 주장이 없으면 추측하지 말고 abstained=true와 abstainReason을 반환하세요.
            이때도 나머지 키는 모두 채우되 oralDepth="I1", evidenceGrade="U", stageGatePassed=false로 두고, followupQuestion에서 구체적인 설계 설명을 요청하세요.

            [시나리오] ${bp.title} (${bp.targetLevel})
            [현재 단계] $stage
            [필수 체크포인트]
            $checkpoints
            [주의해야 할 과장/오개념 패턴]
            $bluffs

            [출력 JSON 형식]
            {
              "oralDepth": "I1|I2|I3|I4|I5",
              "evidenceGrade": "E|A|S|U",
              "bluffingDetected": true|false,
              "satisfiedCheckpoints": ["..."],
              "detectedGaps": ["..."],
              "nextProbeLens": "ANCHOR|MECHANISM|PRINCIPLE|FAILURE|OPERATION|ALTERNATIVE|TRANSFER|CROSS_LAYER_CONSISTENCY",
              "stageGatePassed": true|false,
              "followupQuestion": "한국어 꼬리질문 1~2문장",
              "abstained": true|false,
              "abstainReason": "INSUFFICIENT_SIGNAL 등 보류 사유" | null
            }
        """.trimIndent()
    }

    private fun buildUserPrompt(request: JudgeRequest, whiteboard: WhiteboardGraph?): String {
        val boardSummary = if (whiteboard == null) {
            "없음"
        } else {
            val nodes = whiteboard.nodes.joinToString(", ") { "${it.label}(${it.kind}, redundant=${it.redundant})" }
            val edges = whiteboard.edges.joinToString(", ") { "${it.from}->${it.to}[${it.callMode}, cb=${it.hasTimeoutOrCb}]" }
            "노드: [$nodes] / 연결: [$edges]"
        }
        return """
            [지원자 답변]
            ${request.candidateAnswer}

            [현재 화이트보드 그래프]
            $boardSummary
        """.trimIndent()
    }

    internal fun parseEvaluation(rawText: String, request: JudgeRequest): RubricEvaluation {
        val json = SchemaValidationAdvisor.extractJsonObject(rawText)
            ?: throw IllegalStateException("Judge output did not contain a JSON object")
        val node = objectMapper.readTree(json)

        val oralDepth = runCatching { OralDepth.valueOf(node.get("oralDepth").asString()) }
            .getOrDefault(OralDepth.I2)
        val evidenceGrade = runCatching { EvidenceGrade.valueOf(node.get("evidenceGrade").asString()) }
            .getOrDefault(EvidenceGrade.S)
        val nextProbeLens = runCatching { ProbeLens.valueOf(node.get("nextProbeLens").asString()) }
            .getOrDefault(ProbeLens.MECHANISM)

        val satisfiedNode = node.get("satisfiedCheckpoints")
        val satisfied = if (satisfiedNode != null && satisfiedNode.isArray) {
            (0 until satisfiedNode.size()).map { satisfiedNode.get(it).asString() }
        } else {
            emptyList()
        }
        val gapsNode = node.get("detectedGaps")
        val gaps = if (gapsNode != null && gapsNode.isArray) {
            (0 until gapsNode.size()).map { gapsNode.get(it).asString() }
        } else {
            emptyList()
        }

        val abstained = node.get("abstained")?.asBoolean(false) ?: false
        val abstainReason = node.get("abstainReason")
            ?.takeUnless { it.isNull }
            ?.asString()
            ?.takeIf { it.isNotBlank() }

        return RubricEvaluation(
            scenarioId = request.scenarioId,
            stage = request.stage,
            oralDepth = oralDepth,
            evidenceGrade = evidenceGrade,
            bluffingDetected = node.get("bluffingDetected")?.asBoolean() ?: false,
            satisfiedCheckpoints = satisfied,
            detectedGaps = gaps,
            nextProbeLens = nextProbeLens,
            stageGatePassed = !abstained && (node.get("stageGatePassed")?.asBoolean() ?: false),
            followupQuestion = node.get("followupQuestion")?.asString()
                ?.takeIf { it.isNotBlank() }
                ?: "선택하신 설계의 실패 경계와 복구 전략을 한 단계 더 구체적으로 설명해 주세요.",
            abstained = abstained,
            abstainReason = abstainReason,
        )
    }
}
