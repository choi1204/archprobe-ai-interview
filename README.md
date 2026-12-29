# ArchProbe AI Interview Platform

**시스템 디자인·아키텍처 압박 AI 모의면접 & 전용 Rubric Judge 평가·서빙 플랫폼**

대규모 백엔드 아키텍처·장애 해결 사례를 단계별 루브릭으로 구조화하고, 지원자의 답변과 화이트보드 그래프를 수직 깊이(`I1~I5`)와 근거 신뢰도(`E/A/S/U`) 기준으로 판정하는 **Kotlin/Spring AI 2.1 제어 평면 + Python Rubric Eval 런타임 + Langfuse(OTLP) AgentOps** 프로젝트입니다.

---

## 핵심 아키텍처

```text
archprobe-ai-interview/
├── contracts/                          # Kotlin 제어 평면 <-> Python Eval 런타임 공유 JSON Schema 계약
│   ├── rubric_evaluation.schema.json
│   ├── whiteboard_graph.schema.json
│   └── expert_feedback.schema.json
├── interview-gateway-spring/           # Kotlin 2.1 + Spring Boot 4.2 + Spring AI 2.1 제어 평면 (JDK 21)
│   ├── 4단계 스포일러 차단 세션 상태 머신 (REQUIREMENTS -> API_CONTRACT -> HIGH_LEVEL_DESIGN -> DEEP_DIVE)
│   ├── 아키텍처 화이트보드 그래프 정적 병목·단일장애점(SPOF) 분석기 + 인터랙티브 SVG 워크벤치
│   ├── Spring AI 2.1 ChatClient + CallAdvisor 체인 (SpoilerGuardAdvisor, SchemaValidationAdvisor)
│   ├── 로컬 vLLM/Basalt Judge 백프레셔·서킷브레이커 <-> 폴백 라우터 (RubricJudgeGateway)
│   └── Spring Boot 4 OpenTelemetry(OTLP) 자동 트레이싱 -> Langfuse AgentOps 연동
├── rubric-runtime/                     # Python (uv) 오프라인 루브릭 평가 하네스 & Judge 보정 런타임
│   ├── 실전 시스템 디자인 시드 루브릭 13선 (쿠폰 격리, 멀티 Pod 리플레이, 글로벌 피드, 결제 대사, 실시간 시세, Rate Limiter, Outbox/DLT, LLM 게이트웨이, RTB, 동네 검색, 결제 승인 멱등성, 추천 서빙 폴백, 푸시 팬아웃)
│   ├── I1~I5 수직 깊이 · 과장 답변(Bluffing) 대조 골든 평가셋
│   └── 현직자 판정 일치율(Cohen's Kappa, 후한 채점 편향률, 과장 탐지 재현율) 채점기 & CLI
└── docker-compose.observability.yml    # Langfuse v3 셀프호스팅 AgentOps 스택 (OTLP 수신)
```

### 왜 하이브리드(Kotlin/Spring AI + Python Eval)로 분리했는가?
- **실시간 제어 평면 (`interview-gateway-spring`)**: 상태 머신, 서킷브레이커 폴백, JSON Schema 검증/스포일러 차단 `Advisor`, Micrometer/OTLP 관측 등 프로덕션 백엔드 안정성이 필요한 구간을 **Kotlin + Spring Boot 4.2 + Spring AI 2.1**로 구축했습니다.
- **오프라인 평가·보정 런타임 (`rubric-runtime`)**: 골든셋 대량 배치 채점, 통계 지표(Cohen's Kappa, 과장 탐지율), 향후 소형 Judge 모델 보정/파인튜닝은 **Python (`uv`)**으로 분리하고 `contracts/*.schema.json`으로 경계를 고정했습니다.

---

## 빠른 실행 및 검증

### 1. 테스트 실행 (API 키 없이 오프라인 결정론 모드 검증)

**Kotlin/Spring AI 제어 평면 (JDK 21)**
```bash
cd interview-gateway-spring
./gradlew test
```

**Python 루브릭 평가 하네스 (`uv`)**
```bash
cd rubric-runtime
uv run pytest
uv run python -m archprobe_ai.cli report
```

### 2. 로컬 AgentOps(Langfuse) + 실모델(Spring AI 2.1) 실행

**Langfuse 셀프호스팅 스택 기동**
```bash
docker compose -f docker-compose.observability.yml up -d
# http://localhost:3000 접속 -> 프로젝트 생성 및 API 키 발급
```

**Spring AI 실모델 모드로 게이트웨이 실행**
```bash
export ARCHPROBE_JUDGE_MODE=spring-ai
export ARCHPROBE_LLM_BASE_URL=http://127.0.0.1:8080   # 로컬 OpenAI 호환 서버 또는 상용 API URL
export ARCHPROBE_LLM_API_KEY=local
export ARCHPROBE_LLM_MODEL=qwen4-heretic-ko
export OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://localhost:3000/api/public/otel/v1/traces
export LANGFUSE_OTEL_AUTH="Basic <base64(pk-lf-...:sk-lf-...)>"

cd interview-gateway-spring
./gradlew bootRun
# http://localhost:8080 접속 -> 인터랙티브 시스템 디자인 화이트보드 워크벤치
```
