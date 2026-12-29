package com.archprobe.gateway.service

import com.archprobe.gateway.domain.*
import org.springframework.stereotype.Service
import java.util.UUID

data class GeneratedResumeScenario(
    val blueprint: ScenarioBlueprint,
    val domainBoundary: DomainBoundarySpec,
)

/**
 * 이력서/프로젝트 서술에서 아키텍처 신호(컴포넌트·수치)만 추출해 4단계 맞춤 면접 시나리오를 만든다.
 * 이력서 원문은 결과물에 포함하지 않는다.
 */
@Service
class ResumeScenarioGenerator {

    private enum class Signal(val displayName: String, pattern: String) {
        CACHE("Redis/캐시", """redis|레디스|valkey|memcached|캐시|캐싱|${word("cache|caching")}"""),
        // '시큐리티', '큐레이션' 같은 단어를 큐로 오인하지 않는다
        QUEUE("Kafka/메시지 큐", """kafka|카프카|rabbitmq|${word("sqs|queue|mq")}|(?<!시)큐(?!레이)"""),
        DATABASE("DB/원장", """mysql|mariadb|postgres|oracle|mongodb|dynamodb|데이터베이스|원장|${word("db|rdb|rdbms|ledger|database")}"""),
        EXTERNAL("외부 API/PG", """외부\s*(?:\S+\s+)?(?:api|연동|호출|서비스|시스템)|결제사|웹훅|webhook|open\s?api|external\s+api|third[- ]party|${word("pg")}"""),
        BATCH("Batch/Outbox", """outbox|아웃박스|배치|스케줄러|${word("batch|cdc")}"""),
        RESILIENCE("Circuit Breaker/Timeout", """서킷|circuit\s*breaker|resilience4j|타임아웃|time-?out|bulkhead|벌크헤드"""),
        RATE_LIMIT("Rate Limiter", """rate\s*-?limit|레이트\s*리[밋미]|처리율\s*제한|유량\s*제[어한]|토큰\s*버킷|token\s*bucket"""),
        // DB 튜닝 문맥의 인덱스는 검색 인덱스로 보지 않는다
        SEARCH("검색/색인", """elasticsearch|opensearch|lucene|검색|색인|${word("search")}|(?<!db |db|복합 |유니크 |커버링 )(?:인덱스|${word("index")})""");

        val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    }

    fun generate(projectTitle: String, resumeText: String, targetLevel: String): GeneratedResumeScenario {
        val scenarioId = "resume-" + UUID.randomUUID().toString().substring(0, 8)
        val title = projectTitle.trim().replace(WHITESPACE, " ").take(MAX_TITLE_LENGTH)
        val level = targetLevel.trim().replace(WHITESPACE, " ").take(MAX_TITLE_LENGTH).ifBlank { DEFAULT_LEVEL }
        val source = "$title\n$resumeText"

        val signals = Signal.entries.filterTo(linkedSetOf()) { it.regex.containsMatchIn(source) }
        val metrics = METRIC.findAll(source)
            .map { it.value.trim().replace(WHITESPACE, " ") }
            .distinct()
            .take(MAX_METRICS)
            .toList()

        val blueprint = ScenarioBlueprint(
            scenarioId = scenarioId,
            title = title,
            targetLevel = level,
            problemBrief = buildBrief(title, signals, metrics),
            stagePrompts = buildPrompts(title, level, signals, metrics),
            stageKeywordGroups = buildKeywordGroups(signals),
            bluffingPatterns = buildBluffingPatterns(signals),
            starterWhiteboard = buildWhiteboard(scenarioId, source, signals),
        )
        return GeneratedResumeScenario(blueprint, buildBoundary(signals, metrics))
    }

    private fun buildBrief(title: String, signals: Set<Signal>, metrics: List<String>): String {
        val stack = if (signals.isEmpty()) {
            "이력서에서 구체적인 기술 스택이 확인되지 않아 기본 API·DB 구조에서 출발합니다."
        } else {
            "이력서에서 확인된 구성 요소는 ${signals.joinToString(", ") { it.displayName }}입니다."
        }
        val scale = if (metrics.isEmpty()) {
            "규모와 성과 수치가 없으므로 1단계에서 직접 정의해야 합니다."
        } else {
            "기재한 수치(${metrics.joinToString(", ")})는 측정 조건과 근거를 검증합니다."
        }
        return "본인이 수행한 '$title' 프로젝트를 처음부터 다시 설계한다고 가정합니다. $stack $scale 당시의 선택 이유와 장애 시 동작을 면접관에게 설명하세요."
    }

    private fun buildPrompts(
        title: String,
        level: String,
        signals: Set<Signal>,
        metrics: List<String>,
    ): Map<InterviewStage, String> {
        val metricProbe = if (metrics.isEmpty()) {
            "이력서에 규모 수치가 없습니다. 당시 피크 트래픽(RPS)과 목표 지연(p99)은 얼마였고 어떻게 측정했나요?"
        } else {
            "이력서에 적은 ${metrics.take(3).joinToString(", ")} 수치는 어떤 환경과 기간에서 측정했나요? 피크 트래픽(RPS)과 목표 지연(p99)으로 다시 정리해 주세요."
        }

        val apiProbe = when {
            Signal.EXTERNAL in signals -> "외부 API가 타임아웃됐지만 실제로는 처리된 경우, 클라이언트 재시도가 중복 처리로 이어지지 않도록"
            Signal.QUEUE in signals -> "요청은 접수됐지만 큐 처리가 끝나지 않은 상태에서 클라이언트가 재시도할 때 중복 처리되지 않도록"
            else -> "네트워크 재시도나 사용자 연타로 같은 요청이 두 번 들어올 때 중복 처리되지 않도록"
        }
        val limitProbe = if (Signal.RATE_LIMIT in signals) " 처리율 제한에 걸린 요청의 응답과 재시도 안내도 포함해 주세요." else ""

        val drawTargets = buildList {
            add("서비스")
            if (Signal.CACHE in signals) add("캐시")
            if (Signal.QUEUE in signals) add("메시지 큐")
            add("DB")
            if (Signal.BATCH in signals) add("배치/릴레이 워커")
            if (Signal.SEARCH in signals) add("검색 인덱스")
            if (Signal.EXTERNAL in signals) add("외부 API")
        }.joinToString(", ")
        val hldProbe = when {
            Signal.EXTERNAL in signals && Signal.RESILIENCE in signals ->
                "이력서에 언급한 서킷브레이커/타임아웃이 어느 호출 경로에 어떤 기준으로 걸리는지 연결선에 표시하고 설명해 주세요."
            Signal.EXTERNAL in signals ->
                "외부 API가 느려져도 내부 서비스까지 멈추지 않도록 보호 장치를 연결선에 표시하고 설명해 주세요."
            else -> "단일 DB가 멈췄을 때 어떤 경로가 영향을 받고 어떻게 전환되는지 구조에 반영해 설명해 주세요."
        }

        val recoveryProbe = when {
            Signal.CACHE in signals && Signal.QUEUE in signals ->
                "캐시 갱신은 성공했는데 메시지 발행이나 DB 반영 직전에 프로세스가 죽었다면, 남은 불일치를 어떻게 감지하고 복구하나요?"
            Signal.QUEUE in signals ->
                "DB 커밋 직후 메시지를 발행하기 전에 프로세스가 죽었다면, 유실된 이벤트를 어떻게 감지하고 재처리하나요?"
            Signal.EXTERNAL in signals ->
                "외부 API는 성공했는데 내부 DB 기록 전에 프로세스가 죽었다면, 양쪽 상태를 어떻게 대사하고 복구하나요?"
            Signal.CACHE in signals ->
                "DB 커밋은 성공했는데 캐시 갱신이 실패했다면, 오래된 값이 노출되는 시간을 어떻게 제한하고 복구하나요?"
            Signal.BATCH in signals ->
                "배치가 중간까지 처리하고 죽었다면, 이미 처리한 데이터를 중복 반영하지 않고 어떻게 재처리하나요?"
            else -> "여러 단계의 쓰기 중 일부만 반영된 채 프로세스가 죽었다면, 불일치를 어떻게 감지하고 복구하나요?"
        }
        val bottleneckProbe = if (Signal.CACHE in signals) {
            "또한 특정 핫키에 트래픽이 몰릴 때 가장 먼저 포화되는 자원과 완화책은 무엇인가요?"
        } else {
            "또한 트래픽이 5배로 늘 때 가장 먼저 포화되는 자원(커넥션, 락, 스레드)과 완화책은 무엇인가요?"
        }
        val levelProbe = if (level.contains("staff", ignoreCase = true)) {
            " 선택하지 않은 대안과 여러 팀에 미치는 운영 비용까지 비교해 주세요."
        } else {
            ""
        }

        return mapOf(
            InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] '$title' 프로젝트를 기준으로 질문하겠습니다. $metricProbe 장애가 나도 절대 깨지면 안 되는 정합성과, 폴백으로 대체할 수 있는 기능의 우선순위도 함께 설명해 주세요.",
            InterviewStage.API_CONTRACT to "[2단계: API 계약] $apiProbe 핵심 API의 멱등성 계약과 실패·지연 시 응답 상태 코드를 설계해 주세요.$limitProbe",
            InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 캔버스의 초안은 이력서 내용으로 추정한 구조입니다. 실제 구조에 맞게 $drawTargets 구성을 고치고 데이터 흐름을 설명해 주세요. $hldProbe",
            InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] $recoveryProbe $bottleneckProbe$levelProbe",
        )
    }

    private fun buildKeywordGroups(signals: Set<Signal>): Map<InterviewStage, List<Pair<String, List<String>>>> {
        val flowTokens = buildList {
            addAll(listOf("db", "저장소", "원장", "mysql", "postgres", "트랜잭션"))
            if (Signal.CACHE in signals) addAll(listOf("redis", "캐시", "cache"))
            if (Signal.QUEUE in signals) addAll(listOf("kafka", "큐", "queue", "비동기", "이벤트"))
            if (Signal.BATCH in signals) addAll(listOf("outbox", "배치", "릴레이"))
            if (Signal.SEARCH in signals) addAll(listOf("색인", "인덱스", "검색"))
        }
        val isolation = if (Signal.EXTERNAL in signals) {
            "외부 의존성 서킷브레이커·타임아웃 격리" to
                listOf("서킷", "circuit", "타임아웃", "timeout", "격리", "벌크헤드", "bulkhead", "폴백", "fallback")
        } else {
            "저장소 단일 장애점 제거와 장애 전환" to
                listOf("복제", "replica", "다중화", "이중화", "failover", "페일오버", "standby", "클러스터", "장애 전환")
        }
        val bottleneck = if (Signal.CACHE in signals) {
            "핫키 또는 커넥션·스레드 병목 완화" to
                listOf("핫키", "핫 키", "hot", "샤딩", "shard", "로컬 캐시", "커넥션", "스레드", "세마포어", "백프레셔", "파티션")
        } else {
            "커넥션·락·파티션 병목 식별과 완화" to
                listOf("커넥션", "connection", "락", "lock", "스레드", "샤딩", "shard", "파티션", "세마포어", "백프레셔", "풀 분리")
        }
        return mapOf(
            InterviewStage.REQUIREMENTS to listOf(
                "피크 트래픽·지연 목표의 수치와 측정 근거" to listOf("rps", "tps", "qps", "p99", "p95", "ms", "초당", "트래픽"),
                "정합성 불변식과 폴백 가능한 기능의 우선순위 분리" to
                    listOf("정합성", "일관성", "중복", "유실", "가용성", "폴백", "fallback", "우선순위"),
            ),
            InterviewStage.API_CONTRACT to listOf(
                "재시도·중복 요청을 막는 멱등성 계약" to listOf("멱등", "idempoten", "유니크", "unique", "중복"),
                "실패·지연·제한 상황의 응답 상태 계약" to listOf("409", "429", "202", "503", "504", "상태 코드", "응답"),
            ),
            InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                "핵심 요청의 저장·전달 데이터 흐름" to flowTokens,
                isolation,
            ),
            InterviewStage.DEEP_DIVE to listOf(
                "부분 실패 후 불일치 감지와 복구 절차" to
                    listOf("대사", "reconcil", "보상", "재처리", "outbox", "아웃박스", "dlt", "dlq", "체크포인트", "복구 배치"),
                bottleneck,
            ),
        )
    }

    // 평가기는 6자 이상 토큰이 하나만 포함돼도 과장으로 보므로, 단순 용어가 아닌 단정적 주장 문구만 등록한다
    private fun buildBluffingPatterns(signals: Set<Signal>): List<Pair<String, List<String>>> = buildList {
        add(
            "측정 근거 없이 서버 증설만으로 선형 확장된다는 주장" to
                listOf("서버만 늘리면", "무제한으로 확장", "무한대로 확장", "pod만 늘리면", "트래픽이 얼마든")
        )
        add(
            "장애나 데이터 유실이 절대 발생하지 않는다는 검증되지 않은 주장" to
                listOf("장애가 절대 없", "절대 유실되지 않", "유실이 절대 없", "100% 무중단", "100% 정합성이 보장")
        )
        if (Signal.CACHE in signals) {
            add(
                "Redis 원자 연산이 DB 반영까지 원자적으로 보장한다는 오개념" to
                    listOf("redis와 db가 원자적", "redis와 db는 원자적", "lua로 db까지", "redis 트랜잭션으로 db")
            )
        }
        if (Signal.QUEUE in signals) {
            add(
                "메시지 큐의 Exactly-Once만으로 외부 저장소까지 중복이 제거된다는 오개념" to
                    listOf("exactly-once라서", "exactly-once이므로", "exactly-once만", "exactly-once니까", "exactly-once면")
            )
        }
        if (Signal.EXTERNAL in signals) {
            add(
                "타임아웃된 외부 호출을 실패로 단정해도 안전하다는 오개념" to
                    listOf("타임아웃이면 무조건 실패", "타임아웃은 무조건 실패", "타임아웃이면 바로 취소 처리")
            )
        }
    }

    private fun buildBoundary(signals: Set<Signal>, metrics: List<String>): DomainBoundarySpec {
        val latency = metrics.filter { it.endsWith("ms", ignoreCase = true) }
        val throughput = metrics.filter { THROUGHPUT.containsMatchIn(it) }
        val volume = metrics.filter { it !in latency && it !in throughput && !it.endsWith("%") }
        val peak = throughput.ifEmpty { volume }
        val invariants = buildList {
            if (Signal.EXTERNAL in signals) add("외부 장애 전파 차단")
            if (Signal.QUEUE in signals || Signal.BATCH in signals) add("이벤트 유실·중복 반영 방지")
            if (Signal.CACHE in signals) add("캐시-DB 불일치 복구")
            if (Signal.SEARCH in signals) add("원본-색인 불일치 복구")
        }.ifEmpty { listOf("핵심 데이터 정합성 유지", "단일 DB 장애 시 복구") }
        val tagSignals = signals.take(2).joinToString(" · ") { it.displayName }.ifEmpty { "백엔드 설계" }

        return DomainBoundarySpec(
            domainTag = "내 이력서 · $tagSignals",
            peakMetric = if (peak.isEmpty()) "수치 없음 (1단계에서 정의)" else "${peak.take(3).joinToString(", ")} (이력서 기재)",
            latencyTarget = if (latency.isEmpty()) "수치 없음 (1단계에서 정의)" else "${latency.take(3).joinToString(", ")} (이력서 기재)",
            coreInvariant = invariants.take(3).joinToString(" + "),
            serviceBoundary = "이력서에서 추정한 초기 구조입니다. 본인이 직접 담당한 서비스와 ${
                if (Signal.EXTERNAL in signals) "수정할 수 없는 외부 시스템의 경계" else "다른 팀이 소유한 시스템의 경계"
            }를 먼저 밝히고, 실제와 다른 부분은 화이트보드에서 고치세요.",
            outOfScope = "이력서에 없는 다른 프로젝트, 회원 인증, 어드민 UI",
            userFlows = buildUserFlows(signals),
        )
    }

    private fun buildUserFlows(signals: Set<Signal>): List<String> = buildList {
        add("유저 또는 호출 시스템이 이 프로젝트의 핵심 기능을 요청")
        if (Signal.SEARCH in signals) add("검색 조건에 맞는 결과를 색인에서 찾아 응답")
        if (Signal.CACHE in signals) add("자주 조회하는 데이터는 캐시에서 응답하고, 없으면 원본 DB에서 조회")
        add("변경 내용을 DB에 저장하고 처리 결과를 응답")
        if (Signal.QUEUE in signals || Signal.BATCH in signals) add("응답 이후의 후속 작업은 이벤트 또는 배치로 처리")
        add(
            if (Signal.EXTERNAL in signals) "외부 시스템이 느리거나 실패하면 대체 응답을 주거나 상태를 확인한 뒤 재처리"
            else "요청이 몰리거나 DB에 장애가 나면 실패를 알리고 안전하게 재시도"
        )
    }.mapIndexed { index, flow -> "${index + 1}. $flow" }

    /** 단일 DB(경고)는 항상, 외부 의존성이 있으면 미보호 동기 호출(블로커)까지 의도적으로 남긴다. */
    private fun buildWhiteboard(scenarioId: String, source: String, signals: Set<Signal>): WhiteboardGraph {
        val nodes = mutableListOf(
            WhiteboardNode("n-client", "Client", NodeKind.CLIENT, redundant = true, x = 30.0, y = 235.0),
            WhiteboardNode(
                "n-gw",
                if (Signal.RATE_LIMIT in signals) "Rate Limit GW" else "API Gateway",
                NodeKind.GATEWAY, redundant = true, x = 240.0, y = 235.0,
            ),
            WhiteboardNode("n-svc", "Core Service", NodeKind.SERVICE, redundant = true, x = 450.0, y = 235.0),
            WhiteboardNode("n-db", databaseLabel(source), NodeKind.DATABASE, redundant = false, x = 690.0, y = 300.0),
        )
        val edges = mutableListOf(
            WhiteboardEdge("n-client", "n-gw", CallMode.SYNC, hasTimeoutOrCb = true),
            WhiteboardEdge("n-gw", "n-svc", CallMode.SYNC, hasTimeoutOrCb = true),
            WhiteboardEdge("n-svc", "n-db", CallMode.SYNC, hasTimeoutOrCb = true),
        )
        val usesOutbox = OUTBOX.containsMatchIn(source)

        if (Signal.CACHE in signals) {
            val label = if (REDIS.containsMatchIn(source)) "Redis" else "Cache"
            nodes += WhiteboardNode("n-cache", label, NodeKind.CACHE, redundant = true, x = 690.0, y = 40.0)
            edges += WhiteboardEdge("n-svc", "n-cache", CallMode.SYNC, hasTimeoutOrCb = true)
        }
        if (Signal.QUEUE in signals) {
            nodes += WhiteboardNode("n-queue", queueLabel(source), NodeKind.QUEUE, redundant = true, x = 690.0, y = 170.0)
            // Outbox 구조에서는 서비스가 직접 발행하지 않고 릴레이가 발행한다
            if (!usesOutbox) edges += WhiteboardEdge("n-svc", "n-queue", CallMode.ASYNC, hasTimeoutOrCb = false)
        }
        if (Signal.BATCH in signals) {
            val label = if (usesOutbox) "Outbox Relay" else "Batch Worker"
            nodes += WhiteboardNode("n-batch", label, NodeKind.SERVICE, redundant = true, x = 910.0, y = 235.0)
            edges += WhiteboardEdge("n-db", "n-batch", CallMode.ASYNC, hasTimeoutOrCb = false)
            if (usesOutbox && Signal.QUEUE in signals) {
                edges += WhiteboardEdge("n-batch", "n-queue", CallMode.ASYNC, hasTimeoutOrCb = false)
            }
        }
        if (Signal.SEARCH in signals) {
            nodes += WhiteboardNode("n-search", "Search Index", NodeKind.DATABASE, redundant = true, x = 450.0, y = 60.0)
            edges += WhiteboardEdge("n-svc", "n-search", CallMode.SYNC, hasTimeoutOrCb = true)
        }
        if (Signal.EXTERNAL in signals) {
            val label = if (PAYMENT_GATEWAY.containsMatchIn(source)) "External PG API" else "External API"
            nodes += WhiteboardNode("n-ext", label, NodeKind.EXTERNAL_API, redundant = true, x = 690.0, y = 430.0)
            edges += WhiteboardEdge("n-svc", "n-ext", CallMode.SYNC, hasTimeoutOrCb = false)
        }
        return WhiteboardGraph(scenarioId, nodes, edges)
    }

    private fun databaseLabel(source: String): String =
        DATABASE_LABELS.firstOrNull { (token, _) -> source.contains(token, ignoreCase = true) }?.second ?: "Main DB"

    private fun queueLabel(source: String): String =
        QUEUE_LABELS.firstOrNull { (token, _) -> source.contains(token, ignoreCase = true) }?.second ?: "Message Queue"

    private companion object {
        const val DEFAULT_LEVEL = "Senior Backend (4~6년 차)"
        const val MAX_TITLE_LENGTH = 80
        const val MAX_METRICS = 6

        val WHITESPACE = Regex("""\s+""")
        val METRIC = Regex(
            """(?<![\d.,a-z])\d[\d,]*(?:\.\d+)?\s*(?:[만억천]?\s*(?:(?:rps|tps|qps|ms)(?![a-z])|%|건)|[만억])""",
            RegexOption.IGNORE_CASE,
        )
        val THROUGHPUT = Regex("""[rtq]ps$""", RegexOption.IGNORE_CASE)
        val OUTBOX = Regex("""outbox|아웃박스""", RegexOption.IGNORE_CASE)
        val REDIS = Regex("""redis|레디스""", RegexOption.IGNORE_CASE)
        val PAYMENT_GATEWAY = Regex("""결제사|${word("pg")}""", RegexOption.IGNORE_CASE)
        val DATABASE_LABELS = listOf(
            "mysql" to "MySQL", "mariadb" to "MariaDB", "postgres" to "PostgreSQL",
            "oracle" to "Oracle", "mongodb" to "MongoDB", "dynamodb" to "DynamoDB",
        )
        val QUEUE_LABELS = listOf("kafka" to "Kafka", "카프카" to "Kafka", "rabbitmq" to "RabbitMQ", "sqs" to "SQS")
    }
}

/** 영문 약어가 다른 영단어의 일부로 잡히지 않게 한다. 한글 조사("PG사", "DB에")는 허용한다. */
private fun word(alternatives: String): String = "(?<![a-z0-9])(?:$alternatives)(?![a-z0-9])"
