package com.archprobe.gateway.service

import com.archprobe.gateway.domain.*
import com.archprobe.gateway.engine.WhiteboardGraphAnalyzer
import org.springframework.stereotype.Service

data class ScenarioBlueprint(
    val scenarioId: String,
    val title: String,
    val targetLevel: String,
    val problemBrief: String,
    val stagePrompts: Map<InterviewStage, String>,
    val stageKeywordGroups: Map<InterviewStage, List<Pair<String, List<String>>>>,
    val bluffingPatterns: List<Pair<String, List<String>>>,
    val starterWhiteboard: WhiteboardGraph,
)

@Service
class ScenarioCatalogService {

    private val analyzer = WhiteboardGraphAnalyzer()

    private val blueprints: Map<String, ScenarioBlueprint> = listOf(
        ScenarioBlueprint(
            scenarioId = "kr-coupon-burst-isolation",
            title = "선착순 800종 쿠폰 발급 & 외부 API 장애 전파 격리",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "대형 프로모션 오픈 정각에 전시 배너 조회와 800종 선착순 쿠폰 발급 트래픽이 동시에 몰립니다. 초과 발급 0건을 보장하면서 외부 쿠폰/혜택 API 지연이 메인 전시 화면까지 번지지 않도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 예상 피크 트래픽(RPS)·목표 레이턴시(p99)와, 장애 시 '절대 깨지면 안 되는 정합성(쿠폰 수량)' vs '폴백으로 살려야 하는 화면(전시 배너)'의 우선순위를 먼저 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 사용자의 연타·네트워크 재시도로 인한 중복 발급을 막을 API 계약(멱등 키/유니크 키)과 품절·지연 시 응답 상태 코드를 어떻게 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 좌측 캔버스에 핵심 컴포넌트(서비스, Redis 캐시, Kafka 큐, DB, 외부 API 등)를 직접 배치·연결하고, 외부 동기 호출 보호(서킷브레이커)와 재고 차감·원장 적재 흐름을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] Redis에서 수량 차감은 성공했는데 직후 서버 크래시로 Kafka/DB 원장 적재가 누락되면 어떻게 감지·복구(대사)하나요? 또한 특정 핫 쿠폰 1개에 트래픽이 집중될 때 병목 완화책은 무엇인가요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "피크 RPS 및 p99 지연 목표 수치화" to listOf("rps", "tps", "p99", "ms", "트래픽", "초당"),
                    "초과 발급 방지(정합성)와 전시 노출(가용성) 우선순위 분리" to listOf("초과", "정합성", "전시", "배너", "폴백", "fallback", "가용성"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "중복 발급 방지용 멱등성·유니크 식별자" to listOf("멱등", "idempoten", "유니크", "unique", "userid", "중복"),
                    "품절·대기·장애 상태 코드 및 폴백 응답 계약" to listOf("409", "429", "202", "503", "상태", "응답", "품절", "기본값"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "인메모리 원자 차감과 비동기 원장 영속화 분리" to listOf("redis", "캐시", "차감", "kafka", "큐", "비동기", "db", "원장"),
                    "외부 의존성 서킷브레이커·타임아웃 격리" to listOf("서킷", "circuit", "타임아웃", "timeout", "격리", "폴백", "fallback"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "캐시-DB 불일치 감지를 위한 정산 대사(Reconciliation) 및 재처리" to listOf("대사", "reconcil", "비교", "보상", "재처리", "배치", "outbox", "dlt"),
                    "단일 핫 키 병목 또는 스레드/커넥션 고갈 완화" to listOf("핫키", "hot", "샤딩", "shard", "lua", "스레드", "슬롯", "파이프라인"),
                ),
            ),
            bluffingPatterns = listOf(
                "Kafka Exactly-Once만으로 이종 저장소(Redis-MySQL) 원자성이 자동 해결된다는 오개념" to listOf("exactly-once", "100% 원자"),
                "게이트웨이 전역 차단만으로 부분 화면(배너 유지·쿠폰 숨김) 폴백이 된다는 오개념" to listOf("게이트웨이 전역 차단만으로"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-coupon-burst-isolation",
                nodes = listOf(
                    WhiteboardNode("n-client", "Mobile App", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-gw", "API Gateway", NodeKind.GATEWAY, redundant = true, x = 270.0, y = 210.0),
                    WhiteboardNode("n-svc", "Promotion Service", NodeKind.SERVICE, redundant = true, x = 500.0, y = 210.0),
                    WhiteboardNode("n-ext", "External Benefit API", NodeKind.EXTERNAL_API, redundant = true, x = 770.0, y = 110.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-client", "n-gw", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-gw", "n-svc", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-svc", "n-ext", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-multipod-traffic-replayer",
            title = "운영 트래픽 5배 증폭 검증용 멀티 Pod 분산 Replay 플랫폼",
            targetLevel = "Senior / Staff Backend (5년 차+)",
            problemBrief = "대형 행사 전 4개 핵심 서비스에 실제 운영 로그(3,400만 건, 약 1만 RPS)를 5배속으로 재생해 병목을 찾으려 합니다. 시간 순서와 엔드포인트 비율을 보존하고, 느린 타깃 하나가 전체 리플레이어를 멈추지 않게 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 단순 부하 생성기(K6) 대비 운영 트래픽 리플레이어가 반드시 보존해야 할 속성(시간 순서, 비율, 운영 환경 오발송 격리)을 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 멀티 Pod가 동시에 작업을 준비하고 같은 시각에 시작(GO)·중단(Abort)하며, 클러스터 용량 부족 시 실행을 거부(Fail-closed)하는 제어 계약을 설명해 주세요.",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] S3/로그 샤드를 글로벌 큐(Redis 등)로 분배하고 여러 Replay Worker Pod가 타깃 서비스로 전송하는 구조를 캔버스에 그리고 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 특정 타깃 호스트가 타임아웃으로 느려질 때 워커 슬롯과 커넥션 풀이 고갈되지 않게 어떻게 격리하나요? 또한 초당 수천 건 에러 발생 시 Redis 상태 기록 병목은 어떻게 줄이나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "시간 순서·요청 비율 보존 및 운영 환경 이탈 차단" to listOf("순서", "비율", "운영", "격리", "환경", "변환", "redirect"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "용량 사전 검증(Fail-closed) 및 동시 시작/중단 제어 신호" to listOf("용량", "하트비트", "heartbeat", "go", "abort", "중단", "차단", "fail-closed"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "샤드 큐 분배 및 워커 커넥션 풀 공유 아키텍처" to listOf("샤드", "shard", "큐", "queue", "redis", "pod", "워커", "worker", "풀", "pool"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "호스트별 In-flight 상한·쿨다운·세마포어 반환 보장" to listOf("in-flight", "쿨다운", "cooldown", "세마포어", "semaphore", "타임아웃", "timeout"),
                    "오류 급증 시 인메모리 집계 및 주기적 파이프라인 플러시" to listOf("집계", "파이프라인", "pipeline", "flush", "플러시", "메모리", "배치"),
                ),
            ),
            bluffingPatterns = listOf(
                "단일 인스턴스 스레드 증설만으로 수만 RPS와 샤드 간 순서를 모두 해결한다는 주장" to listOf("한 대에서", "스레드만 늘리면"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-multipod-traffic-replayer",
                nodes = listOf(
                    WhiteboardNode("n-ctrl", "Replay Controller", NodeKind.GATEWAY, redundant = true, x = 100.0, y = 210.0),
                    WhiteboardNode("n-worker", "Replay Worker Pods", NodeKind.SERVICE, redundant = true, x = 440.0, y = 210.0),
                    WhiteboardNode("n-target", "Target Stage APIs", NodeKind.EXTERNAL_API, redundant = true, x = 780.0, y = 210.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-ctrl", "n-worker", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-worker", "n-target", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-global-feed-cache-stampede",
            title = "글로벌 멀티 리전 콘텐츠 피드 서빙 & 캐시 스탬피드 제어",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "북미·일본·동남아 유저가 이용하는 글로벌 웹툰/콘텐츠 피드에서 정각마다 인기 신작이 동시 공개됩니다. 리전별 읽기 지연을 낮추면서 정각 캐시 스탬피드와 수정 이벤트 역전 현상을 방어하도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 글로벌 리전별 읽기/쓰기 비율, 목표 레이턴시, 그리고 콘텐츠 업데이트 시 허용 가능한 일관성(Eventual Consistency) 수준을 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 대량 피드 목록의 커서 페이지네이션 계약과, 공통 콘텐츠 메타(고캐시율) vs 유저별 읽음·구독 상태(개인화) 조회 경계를 어떻게 나눌지 설명해 주세요.",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] CDN, 리전 캐시, 원본 DB, 변경 이벤트 큐(Kafka)를 캔버스에 배치·연결하고, DB 커밋과 캐시 무효화 이벤트 발행 순서를 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 인기 회차 정각 오픈 시 캐시 TTL 만료가 겹치며 원본 DB로 수만 요청이 쏠리는 스탬피드를 어떻게 막나요? 또한 복제 지연 중 구버전이 재캐싱되는 레이스 컨디션 해결책은 무엇인가요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "글로벌 읽기 피크 특성 및 최종 일관성 허용 범위 정의" to listOf("읽기", "리전", "지연", "일관성", "eventual", "정각", "피크"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "커서 페이지네이션 및 공통 메타와 개인화 상태 분리" to listOf("커서", "cursor", "페이지", "개인화", "분리", "읽음", "구독"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "다계층 캐시(CDN/Redis) 및 트랜잭션 커밋 후 이벤트 무효화" to listOf("cdn", "redis", "캐시", "kafka", "커밋", "무효화", "이벤트"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "Singleflight/요청 병합 또는 Soft TTL 선갱신을 통한 스탬피드 방어" to listOf("singleflight", "스탬피드", "stampede", "soft ttl", "선갱신", "락", "coalesc"),
                    "복제 지연·무효화 순서 역전 방지(버전/타임스탬프 검증)" to listOf("복제", "역전", "버전", "version", "타임스탬프", "레이스"),
                ),
            ),
            bluffingPatterns = listOf(
                "글로벌 전 리전 트래픽을 단일 서울 Master DB 동기 직결 쿼리로 10ms 내 처리 가능하다는 주장" to listOf("단일 master", "캐시를 아예 쓰지 않고"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-global-feed-cache-stampede",
                nodes = listOf(
                    WhiteboardNode("n-user", "Global Readers", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-feed", "Feed Edge Service", NodeKind.SERVICE, redundant = true, x = 420.0, y = 210.0),
                    WhiteboardNode("n-db", "Origin MySQL", NodeKind.DATABASE, redundant = false, x = 760.0, y = 210.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-user", "n-feed", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-feed", "n-db", CallMode.SYNC, hasTimeoutOrCb = true),
                ),
            ),
        ),
    ).associateBy { it.scenarioId }

    fun listScenarios(): List<ScenarioBlueprint> = blueprints.values.toList()

    fun getScenario(scenarioId: String): ScenarioBlueprint =
        blueprints[scenarioId] ?: throw IllegalArgumentException("존재하지 않는 시나리오 ID입니다: $scenarioId")

    fun evaluateTurnWithWhiteboard(
        scenarioId: String,
        stage: InterviewStage,
        candidateAnswer: String,
        whiteboard: WhiteboardGraph?,
    ): RubricEvaluation {
        val bp = getScenario(scenarioId)
        val normalized = candidateAnswer.lowercase()

        val matchedBluff = bp.bluffingPatterns.firstOrNull { (_, tokens) ->
            tokens.all { normalized.contains(it.lowercase()) } ||
                tokens.any { it.length >= 6 && normalized.contains(it.lowercase()) }
        }

        val groups = bp.stageKeywordGroups[stage].orEmpty()
        val satisfied = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        for ((checkpointLabel, tokens) in groups) {
            if (tokens.any { normalized.contains(it.lowercase()) }) {
                satisfied += checkpointLabel
            } else {
                gaps += checkpointLabel
            }
        }

        // 화이트보드 그래프 신호를 채점에 직접 결합 (그린 그림과 말의 일치 검증)
        val boardFindings = whiteboard?.let { analyzer.analyze(it) }.orEmpty()
        val boardBlockers = boardFindings.filter { it.blocksHldGate }
        val boardWarnings = boardFindings.filter { !it.blocksHldGate }

        if (stage == InterviewStage.HIGH_LEVEL_DESIGN && whiteboard != null) {
            val hasAsyncQueue = whiteboard.edges.any { it.callMode == CallMode.ASYNC } ||
                whiteboard.nodes.any { it.kind == NodeKind.QUEUE }
            val hasCache = whiteboard.nodes.any { it.kind == NodeKind.CACHE }
            if (hasCache && "화이트보드 캐시 계층 배치" !in satisfied) {
                satisfied += "화이트보드 캐시 계층 배치 확인"
            }
            if (hasAsyncQueue && "화이트보드 비동기 큐 분리" !in satisfied) {
                satisfied += "화이트보드 비동기 이벤트 경로 표현 확인"
            }
            boardBlockers.forEach { gaps += "[화이트보드 블로커] ${it.description}" }
        }

        if (matchedBluff != null) {
            return RubricEvaluation(
                scenarioId = scenarioId,
                stage = stage,
                oralDepth = OralDepth.I2,
                evidenceGrade = EvidenceGrade.U,
                bluffingDetected = true,
                satisfiedCheckpoints = satisfied,
                detectedGaps = listOf(matchedBluff.first) + gaps,
                nextProbeLens = ProbeLens.PRINCIPLE,
                stageGatePassed = false,
                followupQuestion = "[원리 재검증] '${matchedBluff.first}' 부분에 기술적 모순이 있습니다. 네트워크 단절이나 프로세스 비정상 종료 시 실제로 어떤 상태 불일치가 남는지 단계별로 다시 짚어보시겠어요?",
            )
        }

        val allTextCheckpointsMet = gaps.none { !it.startsWith("[화이트보드") }
        val hldClean = stage != InterviewStage.HIGH_LEVEL_DESIGN || (whiteboard != null && boardBlockers.isEmpty())
        val answerLengthRich = candidateAnswer.trim().length >= 55

        val depth = when {
            stage == InterviewStage.DEEP_DIVE && allTextCheckpointsMet && answerLengthRich -> OralDepth.I4
            stage == InterviewStage.HIGH_LEVEL_DESIGN && allTextCheckpointsMet && hldClean -> OralDepth.I3
            allTextCheckpointsMet && answerLengthRich -> OralDepth.I3
            satisfied.isNotEmpty() -> OralDepth.I2
            else -> OralDepth.I1
        }

        val evidence = when {
            depth.rank >= OralDepth.I4.rank -> EvidenceGrade.E
            depth.rank == OralDepth.I3.rank -> EvidenceGrade.A
            satisfied.isNotEmpty() -> EvidenceGrade.S
            else -> EvidenceGrade.U
        }

        val gatePassed = when (stage) {
            InterviewStage.REQUIREMENTS, InterviewStage.API_CONTRACT -> allTextCheckpointsMet && depth.rank >= OralDepth.I2.rank
            InterviewStage.HIGH_LEVEL_DESIGN -> allTextCheckpointsMet && hldClean && depth.rank >= OralDepth.I3.rank
            InterviewStage.DEEP_DIVE -> allTextCheckpointsMet && depth.rank >= OralDepth.I4.rank
            InterviewStage.COMPLETED -> true
        }

        val nextLens = when {
            boardBlockers.isNotEmpty() -> ProbeLens.FAILURE
            gaps.isNotEmpty() && stage == InterviewStage.HIGH_LEVEL_DESIGN -> ProbeLens.MECHANISM
            gaps.isNotEmpty() && stage == InterviewStage.DEEP_DIVE -> ProbeLens.CROSS_LAYER_CONSISTENCY
            gatePassed -> ProbeLens.TRANSFER
            else -> ProbeLens.ANCHOR
        }

        val followup = when {
            gatePassed && stage.nextStage() == InterviewStage.COMPLETED ->
                "모든 단계의 핵심 아키텍처 불변식과 장애 복구 경계를 통과하셨습니다! 우측 하단에서 오늘 AI 면접관의 판정 정확도를 평가해 주세요."
            gatePassed -> {
                val nextStagePrompt = bp.stagePrompts[stage.nextStage()].orEmpty()
                val spofHint = boardWarnings.firstOrNull()?.let { " (참고: 보드의 '${it.description}' 이슈는 심화 단계에서 함께 다룹니다.)" }.orEmpty()
                "좋습니다, ${stage} 기준을 충족해 다음 단계로 넘어갑니다.$spofHint $nextStagePrompt"
            }
            boardBlockers.isNotEmpty() ->
                "[화이트보드 위험 경로 감지] 캔버스에 빨간색으로 표시된 경로를 확인하세요: ${boardBlockers.first().description} 다이어그램에서 서킷브레이커/타임아웃이나 저장소 구성을 수정한 뒤 설계 의도를 다시 설명해 주시겠어요?"
            gaps.isNotEmpty() ->
                "[${nextLens}] 현재 답변에서 '${gaps.first()}' 관점이 빠져 있습니다. 실제 피크 트래픽이나 장애 상황에서 이 경계를 어떻게 보장할지 구체적으로 설명해 주시겠어요?"
            else ->
                "[${nextLens}] 선택하신 구조의 내부 동작 순서와 실패 시 트레이드오프를 한 단계만 더 구체적으로 설명해 주세요."
        }

        return RubricEvaluation(
            scenarioId = scenarioId,
            stage = stage,
            oralDepth = depth,
            evidenceGrade = evidence,
            bluffingDetected = false,
            satisfiedCheckpoints = satisfied,
            detectedGaps = gaps,
            nextProbeLens = nextLens,
            stageGatePassed = gatePassed,
            followupQuestion = followup,
        )
    }
}
