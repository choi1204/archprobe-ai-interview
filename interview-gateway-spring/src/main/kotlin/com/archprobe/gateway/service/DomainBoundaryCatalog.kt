package com.archprobe.gateway.service

import java.util.concurrent.ConcurrentHashMap

data class DomainBoundarySpec(
    val domainTag: String,
    val peakMetric: String,
    val latencyTarget: String,
    val coreInvariant: String,
    val serviceBoundary: String,
    val outOfScope: String,
    /** 유저(또는 호출자)가 실제로 겪는 순서. "1. ..." 형식의 번호를 포함한다. */
    val userFlows: List<String>,
)

object DomainBoundaryCatalog {

    private val dynamicSpecs = ConcurrentHashMap<String, DomainBoundarySpec>()

    private val specs: Map<String, DomainBoundarySpec> = mapOf(
        "kr-coupon-burst-isolation" to DomainBoundarySpec(
            domainTag = "커머스 · 전시/프로모션",
            peakMetric = "8,000 RPS (정각 1분 70% 집중)",
            latencyTarget = "p99 < 250ms (전시 배너 우선 보호)",
            coreInvariant = "쿠폰 초과 발급 0건 + 외부 API 장애 시 배너 부분 폴백",
            serviceBoundary = "현재 메인 프로모션 BFF(Promotion Service)가 전시 배너와 외부 쿠폰/혜택 API를 함께 조합합니다. 같은 서비스 내 Bulkhead/CB로 격리할지 별도 서비스로 분리할지는 지원자가 트레이드오프로 제안합니다.",
            outOfScope = "회원 인증/로그인, 어드민 쿠폰 등록 UI, 정산 회계 시스템",
            userFlows = listOf(
                "1. 유저가 메인 진입 시 전시 배너와 쿠폰 발급 가능 여부를 함께 조회",
                "2. 정각에 800종 중 원하는 쿠폰의 발급 버튼 클릭 (연타·재시도 포함)",
                "3. 수량이 남아 있으면 1인 1매로 발급하고 내 쿠폰함에 표시",
                "4. 선착순 소진 시 품절 응답, 외부 쿠폰/혜택 API 장애 시 쿠폰 영역만 숨기고 배너는 정상 노출",
            ),
        ),
        "kr-multipod-traffic-replayer" to DomainBoundarySpec(
            domainTag = "플랫폼 · 대용량 부하검증",
            peakMetric = "50,000 RPS (운영 1만 RPS × 5배속)",
            latencyTarget = "스케줄 오차 < 100ms · Fail-closed 기동",
            coreInvariant = "운영 환경 오발송 0건 + 느린 타깃 1개가 전체 워커를 막지 않음",
            serviceBoundary = "로그 수집기(S3/Kafka 적재)는 이미 완료되어 있으며, 본 설계는 Replay Controller + 분산 Worker Pod + 타깃 Stage API 호출·격리 계층에 집중합니다.",
            outOfScope = "운영 로그 마스킹 파이프라인, APM 대시보드 UI 구축",
            userFlows = listOf(
                "1. 엔지니어가 재생할 운영 로그 구간, 타깃 Stage 서비스 4개, 배속(5배)을 선택해 실행",
                "2. Controller가 타깃이 운영 환경이 아닌지 확인한 뒤 로그를 나눠 여러 Worker Pod에 배정",
                "3. 각 Worker가 원본 로그의 시간 간격과 엔드포인트 비율을 지키며 타깃 API 호출",
                "4. 타깃 1개가 느려지면 그 타깃 호출만 제한하고, 엔지니어는 진행률·지연·오류율을 보며 중지 여부 결정",
            ),
        ),
        "kr-global-feed-cache-stampede" to DomainBoundarySpec(
            domainTag = "글로벌 콘텐츠 · 피드 서빙",
            peakMetric = "30,000 RPS (정각 신작 공개 스파이크)",
            latencyTarget = "글로벌 리전 p99 < 120ms",
            coreInvariant = "정각 캐시 스탬피드 방어 + 복제 지연 중 구버전 재캐싱(역전) 방지",
            serviceBoundary = "공통 콘텐츠 메타(고캐시율)와 유저별 읽음·구독 상태(개인화)는 별도 저장소/경계로 나눌 수 있습니다. CDN·리전 캐시·원본 DB·무효화 이벤트 흐름을 중심으로 설계합니다.",
            outOfScope = "콘텐츠 업로드/트랜스코딩, 추천 모델 학습 파이프라인",
            userFlows = listOf(
                "1. 북미·일본·동남아 유저가 앱을 열어 가까운 리전에서 콘텐츠 피드 조회",
                "2. 정각에 인기 신작이 공개되고 수많은 유저가 동시에 새로고침",
                "3. 피드에 공통 작품 정보와 유저별 읽음·구독 상태를 합쳐 노출",
                "4. 운영자가 작품 정보를 수정하면 모든 리전에 새 버전이 보이고, 이전 버전으로 되돌아가지 않음",
            ),
        ),
        "kr-payment-settlement-reconciliation" to DomainBoundarySpec(
            domainTag = "핀테크 · 결제/정산",
            peakMetric = "3,000 TPS (행사 피크 승인/취소)",
            latencyTarget = "승인 응답 p99 < 800ms (PG 포함)",
            coreInvariant = "이중 승인·원장 불일치 0건 + PG 정산 파일 일일 대사 자동 복구",
            serviceBoundary = "외부 PG사는 사내에서 수정 불가하며 네트워크 타임아웃·지연 웹훅이 발생합니다. 주문 서비스는 결제 API 호출자이며, 결제 승인·원장·정산 대사 경계를 중심으로 설계합니다.",
            outOfScope = "카드사 VAN 프로토콜, 세금계산서 발행, 고객센터 환불 어드민",
            userFlows = listOf(
                "1. 유저가 주문서에서 결제하면 결제 서버가 PG에 승인을 요청하고 결과를 원장에 기록",
                "2. 유저가 주문 일부를 취소하면 남은 금액 안에서만 부분취소 처리",
                "3. PG 응답이 유실되면 결제 상태를 다시 조회해 승인 확정 또는 망취소",
                "4. 다음 날 PG 정산 파일을 받아 내부 원장과 건별로 비교하고, 불일치 건을 자동 보정하거나 담당자에게 전달",
            ),
        ),
        "kr-realtime-orderbook-marketdata" to DomainBoundarySpec(
            domainTag = "증권 · 실시간 시세",
            peakMetric = "초당 30만 틱 · 동시 접속 50만 소켓",
            latencyTarget = "거래소 수신 → 클라이언트 p99 < 80ms",
            coreInvariant = "느린 클라이언트 1명이 전체 시세 브로드캐스트를 지연시키지 않음",
            serviceBoundary = "거래소 피드 수집기(Ingestor) 이후의 내부 팬아웃 버스·WebSocket 게이트웨이·백프레셔/최신값 병합(Conflation) 계층에 집중합니다.",
            outOfScope = "실제 주문 체결 엔진, 차트 과거 봉(OHLCV) 데이터 웨어하우스",
            userFlows = listOf(
                "1. 유저가 종목 화면에 진입하면 현재 호가 스냅샷을 받고 WebSocket 구독 시작",
                "2. 장 시작 직후 쏟아지는 호가·체결 변경분이 화면에 실시간 반영",
                "3. 네트워크가 느린 유저에게는 밀린 중간 값을 합쳐 최신 호가만 전달하고, 다른 유저는 영향 없음",
                "4. 연결이 끊겼다 돌아온 유저는 빠진 구간을 감지해 스냅샷 또는 누락분으로 복구",
            ),
        ),
        "kr-distributed-rate-limiter" to DomainBoundarySpec(
            domainTag = "플랫폼 · API 게이트웨이",
            peakMetric = "100,000 RPS (멀티 리전 API 게이트웨이)",
            latencyTarget = "판정 오버헤드 p99 < 3ms",
            coreInvariant = "테넌트 간 노이지 네이버 격리 + 중앙 저장소 장애 시 Fail-open/closed 정책",
            serviceBoundary = "API Gateway 필터 계층과 분산 카운터(Redis/로컬 토큰 버킷 하이브리드) 설계에 집중합니다. 백엔드 비즈니스 서비스 내부 로직은 수정하지 않습니다.",
            outOfScope = "API 키 발급 포털, 과금 청구서 생성",
            userFlows = listOf(
                "1. 고객사(테넌트)가 API 키로 공개 API를 호출",
                "2. 게이트웨이가 테넌트·API별 한도를 확인하고, 한도 이내면 백엔드로 전달",
                "3. 한도를 넘으면 429와 함께 재시도 가능 시점을 응답하고, 다른 테넌트의 호출은 정상 처리",
                "4. 한도 저장소에 장애가 나면 API 성격에 따라 임시 허용 또는 차단",
            ),
        ),
        "kr-kafka-outbox-dlt-consistency" to DomainBoundarySpec(
            domainTag = "코어 백엔드 · 이벤트 일관성",
            peakMetric = "10,000 events/sec · 멀티 파티션",
            latencyTarget = "DB 커밋 → 브로커 발행 p99 < 500ms",
            coreInvariant = "DB-Kafka 이중 쓰기 유실 0건 + 동일 키 순서 보장 + Poison Pill 격리",
            serviceBoundary = "비즈니스 DB 트랜잭션 + Outbox 릴레이(Polling/CDC) + Kafka Consumer 멱등 처리 및 DLT 재처리 경계를 중심으로 설계합니다.",
            outOfScope = "Kafka 브로커 물리 인프라 프로비저닝, 스키마 거버넌스 포털",
            userFlows = listOf(
                "1. 유저가 주문을 결제하거나 취소하면 주문 서비스가 상태 변경을 DB에 저장",
                "2. 변경된 주문 상태가 이벤트로 발행되어 배송·정산·알림 서비스에 전달",
                "3. 각 서비스가 같은 주문의 이벤트를 순서대로 처리하고, 중복 수신해도 한 번만 반영",
                "4. 처리할 수 없는 메시지는 따로 격리해 나머지 주문을 계속 처리하고, 운영자가 원인 수정 후 재처리",
            ),
        ),
        "kr-llm-inference-gateway-routing" to DomainBoundarySpec(
            domainTag = "AI 플랫폼 · LLM 서빙",
            peakMetric = "1,500 req/min · 스트리밍 SSE",
            latencyTarget = "TTFT p95 < 600ms · 폴백 전환 < 1s",
            coreInvariant = "KV 캐시 포화 시 백프레셔·계단식 폴백 + 테넌트 토큰 쿼터 보장",
            serviceBoundary = "사내 AI 앱들이 공통으로 호출하는 LLM Gateway 제어 평면(라우팅·서킷브레이커·토큰 계측·OTLP 트레이싱)에 집중하며, 모델 가중치 학습은 제외합니다.",
            outOfScope = "GPU 클러스터 쿠버네티스 오토스케일러, 모델 파인튜닝 파이프라인",
            userFlows = listOf(
                "1. 사내 서비스가 팀 API 키로 게이트웨이에 프롬프트를 보내고 스트리밍 응답 요청",
                "2. 게이트웨이가 팀의 남은 토큰 한도를 확인하고 자체 모델 또는 외부 프로바이더 선택",
                "3. 첫 토큰부터 실시간으로 전달하고, 완료 후 실제 사용 토큰을 팀 비용에 기록",
                "4. 프로바이더가 429나 장애를 내면 대체 모델로 전환하고, 모두 포화면 대기 또는 거절 응답",
            ),
        ),
        "kr-ad-bidding-rtb-latency" to DomainBoundarySpec(
            domainTag = "애드테크 · 초저지연 RTB",
            peakMetric = "50,000 QPS (입찰 요청)",
            latencyTarget = "End-to-End p99 < 50ms (Hard Timeout)",
            coreInvariant = "타임아웃 초과 0.1% 미만 + 캠페인 일예산 초과 집행 방지",
            serviceBoundary = "Ad Exchange로부터 입찰 요청을 받아 후보 조회 → 피처 스토어 조회 → 모델 추론 → 입찰가 반환까지 온라인 서빙 경로에 집중합니다.",
            outOfScope = "오프라인 CTR 모델 학습, 광고주 정산 빌링",
            userFlows = listOf(
                "1. 유저가 지면을 열면 광고 거래소가 입찰 요청 전송",
                "2. 입찰 서버가 타깃 조건과 남은 예산에 맞는 캠페인 후보 추출",
                "3. 유저 피처와 모델 점수로 입찰가를 계산해 50ms 안에 응답",
                "4. 피처 조회나 추론이 늦으면 기본 점수로 입찰하거나 입찰 포기",
                "5. 낙찰·노출 통지를 받아 캠페인 예산을 차감하고, 일예산 소진 시 입찰 중단",
            ),
        ),
        "kr-geo-local-search-index" to DomainBoundarySpec(
            domainTag = "로컬 커머스 · 공간 검색",
            peakMetric = "15,000 QPS (반경 검색 + 매물 등록)",
            latencyTarget = "검색 응답 p99 < 150ms · 색인 반영 < 5s",
            coreInvariant = "판매 완료 매물 노출 최소화 + 위치 경계(Geohash/H3) 누락 방지",
            serviceBoundary = "매물 쓰기 DB, 변경 이벤트 기반 공간 인덱스 갱신 파이프라인, 반경·필터 검색 API 계층에 집중합니다.",
            outOfScope = "지도 타일 렌더링, 유저 간 실시간 채팅",
            userFlows = listOf(
                "1. 판매자가 현재 위치에서 중고 매물 등록",
                "2. 구매자가 '내 주변 3km'와 카테고리·가격 조건으로 매물 검색",
                "3. 검색 구역 경계 바로 너머의 매물까지 포함해 거리순으로 노출",
                "4. 판매자가 판매 완료로 바꾸면 5초 안에 검색 결과에서 제외",
            ),
        ),
        "kr-payment-ledger-idempotency" to DomainBoundarySpec(
            domainTag = "핀테크 · 결제 원장/멱등성",
            peakMetric = "5,000 TPS (모바일 중복 연타 포함)",
            latencyTarget = "승인 p99 < 600ms",
            coreInvariant = "이중 결제 0건 + append-only 불변 원장 + PG 타임아웃 상태 수렴",
            serviceBoundary = "클라이언트 재시도와 외부 PG 타임아웃이 동시에 발생하는 환경에서 결제 API·멱등 스토어·원장 DB·상태 대사 워커 경계를 설계합니다.",
            outOfScope = "간편결제 생체인증 UI, 회계 ERP 연동",
            userFlows = listOf(
                "1. 유저가 결제 버튼을 누르고, 응답이 늦어 여러 번 다시 클릭",
                "2. 서버가 같은 결제 시도로 인식해 외부 PG 승인을 한 번만 요청",
                "3. PG 타임아웃 시 '결제 확인 중'을 보여주고, 재조회로 승인 또는 실패 확정",
                "4. 승인되면 포인트 차감과 주문을 확정하고, 중간에 실패하면 취소·환불 내역을 원장에 추가",
            ),
        ),
        "kr-reco-serving-fallback" to DomainBoundarySpec(
            domainTag = "커머스 · 추천 서빙",
            peakMetric = "20,000 RPS (홈/상세 추천 슬롯)",
            latencyTarget = "p99 < 150ms (외부 추천 API 포함)",
            coreInvariant = "1P/3P 추천 순서·트래커 보존 + 타임아웃 시 룰 기반 폴백 무중단 노출",
            serviceBoundary = "추천 결정 API(1P 사내 모델 / 3P Moloco 등) 호출·라우팅·상품 메타 보강·품절 필터링·폴백 게이트웨이에 집중합니다.",
            outOfScope = "추천 랭킹 모델 오프라인 학습, 클릭 로그 데이터 레이크",
            userFlows = listOf(
                "1. 유저가 홈 또는 상품 상세에 진입하면 추천 지면 요청",
                "2. 지면과 실험군에 따라 자체 모델(1P) 또는 외부 솔루션(3P)에서 추천 상품 목록 수신",
                "3. 추천 순서와 tracker를 유지한 채 가격·재고를 붙이고 품절 상품 제외",
                "4. 추천 엔진이 늦거나 실패하면 인기 상품 등 룰 기반 목록으로 지면 노출",
                "5. 유저가 상품을 클릭하면 원래 tracker로 성과 기록",
            ),
        ),
        "kr-realtime-push-fanout" to DomainBoundarySpec(
            domainTag = "메시징 · 대용량 팬아웃",
            peakMetric = "정각 500만 명 타깃 푸시 발송",
            latencyTarget = "긴급 알림 < 3s · 마케팅 청킹 완료 < 5분",
            coreInvariant = "중복 발송 방지 + FCM/APNs 레이트 리밋 백프레셔로 긴급 알림 보호",
            serviceBoundary = "타깃 세그먼트 추출 이후의 청킹·우선순위 큐(긴급 vs 마케팅)·발송 워커·외부 푸시 게이트웨이(FCM/APNs) 레이트 제어에 집중합니다.",
            outOfScope = "푸시 문구 A/B 테스트 어드민, 앱 내 알림함 UI",
            userFlows = listOf(
                "1. 마케터가 500만 명 대상 이벤트 푸시를 정각 발송으로 예약",
                "2. 정각에 대상자를 나눠 FCM/APNs 한도 안에서 순차 발송",
                "3. 발송 도중 다른 유저가 요청한 인증·결제 알림은 먼저 3초 안에 도착",
                "4. 워커가 재시작되거나 발송을 재시도해도 같은 유저에게 중복 발송 최소화",
            ),
        ),
    )

    fun registerDynamic(scenarioId: String, spec: DomainBoundarySpec) {
        require(scenarioId !in specs) { "고정 시나리오 ID는 덮어쓸 수 없습니다: $scenarioId" }
        dynamicSpecs[scenarioId] = spec
    }

    fun forScenario(scenarioId: String): DomainBoundarySpec =
        specs[scenarioId] ?: dynamicSpecs[scenarioId] ?: DomainBoundarySpec(
            domainTag = "백엔드 시스템 디자인",
            peakMetric = "대규모 피크 트래픽 대응",
            latencyTarget = "p99 저지연 SLA 준수",
            coreInvariant = "핵심 데이터 정합성 + 장애 전파 격리",
            serviceBoundary = "핵심 API·캐시·큐·저장소 및 외부 의존성 경계를 중심으로 트레이드오프를 설명합니다.",
            outOfScope = "회원 인증, 어드민 UI 등 부가 시스템",
            userFlows = listOf(
                "1. 유저가 핵심 기능을 요청하면 서버가 처리 결과를 저장하고 응답",
                "2. 피크 시간에 요청이 몰리고 일부 유저가 같은 요청을 재시도",
                "3. 외부 의존성에 장애가 나도 핵심 기능은 정상 또는 축소된 형태로 응답",
            ),
        )
}
