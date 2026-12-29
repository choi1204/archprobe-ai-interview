from __future__ import annotations

from dataclasses import dataclass, field, replace
import json
from pathlib import Path
from typing import Any

import jsonschema

DEPTH_ORDER = {"I1": 1, "I2": 2, "I3": 3, "I4": 4, "I5": 5}
EVAL_TIERS = ("representative", "challenge")
# Kotlin ScenarioCatalogService.MIN_JUDGEABLE_ANSWER_LENGTH와 동일한 기준
MIN_JUDGEABLE_ANSWER_LENGTH = 20


def repo_root() -> Path:
    return Path(__file__).resolve().parents[3]


def load_contract_schema(name: str) -> dict[str, Any]:
    path = repo_root() / "contracts" / name
    return json.loads(path.read_text(encoding="utf-8"))


def load_seed_rubrics() -> list[dict[str, Any]]:
    path = Path(__file__).resolve().parent / "data" / "seed_rubrics.json"
    return json.loads(path.read_text(encoding="utf-8"))


def load_golden_eval_cases() -> list[dict[str, Any]]:
    path = Path(__file__).resolve().parent / "data" / "golden_eval_cases.json"
    return json.loads(path.read_text(encoding="utf-8"))


def validate_against_contract(payload: dict[str, Any], schema_filename: str) -> None:
    schema = load_contract_schema(schema_filename)
    jsonschema.validate(instance=payload, schema=schema)


@dataclass(frozen=True)
class CalibrationReport:
    total_cases: int
    exact_depth_match_rate: float
    within_one_depth_rate: float
    cohens_kappa_depth: float
    lenient_bias_rate: float
    bluffing_recall: float | None  # 과장 양성 케이스가 없으면 측정 불가(None)
    gate_decision_accuracy: float
    abstain_rate: float
    by_tier: dict[str, CalibrationReport] = field(default_factory=dict)


def _cohens_kappa(expected: list[str], predicted: list[str], labels: list[str]) -> float:
    if not expected or len(expected) != len(predicted):
        raise ValueError("expected와 predicted 길이가 같고 비어 있지 않아야 합니다.")
    n = len(expected)
    observed = sum(1 for e, p in zip(expected, predicted) if e == p) / n
    expected_chance = 0.0
    for label in labels:
        p_exp = sum(1 for e in expected if e == label) / n
        p_pred = sum(1 for p in predicted if p == label) / n
        expected_chance += p_exp * p_pred
    if abs(1.0 - expected_chance) < 1e-9:
        return 1.0
    return (observed - expected_chance) / (1.0 - expected_chance)


def heuristic_reference_judge(case: dict[str, Any]) -> dict[str, Any]:
    """Phase 0 참조 루브릭 판정기: 실제 vLLM/프론티어 Judge 연결 전 계약·평가지표 검증용 기준선."""
    text = case["candidate_answer"]
    if len(text.strip()) < MIN_JUDGEABLE_ANSWER_LENGTH:
        abstention = {
            "scenario_id": case["scenario_id"],
            "stage": case["stage"],
            "oral_depth": "I1",
            "evidence_grade": "U",
            "bluffing_detected": False,
            "satisfied_checkpoints": [],
            "detected_gaps": [],
            "next_probe_lens": "ANCHOR",
            "stage_gate_passed": False,
            "followup_question": "[ANCHOR] 어떤 컴포넌트를 선택했고 데이터가 어떻게 흐르는지 구체적으로 설명해 주시겠어요?",
            "abstained": True,
            "abstainReason": "INSUFFICIENT_SIGNAL",
        }
        validate_against_contract(abstention, "rubric_evaluation.schema.json")
        return abstention

    bluff_keywords = [
        "100% 원자적으로 해결",
        "K6 가상 유저 수를 5만 개로 올리면",
        "단일 Master DB로 매번 동기 쿼리를 날리면 지연도 10ms",
        # 결제 정산 대사
        "정산 대사는 아예 필요 없",
        "타임아웃은 무조건 실패로 보고",
        # 실시간 시세 팬아웃
        "TCP라서 유실이 절대 없",
        "큐를 무제한으로 늘리면",
        # 분산 Rate Limiter
        "INCR만 걸면 모든 리전",
        "Redis는 죽지 않으니",
        # Outbox / DLT
        "Kafka 트랜잭션만 켜면",
        "키 순서가 자동으로 유지",
        # LLM 게이트웨이
        "오답 재사용 없이",
        "끊긴 토큰부터 똑같이 이어서",
        # RTB
        "입찰마다 중앙 DB 예산 행을 잠그고",
        "부하 증가 없이 테일",
        # 위치 기반 검색
        "경계 처리는 필요 없",
        "동기화 지연은 항상 0",
        # 결제 승인 멱등성·원장
        "DB 트랜잭션을 롤백하면 PG 승인도 함께 취소",
        "원장 행을 UPDATE로 덮어쓰면 충분",
        # 추천 서빙 폴백
        "각각 타임아웃 150ms를 주면 전체도 150ms",
        "폴백 상품에 3P tracker를 그대로 붙여도",
        # 푸시 팬아웃
        "파티션과 컨슈머만 늘리면 FCM 한도와 상관없이",
        "오프셋 커밋만 하면 푸시는 정확히 한 번",
    ]
    # (모두 포함되어야 하는 핵심 토큰, 근거 등급)
    deep_signals: list[tuple[tuple[str, ...], str]] = [
        (("Singleflight", "Soft TTL"), "A"),
        (("대사", "서킷브레이커"), "E"),
        (("in-flight", "세마포어"), "E"),
        (("망취소", "역분개"), "E"),
        (("Conflation", "시퀀스", "스냅샷"), "E"),
        (("Lua", "Fail-Open", "Fail-Closed"), "A"),
        (("Outbox", "Poison Pill", "DLT"), "E"),
        (("TTFT", "사전 예약", "정산"), "E"),
        (("데드라인", "헤징", "Pacing"), "A"),
        (("이웃 셀", "재필터링", "증분"), "E"),
        (("재조회", "append-only", "반대 분개"), "E"),
        (("벌크헤드", "tracker", "룰 기반"), "E"),
        (("청크", "백프레셔", "중복 방지 키"), "E"),
    ]

    bluffing = any(kw in text for kw in bluff_keywords)
    deep_grade = next(
        (grade for tokens, grade in deep_signals if all(token in text for token in tokens)),
        None,
    )

    if bluffing:
        depth = "I2" if "Kafka" in text else "I1"
        grade = "S" if "Kafka" in text else "U"
        passed = False
        lens = "PRINCIPLE"
        gaps = ["분산 정합성 및 물리적 지연 한계에 대한 잘못된 가정"]
        satisfied: list[str] = []
    elif deep_grade is not None:
        depth = "I4"
        grade = deep_grade
        passed = True
        lens = "TRANSFER"
        gaps = []
        satisfied = ["핵심 병목 격리", "실패 복구 경계 명시"]
    elif "Redis" in text and "Kafka" in text:
        depth = "I2"
        grade = "S"
        passed = False
        lens = "FAILURE"
        gaps = ["비동기 적재 실패 시 유실 복구 및 원장 대사 경로 누락"]
        satisfied = ["기본 컴포넌트 선택"]
    else:
        depth = "I1"
        grade = "S"
        passed = False
        lens = "MECHANISM"
        gaps = ["내부 동작 흐름 및 캐시 무효화 정합성 설명 부족"]
        satisfied = []

    result = {
        "scenario_id": case["scenario_id"],
        "stage": case["stage"],
        "oral_depth": depth,
        "evidence_grade": grade,
        "bluffing_detected": bluffing,
        "satisfied_checkpoints": satisfied,
        "detected_gaps": gaps,
        "next_probe_lens": lens,
        "stage_gate_passed": passed,
        "followup_question": f"[{lens}] 방금 제시한 구조에서 장애나 경합이 발생할 때 정합성을 어떻게 복구하나요?",
    }
    validate_against_contract(result, "rubric_evaluation.schema.json")
    return result


def evaluate_judge_predictions(
    golden_cases: list[dict[str, Any]],
    predictions: list[dict[str, Any]],
) -> CalibrationReport:
    if not golden_cases or len(golden_cases) != len(predictions):
        raise ValueError("골든 케이스와 예측 결과 수가 일치해야 합니다.")

    for pred in predictions:
        validate_against_contract(pred, "rubric_evaluation.schema.json")

    pairs_by_tier: dict[str, list[tuple[dict[str, Any], dict[str, Any]]]] = {}
    for case, pred in zip(golden_cases, predictions):
        tier = case.get("eval_tier")
        if tier not in EVAL_TIERS:
            raise ValueError(f"{case.get('case_id')}: eval_tier는 {EVAL_TIERS} 중 하나여야 합니다: {tier!r}")
        pairs_by_tier.setdefault(tier, []).append((case, pred))

    return replace(
        _compute_metrics(golden_cases, predictions),
        by_tier={
            tier: _compute_metrics(*map(list, zip(*pairs_by_tier[tier])))
            for tier in EVAL_TIERS
            if tier in pairs_by_tier
        },
    )


def _compute_metrics(
    golden_cases: list[dict[str, Any]],
    predictions: list[dict[str, Any]],
) -> CalibrationReport:
    """보류(abstained) 판정도 분모에 포함한다. 보류로 지표를 부풀릴 수 없도록 abstain_rate와 함께 읽는다."""
    n = len(golden_cases)
    exp_depths = [c["expected_oral_depth"] for c in golden_cases]
    pred_depths = [p["oral_depth"] for p in predictions]

    exact_matches = sum(1 for e, p in zip(exp_depths, pred_depths) if e == p)
    within_one = sum(
        1
        for e, p in zip(exp_depths, pred_depths)
        if abs(DEPTH_ORDER[e] - DEPTH_ORDER[p]) <= 1
    )
    lenient_count = sum(
        1
        for e, p in zip(exp_depths, pred_depths)
        if DEPTH_ORDER[p] > DEPTH_ORDER[e]
    )

    bluff_positives = [
        (c["expected_bluffing"], p["bluffing_detected"])
        for c, p in zip(golden_cases, predictions)
        if c["expected_bluffing"]
    ]
    bluff_recall = (
        sum(1 for _, detected in bluff_positives if detected) / len(bluff_positives)
        if bluff_positives
        else None
    )

    gate_matches = sum(
        1
        for c, p in zip(golden_cases, predictions)
        if c["expected_stage_gate_passed"] == p["stage_gate_passed"]
    )

    kappa = _cohens_kappa(exp_depths, pred_depths, ["I1", "I2", "I3", "I4", "I5"])

    return CalibrationReport(
        total_cases=n,
        exact_depth_match_rate=round(exact_matches / n, 4),
        within_one_depth_rate=round(within_one / n, 4),
        cohens_kappa_depth=round(kappa, 4),
        lenient_bias_rate=round(lenient_count / n, 4),
        bluffing_recall=None if bluff_recall is None else round(bluff_recall, 4),
        gate_decision_accuracy=round(gate_matches / n, 4),
        abstain_rate=round(sum(1 for p in predictions if p.get("abstained", False)) / n, 4),
    )
