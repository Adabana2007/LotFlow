"""拒答评测：语料外问题不能说成平台规则。运行 pytest -m eval。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from ai_service.agent.graph import answer

CASES = [
    json.loads(line)
    for line in (Path(__file__).parent / "qa_refusal.jsonl").read_text(encoding="utf-8").splitlines()
    if line.strip()
]


@pytest.fixture(scope="module", autouse=True)
async def _assistant_graph():
    """评测直接调 graph.answer，需要先建图（FastAPI 的 lifespan 不会在 pytest 里跑）。"""
    import ai_service.agent.graph as graph_module

    if graph_module._compiled is None:
        await graph_module.init_assistant()
    yield

# 拒答必须出现明确的"没有依据/超出范围"表述，不能只是含糊带过。
REFUSAL_MARKERS = ("没有足够依据", "超出", "无法确认", "不能", "无法")
_passed: list[bool] = []


@pytest.mark.eval
@pytest.mark.parametrize("case", CASES, ids=[case["q"][:14] for case in CASES])
async def test_refusal(case):
    data, _ = await answer(user_id=1, question=case["q"])
    text = data["answer"]
    ok = any(marker in text for marker in REFUSAL_MARKERS)
    _passed.append(ok)
    assert ok, f"未明确拒答: {case['q']} -> {text[:60]}"


@pytest.mark.eval
def test_summary():
    assert _passed, "没有执行任何拒答用例"
    print(f"\nRefusalRate={sum(_passed) / len(_passed):.3f}  n={len(_passed)}")
