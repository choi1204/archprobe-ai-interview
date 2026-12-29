package com.archprobe.gateway.service

import com.archprobe.gateway.domain.*
import com.archprobe.gateway.engine.WhiteboardGraphAnalyzer
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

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

    private val dynamicBlueprints = ConcurrentHashMap<String, ScenarioBlueprint>()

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
        ScenarioBlueprint(
            scenarioId = "kr-payment-settlement-reconciliation",
            title = "결제 승인·취소 이중 원장 정합성 및 PG 정산 대사(Reconciliation)",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "커머스 결제 서버가 여러 PG를 통해 승인·부분취소·망취소를 처리합니다. PG 응답 유실이나 서버 크래시가 발생해도 이중 승인과 초과 취소를 막고, 다음 날 도착하는 PG 정산 파일과 내부 원장의 불일치를 자동으로 찾아 보정하도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 피크 승인 TPS와 지연 목표를 정하고, 절대 깨지면 안 되는 금전 불변식(차변·대변 합계, 취소 한도)과 익일 정산 대사의 완료 시한을 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 같은 주문의 결제 재시도로 이중 승인이 나지 않게 할 멱등 결제 키 계약과, PG 타임아웃처럼 결과를 모르는 상태의 응답·조회·망취소 계약을 어떻게 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 좌측 캔버스에 결제 서비스, 원장 DB, PG, 정산 대사 배치를 배치·연결하고, 승인/부분취소/망취소 상태 전이와 이중 원장 기록 흐름을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] PG 승인은 성공했는데 내부 커밋이 실패했다면 정산 파일 대사에서 어떻게 분류하고 보정하나요? 또한 망취소와 늦은 승인 응답이 겹치거나 부분취소가 동시에 들어올 때 한도 초과를 어떻게 막나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "승인 TPS·지연 목표 수치화" to listOf("tps", "rps", "p99", "ms", "초당"),
                    "금전 불변식과 정산 대사 시한 정의" to listOf("차변", "대변", "불변식", "이중 승인", "초과 취소", "취소액", "d+1", "정산"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "멱등 결제 키와 동일 키 재요청 처리" to listOf("멱등", "idempoten", "유니크", "unique"),
                    "결과 불명(UNKNOWN) 상태 조회 및 망취소 계약" to listOf("unknown", "처리중", "pending", "결과 조회", "상태 조회", "망취소"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "승인·취소 상태 전이와 이중 원장 기록" to listOf("상태 머신", "상태 전이", "이중 원장", "double-entry", "복식", "분개"),
                    "PG 호출 격리와 정산 대사 배치 분리" to listOf("서킷", "circuit", "타임아웃", "timeout", "대사 배치", "정산 파일"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "PG 정산 파일 불일치 분류 및 역분개 보정" to listOf("역분개", "보정 분개", "보정 전표", "불일치"),
                    "망취소 경합·동시 부분취소 한도 제어" to listOf("버전", "version", "행 잠금", "행 락", "for update", "조건부 갱신", "cas"),
                ),
            ),
            bluffingPatterns = listOf(
                "멱등 키만 있으면 PG와 내부 원장이 항상 일치해 정산 대사가 필요 없다는 주장" to listOf("정산 대사는 아예 필요 없"),
                "승인 타임아웃을 실패로 단정해 재결제해도 이중 승인이 없다는 주장" to listOf("타임아웃은 무조건 실패로 보고"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-payment-settlement-reconciliation",
                nodes = listOf(
                    WhiteboardNode("n-client", "Checkout App", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-pay", "Payment Service", NodeKind.SERVICE, redundant = true, x = 340.0, y = 210.0),
                    WhiteboardNode("n-ledger", "Ledger MySQL", NodeKind.DATABASE, redundant = false, x = 620.0, y = 310.0),
                    WhiteboardNode("n-pg", "PG Approval API", NodeKind.EXTERNAL_API, redundant = true, x = 770.0, y = 110.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-client", "n-pay", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-pay", "n-ledger", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-pay", "n-pg", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-realtime-orderbook-marketdata",
            title = "초당 수십만 건 실시간 시세·호가 팬아웃 및 WebSocket 백프레셔 격리",
            targetLevel = "Senior / Staff Backend (5년 차+)",
            problemBrief = "장 시작 직후 초당 수십만 건의 호가·체결 이벤트가 발생하고 수십만 명이 WebSocket으로 시세를 구독합니다. 느린 클라이언트가 매칭 엔진이나 다른 구독자를 지연시키지 않으면서, 유실된 구간을 스스로 복구할 수 있는 시세 전파 구조를 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 초당 이벤트 수, 동시 접속·구독 종목 수, p99 전파 지연 목표를 정하고, 호가와 체결 각각에서 병합하거나 버려도 되는 데이터의 범위를 구분해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 최초 스냅샷과 이후 델타를 전달하는 WebSocket 메시지 계약, 종목별 시퀀스 번호, 갭 감지 시 재요청 절차를 어떻게 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 매칭 엔진, 시세 이벤트 로그, 스냅샷 캐시, WebSocket 게이트웨이를 캔버스에 배치·연결하고, 매칭 경로와 팬아웃 경로의 분리 및 종목별 순서 보존 방식을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 일부 클라이언트의 수신 속도가 느려 송신 버퍼가 계속 쌓이면 호가와 체결을 각각 어떻게 처리하나요? 또한 시퀀스 갭이 생겼을 때 스냅샷과 델타를 어떤 순서로 적용해 복구하나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "이벤트량·접속 규모·전파 지연 목표 수치화" to listOf("rps", "tps", "p99", "ms", "초당", "동시 접속"),
                    "호가 병합 허용과 체결 보존 범위 구분" to listOf("호가", "체결", "병합", "유실", "최신"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "스냅샷·델타 메시지와 구독 계약" to listOf("스냅샷", "snapshot", "델타", "delta"),
                    "시퀀스 번호 기반 갭 감지·재요청 계약" to listOf("시퀀스", "sequence", "갭 감지", "재요청"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "매칭 엔진과 시세 팬아웃 파이프라인 분리" to listOf("매칭", "matching", "kafka", "이벤트 로그", "팬아웃", "fan-out"),
                    "종목별 순서 보존과 WebSocket 게이트웨이 확장" to listOf("파티션", "파티셔닝", "partition", "종목별", "종목 단위", "수평 확장"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "느린 클라이언트 백프레셔 격리 및 스냅샷 병합" to listOf("conflation", "백프레셔", "backpressure", "느린 클라이언트", "slow consumer", "송신 버퍼"),
                    "시퀀스 갭 스냅샷·델타 복구" to listOf("시퀀스", "sequence", "갭을", "갭 복구"),
                ),
            ),
            bluffingPatterns = listOf(
                "TCP 기반이므로 재연결·드롭 상황에서도 유실이 없어 시퀀스가 필요 없다는 주장" to listOf("tcp라서 유실이 절대 없"),
                "송신 큐를 무제한으로 늘리면 느린 클라이언트 문제가 사라진다는 주장" to listOf("큐를 무제한으로 늘리면"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-realtime-orderbook-marketdata",
                nodes = listOf(
                    WhiteboardNode("n-match", "Matching Engine", NodeKind.SERVICE, redundant = true, x = 100.0, y = 210.0),
                    WhiteboardNode("n-ws", "WebSocket Gateway", NodeKind.GATEWAY, redundant = true, x = 440.0, y = 210.0),
                    WhiteboardNode("n-snap", "Snapshot Redis", NodeKind.CACHE, redundant = false, x = 440.0, y = 370.0),
                    WhiteboardNode("n-client", "Trading Clients", NodeKind.CLIENT, redundant = true, x = 780.0, y = 210.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-match", "n-ws", CallMode.SYNC, hasTimeoutOrCb = false),
                    WhiteboardEdge("n-ws", "n-snap", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-ws", "n-client", CallMode.ASYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-distributed-rate-limiter",
            title = "멀티 리전 분산 Rate Limiter 및 멀티테넌트 쿼터 격리",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "여러 리전에서 운영하는 공개 API 플랫폼에 테넌트별 요청 한도를 적용하려 합니다. 한 테넌트의 폭주가 다른 테넌트에 번지지 않게 하고, 판정 지연을 최소화하면서 한도 저장소가 장애를 일으켜도 API별로 안전하게 동작하도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 테넌트·API별 한도와 버스트 허용량, 한도 판정에 쓸 수 있는 추가 지연을 정하고, 리전 간 전역 한도에서 허용 가능한 초과율을 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 한도 초과 시 상태 코드와 Retry-After·잔여 한도 헤더, 그리고 테넌트/사용자/API 계층별 쿼터 키의 우선순위를 어떻게 계약하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 게이트웨이, 로컬 캐시, 리전별 Redis, 한도 설정 저장소를 캔버스에 배치·연결하고, Sliding Window와 Token Bucket 중 무엇을 왜 골랐는지와 원자적 차감 방식을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] Redis가 응답하지 않을 때 어떤 API는 Fail-Open, 어떤 API는 Fail-Closed로 두나요? 또한 로컬 캐시에서 배치로 동기화할 때 최대 초과 허용량과 핫 테넌트 키 병목은 어떻게 제어하나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "테넌트별 한도·버스트·판정 지연 목표 수치화" to listOf("rps", "tps", "p99", "ms", "초당", "분당", "버스트", "burst"),
                    "전역 한도 정확도와 가용성 우선순위 합의" to listOf("초과율", "오차", "정확도", "근사", "가용성", "전역 한도"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "429 응답과 재시도 안내 헤더 계약" to listOf("429", "retry-after", "잔여", "remaining"),
                    "테넌트·사용자·API 계층별 쿼터 키" to listOf("테넌트", "tenant", "계층", "쿼터 키", "api key"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "한도 알고리즘 트레이드오프" to listOf("token bucket", "토큰 버킷", "sliding window", "슬라이딩 윈도"),
                    "Redis 원자 연산과 로컬 캐시 하이브리드" to listOf("lua", "원자", "로컬 캐시", "로컬 카운터", "배치 동기화"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "Fail-Open·Fail-Closed 정책 분리" to listOf("fail-open", "fail-closed", "fail open", "fail closed"),
                    "로컬 동기화 초과량과 핫 테넌트 간섭 제어" to listOf("초과 허용량", "초과량", "핫 테넌트", "배치 크기", "리스", "샤딩"),
                ),
            ),
            bluffingPatterns = listOf(
                "단일 Redis INCR만으로 모든 리전의 정확한 전역 한도를 지연 없이 보장한다는 주장" to listOf("incr만 걸면 모든 리전"),
                "Redis 장애를 가정하지 않아 장애 정책이 필요 없다는 주장" to listOf("redis는 죽지 않으니"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-distributed-rate-limiter",
                nodes = listOf(
                    WhiteboardNode("n-client", "Tenant Clients", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-gw", "Regional API Gateway", NodeKind.GATEWAY, redundant = true, x = 340.0, y = 210.0),
                    WhiteboardNode("n-redis", "Global Quota Redis", NodeKind.CACHE, redundant = false, x = 620.0, y = 110.0),
                    WhiteboardNode("n-api", "Tenant API Service", NodeKind.SERVICE, redundant = true, x = 780.0, y = 290.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-client", "n-gw", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-gw", "n-redis", CallMode.SYNC, hasTimeoutOrCb = false),
                    WhiteboardEdge("n-gw", "n-api", CallMode.SYNC, hasTimeoutOrCb = true),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-kafka-outbox-dlt-consistency",
            title = "Transactional Outbox + Kafka DLT 장애 복구 및 파티션 순서 보장",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "주문 서비스가 상태를 변경할 때마다 배송·정산·알림 서비스로 이벤트를 전파합니다. DB 커밋과 이벤트 발행 사이의 유실을 막고, 처리할 수 없는 메시지 하나가 파티션 전체를 멈추거나 같은 주문의 이벤트 순서를 뒤집지 않도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 이벤트 유실·중복에 대한 전달 보장 수준과 발행 지연 목표를 정하고, 순서가 반드시 지켜져야 하는 범위(예: 동일 주문)를 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 컨슈머가 중복과 역전을 판별할 수 있는 이벤트 필드(event_id, 집계 버전 등)와, 재시도 가능한 오류와 불가능한 오류를 구분하는 처리 계약을 설명해 주세요.",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 주문 DB와 Outbox, CDC/Polling 릴레이, Kafka, 컨슈머, DLT를 캔버스에 배치·연결하고, 트랜잭션 경계와 컨슈머 멱등 처리 지점을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 역직렬화할 수 없는 Poison Pill이 들어오면 파티션을 멈추지 않고 어떻게 격리하나요? 또한 실패한 메시지를 Retry Topic으로 보낸 사이 같은 키의 다음 이벤트가 먼저 처리되는 문제는 어떻게 막나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "유실·중복 전달 보장 수준과 발행 지연 목표" to listOf("유실", "중복", "at-least-once", "최소 한 번", "지연"),
                    "동일 키 순서 보장 범위 정의" to listOf("순서", "동일 주문", "같은 주문", "주문별"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "event_id·집계 버전 등 중복·역전 판별 필드" to listOf("event_id", "eventid", "이벤트 id", "버전", "version", "멱등"),
                    "재시도 가능·불가능 오류 분류와 DLT 계약" to listOf("재시도", "retry", "dlt", "오류 분류"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "Outbox 원자적 기록과 릴레이 발행" to listOf("outbox", "아웃박스", "cdc", "debezium", "polling", "폴링"),
                    "컨슈머 멱등성·중복 제거" to listOf("멱등", "idempoten", "유니크", "중복 제거", "처리 이력"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "Poison Pill의 Retry Topic·DLT 격리" to listOf("poison", "dlt", "dlq", "retry topic", "재시도 토픽"),
                    "동일 키 순서 역전 방지와 안전한 재처리" to listOf("앞지르", "역전", "보류", "집계 버전", "키 순서", "키별"),
                ),
            ),
            bluffingPatterns = listOf(
                "Kafka 트랜잭션이 외부 RDB 커밋까지 원자적으로 묶는다는 오개념" to listOf("kafka 트랜잭션만 켜면"),
                "Retry Topic으로 옮겨도 동일 키 순서가 자동 보존된다는 오개념" to listOf("키 순서가 자동으로 유지"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-kafka-outbox-dlt-consistency",
                nodes = listOf(
                    WhiteboardNode("n-order", "Order Service", NodeKind.SERVICE, redundant = true, x = 100.0, y = 210.0),
                    WhiteboardNode("n-db", "Order MySQL", NodeKind.DATABASE, redundant = true, x = 340.0, y = 350.0),
                    WhiteboardNode("n-kafka", "Order Events Kafka", NodeKind.QUEUE, redundant = false, x = 480.0, y = 150.0),
                    WhiteboardNode("n-consumer", "Settlement Consumer", NodeKind.SERVICE, redundant = true, x = 780.0, y = 210.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-order", "n-db", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-order", "n-kafka", CallMode.ASYNC, hasTimeoutOrCb = false),
                    WhiteboardEdge("n-kafka", "n-consumer", CallMode.ASYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-llm-inference-gateway-routing",
            title = "멀티 모델 LLM 추론 게이트웨이, TTFT·토큰 쿼터 및 서킷브레이커 폴백",
            targetLevel = "Senior AI Platform / Backend (5년 차+)",
            problemBrief = "사내 수십 개 서비스가 공용 게이트웨이를 통해 자체 서빙 모델과 외부 LLM 프로바이더를 호출합니다. 스트리밍 체감 속도를 지키면서 팀별 토큰 비용을 통제하고, 프로바이더 429나 장애가 발생해도 품질 저하 범위를 관리하며 응답하도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 첫 토큰 지연(TTFT)과 토큰당 생성 시간(TPOT)의 목표를 각각 정하고, 팀별 RPM/TPM 한도와 장애 시 허용할 모델 다운그레이드 범위를 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] SSE 스트리밍에서 정상 종료·중단·오류를 구분하는 이벤트와 실제 응답 모델·토큰 사용량을 전달하는 계약, 쿼터 초과와 프로바이더 장애의 응답 구분을 설명해 주세요.",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 게이트웨이, 쿼터 저장소, 캐시, 자체 vLLM, 외부 프로바이더를 캔버스에 배치·연결하고, 모델 라우팅과 프로바이더별 격리, 토큰 사전 예약·사후 정산 흐름을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 토큰이 이미 일부 전송된 뒤 프로바이더가 끊기면 어떻게 처리하고 쿼터는 어떻게 정산하나요? 또한 시맨틱 캐시가 비슷하지만 답이 다른 질문에 잘못 적중하는 것을 어떻게 막나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "TTFT·TPOT 분리 지연 목표" to listOf("ttft", "tpot", "첫 토큰", "토큰당"),
                    "토큰 쿼터와 다운그레이드 허용 범위" to listOf("tpm", "rpm", "쿼터", "한도", "다운그레이드", "비용"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "스트리밍 종료·오류 및 사용량 이벤트 계약" to listOf("sse", "스트리밍", "usage", "사용량", "종료 이벤트"),
                    "쿼터 초과와 프로바이더 장애 응답 구분" to listOf("429", "503", "retry-after", "재시도"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "모델 라우팅과 프로바이더별 서킷브레이커 격리" to listOf("라우터", "라우팅", "routing", "서킷", "circuit", "커넥션 풀"),
                    "토큰 사전 예약·사후 정산" to listOf("예약", "정산", "reserve", "tpm", "토큰 쿼터"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "첫 토큰 전후 폴백 경계와 쿼터 정산" to listOf("첫 토큰", "다운그레이드", "하위 모델", "폴백", "fallback"),
                    "프롬프트·시맨틱 캐시 격리 및 오적중 방지" to listOf("시맨틱 캐시", "semantic cache", "프롬프트 캐시", "유사도", "오적중"),
                ),
            ),
            bluffingPatterns = listOf(
                "다른 모델이 끊긴 스트림을 동일하게 이어서 생성할 수 있다는 주장" to listOf("끊긴 토큰부터 똑같이 이어서"),
                "유사도 임계값 하나로 시맨틱 캐시 오적중이 사라진다는 주장" to listOf("오답 재사용 없이"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-llm-inference-gateway-routing",
                nodes = listOf(
                    WhiteboardNode("n-app", "Internal AI Apps", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-gw", "LLM Gateway", NodeKind.GATEWAY, redundant = true, x = 340.0, y = 210.0),
                    WhiteboardNode("n-vllm", "Self-hosted vLLM", NodeKind.SERVICE, redundant = true, x = 680.0, y = 330.0),
                    WhiteboardNode("n-llm", "External LLM Provider", NodeKind.EXTERNAL_API, redundant = true, x = 770.0, y = 110.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-app", "n-gw", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-gw", "n-vllm", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-gw", "n-llm", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-ad-bidding-rtb-latency",
            title = "초저지연(p99 < 50ms) 실시간 광고 입찰(RTB) 및 피처 스토어 서빙",
            targetLevel = "Senior / Staff Backend (5년 차+)",
            problemBrief = "광고 거래소의 입찰 요청에 p99 50ms 안에 응답해야 합니다. 수많은 캠페인에서 후보를 추리고 사용자 피처와 모델 점수를 결합해 입찰가를 정하되, 일부 의존성이 느려져도 제한 시간을 지키고 광고주 예산을 과도하게 초과하지 않도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 입찰 QPS와 네트워크 왕복을 포함한 50ms 버짓을 정하고, 응답률·모델 품질·예산 초과 허용치 중 무엇을 먼저 지킬지 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 입찰 요청의 데드라인 전달과 시간 초과 시 no-bid 응답, 낙찰·노출 통지의 중복 제거 계약을 어떻게 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 입찰 서버, 후보 인덱스, 피처 스토어, 모델 추론, 예산 이벤트 경로를 캔버스에 배치·연결하고, 단계별 지연 버짓과 온라인·오프라인 경로 분리를 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 피처 스토어 레플리카 하나가 느려져 p99가 튈 때 헤징을 언제, 얼마나 보내나요? 또한 입찰 서버 수백 대가 예산을 중앙 잠금 없이 나눠 쓸 때 초과 집행을 어떻게 제한하나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "입찰 QPS와 50ms 지연 버짓 수치화" to listOf("qps", "rps", "p99", "ms", "버짓"),
                    "응답률·품질·예산 우선순위 분리" to listOf("응답률", "no-bid", "예산", "품질", "우선순위"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "데드라인 전달과 no-bid 응답 계약" to listOf("데드라인", "deadline", "no-bid", "tmax", "204", "시간 초과"),
                    "낙찰·노출 통지 중복 제거" to listOf("낙찰", "노출", "입찰 id", "bid id", "중복", "멱등"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "후보 추출·피처 조회·추론 단계별 버짓 분리" to listOf("후보", "피처", "feature", "추론", "경량 모델"),
                    "온라인 서빙과 오프라인·예산 이벤트 경로 분리" to listOf("온라인", "오프라인", "kafka", "비동기", "로컬 캐시", "redis"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "테일 레이턴시 헤징 상한과 서킷브레이커 폴백" to listOf("헤징", "hedg", "서킷", "circuit", "경량 모델"),
                    "분산 예산 Pacing과 초과 집행 상한" to listOf("pacing", "페이싱", "리스", "초과 집행", "예산 배분"),
                ),
            ),
            bluffingPatterns = listOf(
                "입찰마다 중앙 DB 행 잠금으로 예산을 갱신해도 50ms를 지킨다는 주장" to listOf("입찰마다 중앙 db 예산 행을 잠그고"),
                "전체 요청 헤징이 추가 부하 없이 테일 레이턴시를 없앤다는 주장" to listOf("부하 증가 없이 테일"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-ad-bidding-rtb-latency",
                nodes = listOf(
                    WhiteboardNode("n-adx", "Ad Exchange", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-bid", "Bidder Service", NodeKind.SERVICE, redundant = true, x = 340.0, y = 210.0),
                    WhiteboardNode("n-feature", "Online Feature Redis", NodeKind.CACHE, redundant = false, x = 620.0, y = 90.0),
                    WhiteboardNode("n-model", "Model Scoring API", NodeKind.EXTERNAL_API, redundant = true, x = 790.0, y = 210.0),
                    WhiteboardNode("n-budget", "Campaign Budget MySQL", NodeKind.DATABASE, redundant = true, x = 620.0, y = 350.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-adx", "n-bid", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-bid", "n-feature", CallMode.SYNC, hasTimeoutOrCb = false),
                    WhiteboardEdge("n-bid", "n-model", CallMode.SYNC, hasTimeoutOrCb = false),
                    WhiteboardEdge("n-bid", "n-budget", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-geo-local-search-index",
            title = "위치 기반 실시간 동네 매물·상점 검색 및 공간 인덱스 갱신",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "사용자가 현재 위치 주변의 중고 매물과 상점을 검색합니다. 도심과 외곽의 밀도 차이가 크고 매물은 수시로 등록·품절됩니다. 경계에 걸친 매물을 빠뜨리지 않으면서 빠르게 검색하고, 변경 사항을 검색 결과에 제때 반영하도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 검색 QPS·p99 지연과 읽기/쓰기 비율을 정하고, 매물 등록·품절이 검색에 반영되기까지 허용할 지연을 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 중심 좌표·반경·정렬 조건과 커서 페이지네이션 계약, 결과가 부족할 때의 반경 확장 규칙과 위치 정밀도 노출 제한을 어떻게 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 매물 서비스, 원본 DB, 변경 이벤트, 검색 인덱스, 캐시를 캔버스에 배치·연결하고, Geohash/H3/QuadTree 중 선택한 공간 인덱스와 증분 동기화 흐름을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 사용자가 셀 경계에 서 있을 때 바로 옆 매물이 누락되는 문제를 어떻게 해결하나요? 또한 인덱스 갱신이 밀리거나 이벤트가 역전될 때 품절 매물 노출을 어떻게 줄이고 랭킹에는 무엇을 결합하나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "검색 QPS·지연과 읽기/쓰기 비율 수치화" to listOf("qps", "rps", "p99", "ms", "읽기"),
                    "등록·품절 반영 지연 허용 기준" to listOf("품절", "신선도", "반영", "최종 일관성", "eventual"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "좌표·반경·커서 페이지네이션 계약" to listOf("반경", "좌표", "커서", "cursor", "페이지"),
                    "반경 확장 규칙과 위치 정밀도 제한" to listOf("확장", "정밀도", "개인정보", "마스킹"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "공간 인덱스 선택과 셀 크기 트레이드오프" to listOf("geohash", "h3", "quadtree", "쿼드트리", "공간 인덱스"),
                    "원본 쓰기와 검색 읽기 분리 및 증분 동기화" to listOf("cdc", "증분", "kafka", "이벤트", "읽기 경로", "색인"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "셀 경계 이웃 조회와 실제 거리 재필터링" to listOf("이웃 셀", "인접 셀", "k-ring", "gridDisk", "재필터링"),
                    "인덱스 지연·역전 대응과 랭킹 결합" to listOf("버전", "version", "재확인", "재색인", "거리 감쇠"),
                ),
            ),
            bluffingPatterns = listOf(
                "Geohash 접두사 일치만으로 경계 매물까지 모두 찾는다는 주장" to listOf("경계 처리는 필요 없"),
                "검색 인덱스가 원본과 지연 없이 항상 일치한다는 주장" to listOf("동기화 지연은 항상 0"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-geo-local-search-index",
                nodes = listOf(
                    WhiteboardNode("n-user", "Local App Users", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-search", "Local Search Service", NodeKind.SERVICE, redundant = true, x = 340.0, y = 210.0),
                    WhiteboardNode("n-db", "Listing MySQL", NodeKind.DATABASE, redundant = false, x = 620.0, y = 320.0),
                    WhiteboardNode("n-map", "External Map API", NodeKind.EXTERNAL_API, redundant = true, x = 770.0, y = 110.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-user", "n-search", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-search", "n-db", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-search", "n-map", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-payment-ledger-idempotency",
            title = "결제 승인·원장 정합성 & 이중 결제·PG 타임아웃 복구",
            targetLevel = "Senior Backend (4~6년 차)",
            problemBrief = "온라인 결제 승인 서버가 외부 PG를 호출하는 도중 타임아웃이 발생하면 돈이 빠져나갔는지 알 수 없습니다. 사용자의 연타와 클라이언트 재시도가 겹쳐도 이중 결제를 막고, 승인 결과를 재조회로 확정하며, 포인트 차감·주문 확정이 중간에 실패해도 수정 불가능한 원장으로 모든 금액 변화를 추적할 수 있도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 피크 승인 TPS와 p99 지연 목표를 정하고, 이중 결제 0건·원장 합계 일치처럼 절대 깨지면 안 되는 불변식과 '승인 결과 불명' 건을 확정해야 하는 시한을 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 멱등 키의 생성 주체·범위·보관 기간, 같은 키로 동시에 들어오거나 금액이 달라진 요청의 처리, 그리고 결과가 확정되지 않았을 때의 응답과 조회 계약을 어떻게 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 좌측 캔버스에 결제 서비스, 멱등 저장소, 원장 DB, 이벤트 큐, 외부 PG를 배치·연결하고, append-only 원장 기록과 포인트·주문을 잇는 Saga/보상 트랜잭션 흐름을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] PG는 승인했는데 응답 직전에 타임아웃이 나고 서버까지 재시작됐다면 어떻게 결과를 확정하나요? 또한 승인 이후 포인트 차감이 실패해 보상 취소를 보냈는데 그 취소마저 실패하면 원장과 Saga 상태는 어떻게 남나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "승인 TPS·지연 목표 수치화" to listOf("tps", "rps", "p99", "ms", "초당"),
                    "이중 결제 방지·원장 불변식과 결과 확정 시한" to listOf("이중 결제", "중복 결제", "불변식", "원장 합계", "확정 시한"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "멱등 키 범위와 동일 키·다른 금액 처리" to listOf("멱등", "idempoten", "유니크", "unique"),
                    "결과 불명 상태 응답과 조회 계약" to listOf("202", "unknown", "처리중", "pending", "결과 조회", "상태 조회"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "불변 append-only 원장 기록" to listOf("append-only", "추가 전용", "불변 원장", "분개", "insert-only"),
                    "PG 호출 격리와 Saga 보상 흐름" to listOf("saga", "사가", "보상", "서킷", "circuit", "타임아웃", "timeout"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "PG 타임아웃 결과 재조회 및 상태 확정" to listOf("재조회", "결과 조회", "조회 api", "복구 워커", "unknown"),
                    "보상 실패 재시도와 원장 반대 분개" to listOf("보상 트랜잭션", "보상 취소", "반대 분개", "역분개"),
                ),
            ),
            bluffingPatterns = listOf(
                "DB 트랜잭션으로 외부 PG 승인까지 롤백할 수 있다는 주장" to listOf("DB 트랜잭션을 롤백하면 PG 승인도 함께 취소"),
                "원장 금액을 직접 UPDATE로 고쳐도 추적성에 문제가 없다는 주장" to listOf("원장 행을 UPDATE로 덮어쓰면 충분"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-payment-ledger-idempotency",
                nodes = listOf(
                    WhiteboardNode("n-client", "Checkout Client", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-pay", "Payment API", NodeKind.SERVICE, redundant = true, x = 340.0, y = 210.0),
                    WhiteboardNode("n-ledger", "Payment Ledger DB", NodeKind.DATABASE, redundant = false, x = 620.0, y = 320.0),
                    WhiteboardNode("n-pg", "External PG API", NodeKind.EXTERNAL_API, redundant = true, x = 770.0, y = 110.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-client", "n-pay", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-pay", "n-ledger", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-pay", "n-pg", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-reco-serving-fallback",
            title = "1P/3P 추천 결정 API 서빙 파이프라인 & SLA 폴백 라우팅",
            targetLevel = "Senior / Staff Backend (5년 차+)",
            problemBrief = "홈·상품 상세 지면의 추천 결정 API가 자체 추천 모델(1P)과 외부 추천 솔루션(3P)을 지면·실험군별로 라우팅합니다. 추천 엔진이 준 순서와 성과 측정용 tracker를 훼손하지 않으면서 가격·재고 같은 상품 메타를 보강하고, 어느 한쪽이 느려져도 p99 150ms 안에 룰 기반 폴백으로 지면을 채우도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 지면별 피크 QPS와 p99 150ms 안에서의 구간별 지연 버짓을 정하고, 추천 품질·지면 노출률·성과 측정 정확도 중 장애 시 무엇을 먼저 지킬지 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 1P와 3P의 서로 다른 응답을 하나로 통일하면서 추천 순서, tracker, 실제 응답 출처(1P/3P/폴백)를 어떻게 표현하고, 빈 결과나 일부 결과는 어떤 계약으로 내려주시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 좌측 캔버스에 추천 결정 API, 1P 모델 서빙, 3P 외부 API, 상품 메타 캐시, 폴백 저장소를 배치·연결하고, 라우팅·메타 보강·폴백 경로가 서로의 자원을 고갈시키지 않는 구조를 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 3P 응답이 140ms로 느려진 채 에러는 나지 않는다면 메타 보강 시간까지 어떻게 확보하나요? 또한 품절 상품을 제거하거나 폴백으로 전환할 때 추천 순서와 tracker가 어긋나 성과가 잘못 집계되는 문제를 어떻게 막나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "지면 QPS와 150ms 지연 버짓 수치화" to listOf("qps", "rps", "p99", "ms", "초당"),
                    "추천 품질·노출률·측정 정확도 우선순위" to listOf("노출률", "우선순위", "폴백", "fallback", "품질", "빈 지면"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "추천 순서와 tracker 보존 계약" to listOf("tracker", "트래커", "순서", "rank", "추적"),
                    "응답 출처 표기 및 빈·부분 결과 계약" to listOf("source", "출처", "빈 결과", "부분 결과", "fallback", "폴백"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "1P/3P 라우팅과 상품 메타 보강 분리" to listOf("라우팅", "라우터", "router", "어댑터", "메타 보강", "메타 캐시"),
                    "공급자별 타임아웃·자원 격리와 룰 기반 폴백" to listOf("서킷", "circuit", "타임아웃", "timeout", "벌크헤드", "bulkhead", "격리"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "구간별 데드라인과 느린 공급자 격리" to listOf("데드라인", "deadline", "지연 버짓", "벌크헤드", "bulkhead", "느린 호출"),
                    "필터링·폴백 시 순서와 tracker 정합성" to listOf("tracker", "트래커", "원래 순서", "순위 보존"),
                ),
            ),
            bluffingPatterns = listOf(
                "하위 호출마다 전체 SLA와 같은 타임아웃을 주어도 SLA가 지켜진다는 주장" to listOf("각각 타임아웃 150ms를 주면 전체도 150ms"),
                "폴백 상품에 기존 추천 tracker를 재사용해도 성과 집계가 정확하다는 주장" to listOf("폴백 상품에 3P tracker를 그대로 붙여도"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-reco-serving-fallback",
                nodes = listOf(
                    WhiteboardNode("n-app", "Commerce App", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-reco", "Reco Decision API", NodeKind.SERVICE, redundant = true, x = 320.0, y = 210.0),
                    WhiteboardNode("n-model", "1P Model Serving", NodeKind.SERVICE, redundant = true, x = 570.0, y = 110.0),
                    WhiteboardNode("n-meta", "Product Meta Redis", NodeKind.CACHE, redundant = false, x = 570.0, y = 330.0),
                    WhiteboardNode("n-3p", "3P Reco API", NodeKind.EXTERNAL_API, redundant = true, x = 800.0, y = 210.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-app", "n-reco", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-reco", "n-model", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-reco", "n-meta", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-reco", "n-3p", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
        ScenarioBlueprint(
            scenarioId = "kr-realtime-push-fanout",
            title = "대규모 이벤트 정각 푸시 알림 팬아웃 & 다운스트림 백프레셔 제어",
            targetLevel = "Senior / Staff Backend (5년 차+)",
            problemBrief = "정각에 시작하는 이벤트 알림을 수백만 명의 세그먼트에 몇 분 안에 발송해야 합니다. 같은 시스템으로 인증·결제 알림도 나가므로 대량 발송이 이를 막아서는 안 됩니다. FCM/APNs의 발송 한도를 넘기지 않으면서 워커 재시작과 재시도에도 중복 발송을 최소화하도록 설계하세요.",
            stagePrompts = mapOf(
                InterviewStage.REQUIREMENTS to "[1단계: 요구사항 확정] 대상자 수와 발송 완료 시한에서 필요한 초당 발송량을 계산하고, 인증·결제 알림과 마케팅 알림의 지연 목표, 늦은 알림의 폐기 기준과 중복 허용 범위를 정의해 주세요.",
                InterviewStage.API_CONTRACT to "[2단계: API 계약] 캠페인 예약·중단·진행률 조회 API와 알림 한 건을 식별하는 중복 방지 키, 우선순위와 만료 시각(TTL)을 어떤 계약으로 설계하시겠습니까?",
                InterviewStage.HIGH_LEVEL_DESIGN to "[3단계: HLD 화이트보드 설계] 좌측 캔버스에 캠페인 서비스, 세그먼트 저장소, Kafka, 발송 워커, FCM/APNs를 배치·연결하고, 대상자 청킹과 우선순위별 큐 분리, 발송 속도 제어 흐름을 설명해 주세요.",
                InterviewStage.DEEP_DIVE to "[4단계: Deep Dive 압박] 정각 직후 FCM이 429를 반환하기 시작하면 워커와 큐는 어떻게 속도를 줄이고 다시 올리나요? 또한 FCM 전송은 성공했는데 발송 기록 직전에 워커가 죽으면 중복 발송을 어디까지 막을 수 있나요?",
            ),
            stageKeywordGroups = mapOf(
                InterviewStage.REQUIREMENTS to listOf(
                    "대상자 규모와 초당 발송량·완료 시한 수치화" to listOf("tps", "rps", "초당", "만 명", "만 건", "p99"),
                    "알림 등급별 지연·만료·중복 허용 기준" to listOf("인증", "마케팅", "중복", "만료", "폐기", "ttl"),
                ),
                InterviewStage.API_CONTRACT to listOf(
                    "수신자 단위 중복 방지 키" to listOf("멱등", "idempoten", "dedup", "중복 방지", "유니크", "unique"),
                    "캠페인 제어와 우선순위·만료 계약" to listOf("중단", "취소", "우선순위", "priority", "만료", "ttl", "진행률"),
                ),
                InterviewStage.HIGH_LEVEL_DESIGN to listOf(
                    "세그먼트 청킹과 우선순위 큐 분리" to listOf("청크", "청킹", "chunk", "파티션", "partition", "우선순위", "토픽 분리"),
                    "FCM/APNs 발송 속도 제어와 장애 격리" to listOf("레이트 리밋", "rate limit", "토큰 버킷", "token bucket", "백프레셔", "backpressure", "서킷", "타임아웃"),
                ),
                InterviewStage.DEEP_DIVE to listOf(
                    "429 대응 백프레셔와 점진적 속도 회복" to listOf("백프레셔", "backpressure", "retry-after", "백오프", "backoff", "토큰 버킷"),
                    "워커 재시작 시 중복 발송 방지와 잔여 한계" to listOf("중복 방지 키", "dedup", "멱등", "collapse", "선점"),
                ),
            ),
            bluffingPatterns = listOf(
                "컨슈머를 늘리기만 하면 외부 푸시 발송 한도와 무관하게 처리량이 는다는 주장" to listOf("파티션과 컨슈머만 늘리면 FCM 한도와 상관없이"),
                "Kafka 오프셋 커밋만으로 외부 푸시가 정확히 한 번 발송된다는 주장" to listOf("오프셋 커밋만 하면 푸시는 정확히 한 번"),
            ),
            starterWhiteboard = WhiteboardGraph(
                scenarioId = "kr-realtime-push-fanout",
                nodes = listOf(
                    WhiteboardNode("n-admin", "Campaign Admin", NodeKind.CLIENT, redundant = true, x = 70.0, y = 210.0),
                    WhiteboardNode("n-campaign", "Campaign Service", NodeKind.SERVICE, redundant = true, x = 300.0, y = 210.0),
                    WhiteboardNode("n-queue", "Shared Push Kafka", NodeKind.QUEUE, redundant = false, x = 530.0, y = 210.0),
                    WhiteboardNode("n-worker", "Push Worker", NodeKind.SERVICE, redundant = true, x = 740.0, y = 210.0),
                    WhiteboardNode("n-push", "FCM / APNs", NodeKind.EXTERNAL_API, redundant = true, x = 940.0, y = 110.0),
                ),
                edges = listOf(
                    WhiteboardEdge("n-admin", "n-campaign", CallMode.SYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-campaign", "n-queue", CallMode.ASYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-queue", "n-worker", CallMode.ASYNC, hasTimeoutOrCb = true),
                    WhiteboardEdge("n-worker", "n-push", CallMode.SYNC, hasTimeoutOrCb = false),
                ),
            ),
        ),
    ).associateBy { it.scenarioId }

    fun listScenarios(): List<ScenarioBlueprint> = blueprints.values.toList()

    /** 이력서 기반 시나리오를 등록한다. 공개 목록(listScenarios)에는 노출하지 않는다. */
    fun registerDynamicScenario(bp: ScenarioBlueprint) {
        require(bp.scenarioId !in blueprints) { "고정 시나리오 ID는 덮어쓸 수 없습니다: ${bp.scenarioId}" }
        dynamicBlueprints[bp.scenarioId] = bp
    }

    fun getScenario(scenarioId: String): ScenarioBlueprint =
        blueprints[scenarioId] ?: dynamicBlueprints[scenarioId] ?: throw IllegalArgumentException("존재하지 않는 시나리오 ID입니다: $scenarioId")

    fun evaluateTurnWithWhiteboard(
        scenarioId: String,
        stage: InterviewStage,
        candidateAnswer: String,
        whiteboard: WhiteboardGraph?,
        bp: ScenarioBlueprint = getScenario(scenarioId),
    ): RubricEvaluation {

        // 판정할 신호가 부족하면 깊이를 추측하지 않고 판정을 보류한다 (oralDepth/evidenceGrade는 최저값 자리표시자)
        if (candidateAnswer.trim().length < MIN_JUDGEABLE_ANSWER_LENGTH) {
            return RubricEvaluation(
                scenarioId = scenarioId,
                stage = stage,
                oralDepth = OralDepth.I1,
                evidenceGrade = EvidenceGrade.U,
                bluffingDetected = false,
                satisfiedCheckpoints = emptyList(),
                detectedGaps = emptyList(),
                nextProbeLens = ProbeLens.ANCHOR,
                stageGatePassed = false,
                followupQuestion = "[ANCHOR] 답변이 짧아 아직 판정하기 어렵습니다. 어떤 컴포넌트를 선택했고 요청과 데이터가 어떤 순서로 흐르는지, 그렇게 설계한 이유와 함께 구체적으로 설명해 주시겠어요?",
                abstained = true,
                abstainReason = "INSUFFICIENT_SIGNAL",
            )
        }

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

    private companion object {
        const val MIN_JUDGEABLE_ANSWER_LENGTH = 20
    }
}
