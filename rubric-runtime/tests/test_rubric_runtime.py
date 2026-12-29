from __future__ import annotations

import copy
import pytest
import jsonschema

from archprobe_ai.evaluator import (
    evaluate_judge_predictions,
    heuristic_reference_judge,
    load_golden_eval_cases,
    load_seed_rubrics,
    validate_against_contract,
)


def test_seed_rubrics_cover_all_four_stages() -> None:
    rubrics = load_seed_rubrics()
    assert len(rubrics) == 13
    assert len({r["scenario_id"] for r in rubrics}) == 13
    expected_stages = {"REQUIREMENTS", "API_CONTRACT", "HIGH_LEVEL_DESIGN", "DEEP_DIVE"}
    for r in rubrics:
        assert set(r["stages"].keys()) == expected_stages
        assert all(r["stages"].values())
        assert len(r["bluffing_traps"]) >= 1


@pytest.mark.parametrize(
    "scenario_id",
    [
        # Issue #2 기준 6개 시나리오
        "kr-coupon-burst-isolation",
        "kr-multipod-traffic-replayer",
        "kr-global-feed-cache-stampede",
        "kr-payment-ledger-idempotency",
        "kr-reco-serving-fallback",
        "kr-realtime-push-fanout",
    ],
)
def test_issue_2_scenarios_exist_and_pass_schema_validation(scenario_id: str) -> None:
    text = {"type": "string", "minLength": 1}
    text_list = {"type": "array", "minItems": 1, "items": text}
    stages = ["REQUIREMENTS", "API_CONTRACT", "HIGH_LEVEL_DESIGN", "DEEP_DIVE"]
    properties = {
        "scenario_id": text,
        "title": text,
        "source_archetype": text,
        "target_level": text,
        "stages": {
            "type": "object",
            "properties": {stage: text_list for stage in stages},
            "required": stages,
            "additionalProperties": False,
        },
        "bluffing_traps": text_list,
    }
    rubric_schema = {
        "type": "object",
        "properties": properties,
        "required": list(properties),
        "additionalProperties": False,
    }

    matches = [r for r in load_seed_rubrics() if r["scenario_id"] == scenario_id]
    assert len(matches) == 1
    jsonschema.validate(instance=matches[0], schema=rubric_schema)

    # 판정 결과도 공유 계약(rubric_evaluation.schema.json)을 통과해야 한다.
    cases = [c for c in load_golden_eval_cases() if c["scenario_id"] == scenario_id]
    assert len(cases) >= 2
    for case in cases:
        validate_against_contract(heuristic_reference_judge(case), "rubric_evaluation.schema.json")


def test_contract_schema_enforces_expert_holdout_flag() -> None:
    valid_feedback = {
        "feedback_id": "fb-001",
        "session_id": "sess-101",
        "scenario_id": "kr-coupon-burst-isolation",
        "reviewer_cohort": "BIGTECH_SENIOR_PEER",
        "eval_only_holdout": True,
        "turn_ratings": [
            {"turn_index": 1, "probe_quality": "REALISTIC"},
            {"turn_index": 2, "probe_quality": "OFF_TARGET", "note": "질문 범위가 너무 넓음"},
        ],
        "final_judgment_calibration": "AGREE",
    }
    validate_against_contract(valid_feedback, "expert_feedback.schema.json")

    leaked_feedback = copy.deepcopy(valid_feedback)
    leaked_feedback["eval_only_holdout"] = False
    with pytest.raises(jsonschema.ValidationError):
        validate_against_contract(leaked_feedback, "expert_feedback.schema.json")


def test_whiteboard_contract_validation() -> None:
    graph = {
        "scenario_id": "kr-coupon-burst-isolation",
        "nodes": [
            {"id": "gw", "label": "API Gateway", "kind": "GATEWAY", "redundant": True},
            {"id": "svc", "label": "Coupon Service", "kind": "SERVICE", "redundant": True},
            {"id": "redis", "label": "Redis Counter", "kind": "CACHE", "redundant": False},
        ],
        "edges": [
            {"from": "gw", "to": "svc", "call_mode": "SYNC", "has_timeout_or_cb": True},
            {"from": "svc", "to": "redis", "call_mode": "SYNC", "has_timeout_or_cb": False},
        ],
    }
    validate_against_contract(graph, "whiteboard_graph.schema.json")


def test_reference_judge_calibration_metrics() -> None:
    cases = load_golden_eval_cases()
    preds = [heuristic_reference_judge(c) for c in cases]
    report = evaluate_judge_predictions(cases, preds)

    assert report.total_cases == 28
    assert report.bluffing_recall == 1.0
    assert report.lenient_bias_rate <= 0.15
    assert report.gate_decision_accuracy == 1.0
    assert report.cohens_kappa_depth >= 0.85


def test_golden_cases_reference_known_scenarios_with_contrasting_pairs() -> None:
    scenario_ids = [r["scenario_id"] for r in load_seed_rubrics()]
    cases = load_golden_eval_cases()

    assert [c["case_id"] for c in cases] == [f"eval-{i:03d}" for i in range(1, 29)]
    for scenario_id in scenario_ids:
        verdicts = {c["expert_consensus"] for c in cases if c["scenario_id"] == scenario_id}
        assert {"PASS_DEEP_DIVE", "FLAG_BLUFFING"} <= verdicts
    assert {c["scenario_id"] for c in cases} == set(scenario_ids)


@pytest.mark.parametrize("case", load_golden_eval_cases(), ids=lambda c: c["case_id"])
def test_reference_judge_matches_each_golden_verdict(case: dict) -> None:
    pred = heuristic_reference_judge(case)
    assert pred["oral_depth"] == case["expected_oral_depth"]
    assert pred["evidence_grade"] == case["expected_evidence_grade"]
    assert pred["bluffing_detected"] is case["expected_bluffing"]
    assert pred["stage_gate_passed"] is case["expected_stage_gate_passed"]


def test_lenient_sycophant_judge_is_penalized() -> None:
    cases = load_golden_eval_cases()
    sycophant_preds = []
    for c in cases:
        p = heuristic_reference_judge(c)
        p["oral_depth"] = "I4"
        p["bluffing_detected"] = False
        p["stage_gate_passed"] = True
        sycophant_preds.append(p)

    report = evaluate_judge_predictions(cases, sycophant_preds)
    assert report.lenient_bias_rate > 0.5
    assert report.bluffing_recall == 0.0
    assert report.cohens_kappa_depth == 0.0
