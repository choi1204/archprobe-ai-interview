from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
from typing import Any

from archprobe_ai.evaluator import (
    evaluate_judge_predictions,
    heuristic_reference_judge,
    load_golden_eval_cases,
    load_seed_rubrics,
)
from archprobe_ai.live_judge import LiveJudgeResult, OpenAICompatibleJudgeClient, run_live_benchmark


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


def _print_progress(case: dict[str, Any], result: LiveJudgeResult) -> None:
    status = f"FAIL {result.error}" if result.parse_error else "ok"
    print(f"[{case['case_id']}] {result.latency_ms:.0f}ms {status}", file=sys.stderr, flush=True)


def cmd_eval_live(args: argparse.Namespace) -> int:
    with OpenAICompatibleJudgeClient(args.base_url, args.api_key, args.model, args.timeout) as judge:
        report = run_live_benchmark(
            judge,
            load_golden_eval_cases(),
            load_seed_rubrics(),
            limit=args.limit,
            on_result=_print_progress,
        )

    summary = {key: value for key, value in report.items() if key != "cases"}
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    if args.out is not None:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if report["scored_cases"] == 0:
        print("유효한 판정이 한 건도 없습니다. 위 오류를 확인하세요.", file=sys.stderr)
        return 1
    return 0


def _positive_int(value: str) -> int:
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError("1 이상이어야 합니다.")
    return number


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="archprobe-ai")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("report", help="시드 루브릭 및 골든 평가셋 Judge 보정 지표 출력")
    live = sub.add_parser("eval-live", help="OpenAI 호환 LLM Judge를 골든 평가셋으로 벤치마크")
    live.add_argument("--base-url", required=True, help="예: http://127.0.0.1:8080/v1")
    live.add_argument("--model", required=True, help="서버에 등록된 모델 이름")
    live.add_argument("--api-key", default="local", help="Bearer 토큰 (기본값: local)")
    live.add_argument("--timeout", type=float, default=60.0, help="요청 타임아웃 초 (기본값: 60)")
    live.add_argument("--limit", type=_positive_int, help="앞에서부터 N개 케이스만 실행")
    live.add_argument("--out", type=Path, help="케이스별 판정을 포함한 전체 리포트 JSON 저장 경로")
    args = parser.parse_args(argv)
    if args.command == "report":
        return cmd_report()
    if args.command == "eval-live":
        return cmd_eval_live(args)
    return 1


if __name__ == "__main__":
    sys.exit(main())
