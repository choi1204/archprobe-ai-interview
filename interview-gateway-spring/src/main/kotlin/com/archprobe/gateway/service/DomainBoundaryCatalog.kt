package com.archprobe.gateway.service

import java.util.concurrent.ConcurrentHashMap

data class DomainBoundarySpec(
    val domainTag: String,
    val peakMetric: String,
    val latencyTarget: String,
    val coreInvariant: String,
    val serviceBoundary: String,
    val outOfScope: String,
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
        ),
        "kr-multipod-traffic-replayer" to DomainBoundarySpec(
            domainTag = "플랫폼 · 대용량 부하검증",
            peakMetric = "50,000 RPS (운영 1만 RPS × 5배속)",
            latencyTarget = "스케줄 오차 < 100ms · Fail-closed 기동",
            coreInvariant = "운영 환경 오발송 0건 + 느린 타깃 1개가 전체 워커를 막지 않음",
            serviceBoundary = "로그 수집기(S3/Kafka 적재)는 이미 완료되어 있으며, 본 설계는 Replay Controller + 분산 Worker Pod + 타깃 Stage API 호출·격리 계층에 집중합니다.",
            outOfScope = "운영 로그 마스킹 파이프라인, APM 대시보드 UI 구축",
        ),
        "kr-global-feed-cache-stampede" to DomainBoundarySpec(
            domainTag = "글로벌 콘텐츠 · 피드 서빙",
            peakMetric = "30,000 RPS (정각 신작 공개 스파이크)",
            latencyTarget = "글로벌 리전 p99 < 120ms",
            coreInvariant = "정각 캐시 스탬피드 방어 + 복제 지연 중 구버전 재캐싱(역전) 방지",
            serviceBoundary = "공통 콘텐츠 메타(고캐시율)와 유저별 읽음·구독 상태(개인화)는 별도 저장소/경계로 나눌 수 있습니다. CDN·리전 캐시·원본 DB·무효화 이벤트 흐름을 중심으로 설계합니다.",
            outOfScope = "콘텐츠 업로드/트랜스코딩, 추천 모델 학습 파이프라인",
        ),
        "kr-payment-settlement-reconciliation" to DomainBoundarySpec(
            domainTag = "핀테크 · 결제/정산",
            peakMetric = "3,000 TPS (행사 피크 승인/취소)",
            latencyTarget = "승인 응답 p99 < 800ms (PG 포함)",
            coreInvariant = "이중 승인·원장 불일치 0건 + PG 정산 파일 일일 대사 자동 복구",
            serviceBoundary = "외부 PG사는 사내에서 수정 불가하며 네트워크 타임아웃·지연 웹훅이 발생합니다. 주문 서비스는 결제 API 호출자이며, 결제 승인·원장·정산 대사 경계를 중심으로 설계합니다.",
            outOfScope = "카드사 VAN 프로토콜, 세금계산서 발행, 고객센터 환불 어드민",
        ),
        "kr-realtime-orderbook-marketdata" to DomainBoundarySpec(
            domainTag = "증권 · 실시간 시세",
            peakMetric = "초당 30만 틱 · 동시 접속 50만 소켓",
            latencyTarget = "거래소 수신 → 클라이언트 p99 < 80ms",
            coreInvariant = "느린 클라이언트 1명이 전체 시세 브로드캐스트를 지연시키지 않음",
            serviceBoundary = "거래소 피드 수집기(Ingestor) 이후의 내부 팬아웃 버스·WebSocket 게이트웨이·백프레셔/최신값 병합(Conflation) 계층에 집중합니다.",
            outOfScope = "실제 주문 체결 엔진, 차트 과거 봉(OHLCV) 데이터 웨어하우스",
        ),
        "kr-distributed-rate-limiter" to DomainBoundarySpec(
            domainTag = "플랫폼 · API 게이트웨이",
            peakMetric = "100,000 RPS (멀티 리전 API 게이트웨이)",
            latencyTarget = "판정 오버헤드 p99 < 3ms",
            coreInvariant = "테넌트 간 노이지 네이버 격리 + 중앙 저장소 장애 시 Fail-open/closed 정책",
            serviceBoundary = "API Gateway 필터 계층과 분산 카운터(Redis/로컬 토큰 버킷 하이브리드) 설계에 집중합니다. 백엔드 비즈니스 서비스 내부 로직은 수정하지 않습니다.",
            outOfScope = "API 키 발급 포털, 과금 청구서 생성",
        ),
        "kr-kafka-outbox-dlt-consistency" to DomainBoundarySpec(
            domainTag = "코어 백엔드 · 이벤트 일관성",
            peakMetric = "10,000 events/sec · 멀티 파티션",
            latencyTarget = "DB 커밋 → 브로커 발행 p99 < 500ms",
            coreInvariant = "DB-Kafka 이중 쓰기 유실 0건 + 동일 키 순서 보장 + Poison Pill 격리",
            serviceBoundary = "비즈니스 DB 트랜잭션 + Outbox 릴레이(Polling/CDC) + Kafka Consumer 멱등 처리 및 DLT 재처리 경계를 중심으로 설계합니다.",
            outOfScope = "Kafka 브로커 물리 인프라 프로비저닝, 스키마 거버넌스 포털",
        ),
        "kr-llm-inference-gateway-routing" to DomainBoundarySpec(
            domainTag = "AI 플랫폼 · LLM 서빙",
            peakMetric = "1,500 req/min · 스트리밍 SSE",
            latencyTarget = "TTFT p95 < 600ms · 폴백 전환 < 1s",
            coreInvariant = "KV 캐시 포화 시 백프레셔·계단식 폴백 + 테넌트 토큰 쿼터 보장",
            serviceBoundary = "사내 AI 앱들이 공통으로 호출하는 LLM Gateway 제어 평면(라우팅·서킷브레이커·토큰 계측·OTLP 트레이싱)에 집중하며, 모델 가중치 학습은 제외합니다.",
            outOfScope = "GPU 클러스터 쿠버네티스 오토스케일러, 모델 파인튜닝 파이프라인",
        ),
        "kr-ad-bidding-rtb-latency" to DomainBoundarySpec(
            domainTag = "애드테크 · 초저지연 RTB",
            peakMetric = "50,000 QPS (입찰 요청)",
            latencyTarget = "End-to-End p99 < 50ms (Hard Timeout)",
            coreInvariant = "타임아웃 초과 0.1% 미만 + 캠페인 일예산 초과 집행 방지",
            serviceBoundary = "Ad Exchange로부터 입찰 요청을 받아 후보 조회 → 피처 스토어 조회 → 모델 추론 → 입찰가 반환까지 온라인 서빙 경로에 집중합니다.",
            outOfScope = "오프라인 CTR 모델 학습, 광고주 정산 빌링",
        ),
        "kr-geo-local-search-index" to DomainBoundarySpec(
            domainTag = "로컬 커머스 · 공간 검색",
            peakMetric = "15,000 QPS (반경 검색 + 매물 등록)",
            latencyTarget = "검색 응답 p99 < 150ms · 색인 반영 < 5s",
            coreInvariant = "판매 완료 매물 노출 최소화 + 위치 경계(Geohash/H3) 누락 방지",
            serviceBoundary = "매물 쓰기 DB, 변경 이벤트 기반 공간 인덱스 갱신 파이프라인, 반경·필터 검색 API 계층에 집중합니다.",
            outOfScope = "지도 타일 렌더링, 유저 간 실시간 채팅",
        ),
        "kr-payment-ledger-idempotency" to DomainBoundarySpec(
            domainTag = "핀테크 · 결제 원장/멱등성",
            peakMetric = "5,000 TPS (모바일 중복 연타 포함)",
            latencyTarget = "승인 p99 < 600ms",
            coreInvariant = "이중 결제 0건 + append-only 불변 원장 + PG 타임아웃 상태 수렴",
            serviceBoundary = "클라이언트 재시도와 외부 PG 타임아웃이 동시에 발생하는 환경에서 결제 API·멱등 스토어·원장 DB·상태 대사 워커 경계를 설계합니다.",
            outOfScope = "간편결제 생체인증 UI, 회계 ERP 연동",
        ),
        "kr-reco-serving-fallback" to DomainBoundarySpec(
            domainTag = "커머스 · 추천 서빙",
            peakMetric = "20,000 RPS (홈/상세 추천 슬롯)",
            latencyTarget = "p99 < 150ms (외부 추천 API 포함)",
            coreInvariant = "1P/3P 추천 순서·트래커 보존 + 타임아웃 시 룰 기반 폴백 무중단 노출",
            serviceBoundary = "추천 결정 API(1P 사내 모델 / 3P Moloco 등) 호출·라우팅·상품 메타 보강·품절 필터링·폴백 게이트웨이에 집중합니다.",
            outOfScope = "추천 랭킹 모델 오프라인 학습, 클릭 로그 데이터 레이크",
        ),
        "kr-realtime-push-fanout" to DomainBoundarySpec(
            domainTag = "메시징 · 대용량 팬아웃",
            peakMetric = "정각 500만 명 타깃 푸시 발송",
            latencyTarget = "긴급 알림 < 3s · 마케팅 청킹 완료 < 5분",
            coreInvariant = "중복 발송 방지 + FCM/APNs 레이트 리밋 백프레셔로 긴급 알림 보호",
            serviceBoundary = "타깃 세그먼트 추출 이후의 청킹·우선순위 큐(긴급 vs 마케팅)·발송 워커·외부 푸시 게이트웨이(FCM/APNs) 레이트 제어에 집중합니다.",
            outOfScope = "푸시 문구 A/B 테스트 어드민, 앱 내 알림함 UI",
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
        )
}
