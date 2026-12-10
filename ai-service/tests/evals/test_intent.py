"""意图分流评测。运行 pytest -m eval。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from ai_service.agent.graph import CLASSIFY_PROMPT, IntentDecision
from ai_service.llm import run_structured

CASES = [
    json.loads(line)
    for line in (Path(__file__).parent / "intents.jsonl").read_text(encoding="utf-8").splitlines()
    if line.strip()
]

_passed: list[bool] = []


@pytest.mark.eval
@pytest.mark.parametrize("case", CASES, ids=[case["q"][:14] for case in CASES])
async def test_intent(case):
    decision, _ = await run_structured(
        CLASSIFY_PROMPT, IntentDecision, {"question": case["q"]}
    )
    ok = decision.intent == case["intent"]
    _passed.append(ok)
    assert ok, f"分流失误: {case['q']} 期望 {case['intent']} 实际 {decision.intent}"


@pytest.mark.eval
def test_summary():
    assert _passed, "没有执行任何分流用例"
    print(f"\nIntentAccuracy={sum(_passed) / len(_passed):.3f}  n={len(_passed)}")
