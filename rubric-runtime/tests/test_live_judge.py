from __future__ import annotations

import json

import httpx
import pytest

from archprobe_ai import cli
from archprobe_ai.evaluator import load_golden_eval_cases, load_seed_rubrics
from archprobe_ai.live_judge import (
    LiveJudgeResult,
    OpenAICompatibleJudgeClient,
    extract_json_object,
    run_live_benchmark,
)

CASES = load_golden_eval_cases()
RUBRICS = load_seed_rubrics()


def _verdict(case: dict, **overrides) -> dict:
    return {
        "oral_depth": case["expected_oral_depth"],
        "evidence_grade": case["expected_evidence_grade"],
        "bluffing_detected": case["expected_bluffing"],
        "stage_gate_passed": case["expected_stage_gate_passed"],
        "abstained": False,
        "abstain_reason": None,
        "followup_question": "장애가 발생하면 정합성을 어떻게 복구하나요?",
        **overrides,
    }


def _completion(content) -> httpx.Response:
    return httpx.Response(200, json={"choices": [{"message": {"role": "assistant", "content": content}}]})


def _fenced(verdict: dict) -> str:
    return f"판정 결과입니다.\n```json\n{json.dumps(verdict, ensure_ascii=False)}\n```\n"


def _case_of(request: httpx.Request) -> dict:
    user = json.loads(json.loads(request.content)["messages"][1]["content"])
    return next(c for c in CASES if c["candidate_answer"] == user["candidate_answer"])


def _client(handler) -> OpenAICompatibleJudgeClient:
    return OpenAICompatibleJudgeClient(
        "http://judge.test/v1/", "secret", "test-model", transport=httpx.MockTransport(handler)
    )


def _perfect(request: httpx.Request) -> httpx.Response:
    return _completion(_fenced(_verdict(_case_of(request))))


def test_fenced_json_is_scored_with_latency_and_tier_breakdown() -> None:
    requests: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        requests.append(request)
        return _perfect(request)

    with _client(handler) as judge:
        report = run_live_benchmark(judge, CASES, RUBRICS)

    assert str(requests[0].url) == "http://judge.test/v1/chat/completions"
    assert requests[0].headers["authorization"] == "Bearer secret"
    assert (report["model"], report["base_url"]) == ("test-model", "http://judge.test/v1")
    assert report["total_cases"] == report["scored_cases"] == len(CASES)
    assert report["json_valid_rate"] == 1.0
    assert report["cohens_kappa_depth"] == 1.0
    assert report["bluffing_recall"] == 1.0
    assert report["lenient_bias_rate"] == 0.0
    assert 0 < report["latency_ms_p50"] <= report["latency_ms_p95"]
    assert set(report["by_tier"]) == {"representative", "challenge"}
    assert sum(t["total_cases"] for t in report["by_tier"].values()) == len(CASES)
    assert all(t["gate_decision_accuracy"] == 1.0 for t in report["by_tier"].values())


def test_prompt_does_not_leak_golden_labels() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        body = request.content.decode("utf-8")
        assert "expected_" not in body
        assert "expert_consensus" not in body
        assert "eval_tier" not in body
        return _perfect(request)

    with _client(handler) as judge:
        assert run_live_benchmark(judge, CASES, RUBRICS)["json_valid_rate"] == 1.0


@pytest.mark.parametrize(
    "content",
    [
        '```json\n{"oral_depth": "I4", ',
        "판정할 수 없습니다.",
        None,
        json.dumps({"oral_depth": "I4"}),
        json.dumps(_verdict(CASES[0], oral_depth="I9")),
        json.dumps(_verdict(CASES[0], stage_gate_passed="true")),
        json.dumps(_verdict(CASES[0], abstained=True, stage_gate_passed=True)),
    ],
)
def test_broken_verdict_lowers_valid_rate_without_touching_metrics(content) -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        return _completion(content) if _case_of(request) is CASES[0] else _perfect(request)

    with _client(handler) as judge:
        report = run_live_benchmark(judge, CASES, RUBRICS, limit=4)

    assert report["json_valid_rate"] == 0.75
    assert report["scored_cases"] == 3
    assert report["request_error_count"] == 0
    assert report["cohens_kappa_depth"] == 1.0
    assert report["cases"][0]["parse_error"] is True
    assert report["cases"][0]["prediction"] is None
    assert report["cases"][0]["error"]


def test_request_failures_are_recorded_and_excluded_from_latency() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        if _case_of(request) is CASES[0]:
            raise httpx.ConnectError("refused", request=request)
        return httpx.Response(500, text="boom")

    with _client(handler) as judge:
        report = run_live_benchmark(judge, CASES, RUBRICS, limit=2)

    assert report["json_valid_rate"] == 0.0
    assert report["request_error_count"] == 2
    assert report["cohens_kappa_depth"] is None
    assert report["latency_ms_p50"] is None
    assert all(c["parse_error"] for c in report["cases"])


def test_retries_without_temperature_when_model_rejects_it() -> None:
    sent: list[bool] = []

    def handler(request: httpx.Request) -> httpx.Response:
        has_temperature = "temperature" in json.loads(request.content)
        sent.append(has_temperature)
        if has_temperature:
            return httpx.Response(400, json={"error": {"message": "Unsupported parameter: temperature"}})
        return _perfect(request)

    with _client(handler) as judge:
        report = run_live_benchmark(judge, CASES, RUBRICS, limit=2)

    assert report["json_valid_rate"] == 1.0
    assert sent == [True, False, False]


def test_extract_json_ignores_reasoning_and_stray_braces() -> None:
    text = '<think>{"oral_depth": "I1"}</think> 형식은 {필드} 입니다. {"oral_depth": "I3", "note": "a } b"} 끝'
    assert extract_json_object(text)["oral_depth"] == "I3"


def test_latency_percentiles_interpolate() -> None:
    latencies = iter([10.0, 20.0, 30.0, 40.0])

    def judge(case, rubric) -> LiveJudgeResult:
        return LiveJudgeResult(prediction=None, latency_ms=next(latencies), parse_error=True)

    report = run_live_benchmark(judge, CASES, RUBRICS, limit=4)
    assert report["latency_ms_p50"] == 25.0
    assert report["latency_ms_p95"] == 38.5


@pytest.mark.parametrize(("handler", "exit_code"), [(_perfect, 0), (lambda r: httpx.Response(503), 1)])
def test_cli_eval_live(monkeypatch, tmp_path, capsys, handler, exit_code) -> None:
    def factory(base_url, api_key, model, timeout_s):
        return OpenAICompatibleJudgeClient(
            base_url, api_key, model, timeout_s, transport=httpx.MockTransport(handler)
        )

    monkeypatch.setattr(cli, "OpenAICompatibleJudgeClient", factory)
    out = tmp_path / "nested" / "report.json"
    argv = ["eval-live", "--base-url", "http://judge.test/v1", "--model", "m", "--api-key", "topsecret"]
    assert cli.main([*argv, "--limit", "3", "--out", str(out)]) == exit_code

    saved = json.loads(out.read_text(encoding="utf-8"))
    assert len(saved["cases"]) == 3
    stdout = capsys.readouterr().out
    assert json.loads(stdout) == {k: v for k, v in saved.items() if k != "cases"}
    assert "topsecret" not in out.read_text(encoding="utf-8")
