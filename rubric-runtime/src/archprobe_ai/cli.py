from __future__ import annotations

import argparse
import json
import sys

from archprobe_ai.evaluator import (
    evaluate_judge_predictions,
    heuristic_reference_judge,
    load_golden_eval_cases,
    load_seed_rubrics,
)


def cmd_report() -> int:
    rubrics = load_seed_rubrics()
    cases = load_golden_eval_cases()
    preds = [heuristic_reference_judge(c) for c in cases]
    report = evaluate_judge_predictions(cases, preds)

    summary = {
        "seed_rubric_scenarios": len(rubrics),
        "golden_eval_cases": report.total_cases,
        "exact_depth_match_rate": report.exact_depth_match_rate,
        "within_one_depth_rate": report.within_one_depth_rate,
        "cohens_kappa_depth": report.cohens_kappa_depth,
        "lenient_bias_rate": report.lenient_bias_rate,
        "bluffing_recall": report.bluffing_recall,
        "gate_decision_accuracy": report.gate_decision_accuracy,
        "abstain_rate": report.abstain_rate,
        "by_tier": {
            tier: {
                "count": metrics.total_cases,
                "cohens_kappa_depth": metrics.cohens_kappa_depth,
                "bluffing_recall": metrics.bluffing_recall,
                "gate_decision_accuracy": metrics.gate_decision_accuracy,
                "abstain_rate": metrics.abstain_rate,
            }
            for tier, metrics in report.by_tier.items()
        },
    }
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="archprobe-ai")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("report", help="시드 루브릭 및 골든 평가셋 Judge 보정 지표 출력")
    args = parser.parse_args(argv)
    if args.command == "report":
        return cmd_report()
    return 1


if __name__ == "__main__":
    sys.exit(main())
