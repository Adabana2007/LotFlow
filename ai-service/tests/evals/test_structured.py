"""结构化输出成功率评测。运行 pytest -m eval。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from ai_service.chains.structured import run_capability

CASES = [
    json.loads(line)
    for line in (Path(__file__).parent / "structured_cases.jsonl")
    .read_text(encoding="utf-8")
    .splitlines()
    if line.strip()
]

_passed: list[bool] = []


@pytest.mark.eval
@pytest.mark.parametrize(
    "case", CASES, ids=[f"{case['capability']}-{index}" for index, case in enumerate(CASES)]
)
async def test_structured_output(case):
    try:
        model, meta = await run_capability(case["capability"], case["input"])
        ok = model is not None and meta.get("latency_ms", 0) > 0
    except Exception as exc:
        ok = False
        print(f"失败原因: {type(exc).__name__}")
    _passed.append(ok)
    assert ok, f"结构化失败: {case['capability']}"


@pytest.mark.eval
def test_summary():
    assert _passed, "没有执行任何结构化用例"
    print(f"\nStructuredSuccess={sum(_passed) / len(_passed):.3f}  n={len(_passed)}")
