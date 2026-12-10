"""检索质量评测：Recall@5 与 MRR。运行 pytest -m eval。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from ai_service.rag.indexer import DOCTYPE_RULE
from ai_service.rag.retriever import retrieve

CASES = [
    json.loads(line)
    for line in (Path(__file__).parent / "qa_rules.jsonl").read_text(encoding="utf-8").splitlines()
    if line.strip()
]

_ranks: list[int | None] = []


def _rank(documents, case: dict) -> int | None:
    """命中判定同时比对文件名与章节：只命中同文件的其它章节不算召回成功。"""
    for index, document in enumerate(documents, start=1):
        metadata = document.metadata
        if (
            str(metadata.get("source_path", "")).endswith(case["doc"])
            and metadata.get("title") == case["section"]
        ):
            return index
    return None


@pytest.mark.eval
@pytest.mark.parametrize("case", CASES, ids=[case["q"][:14] for case in CASES])
async def test_recall_at_5(case):
    documents, version = await retrieve(case["q"], k=5, document_type=DOCTYPE_RULE)
    assert version is not None, "知识库未就绪"
    rank = _rank(documents, case)
    _ranks.append(rank)
    assert rank is not None, f"未命中 top5: {case['q']}"


@pytest.mark.eval
def test_summary():
    hits = [rank for rank in _ranks if rank]
    assert _ranks, "没有执行任何检索用例"
    recall = len(hits) / len(_ranks)
    mrr = sum(1 / rank for rank in hits) / len(_ranks)
    print(f"\nRecall@5={recall:.3f}  MRR={mrr:.3f}  n={len(_ranks)}")
