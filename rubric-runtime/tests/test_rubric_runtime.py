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
    assert len(rubrics) >= 3
    expected_stages = {"REQUIREMENTS", "API_CONTRACT", "HIGH_LEVEL_DESIGN", "DEEP_DIVE"}
    for r in rubrics:
        assert set(r["stages"].keys()) == expected_stages
        assert len(r["bluffing_traps"]) >= 1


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

    assert report.total_cases == 8
    assert report.bluffing_recall == 1.0
    assert report.lenient_bias_rate <= 0.15
    assert report.gate_decision_accuracy == 1.0
    assert report.cohens_kappa_depth >= 0.85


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
