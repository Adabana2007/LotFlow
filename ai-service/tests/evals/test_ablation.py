"""三阶段 RAG 消融回归评测（pytest -m eval）。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from ai_service.rag.indexer import DOCTYPE_CONTRABAND, DOCTYPE_RULE
from ai_service.rag.retriever import retrieve

HARD_CASES = [
    json.loads(line)
    for line in (Path(__file__).parent / "qa_hard_ablation.jsonl")
    .read_text(encoding="utf-8")
    .splitlines()
    if line.strip()
]

QA_CASES = [case for case in HARD_CASES if not case.get("expectRefusal")]
REFUSAL_CASES = [case for case in HARD_CASES if case.get("expectRefusal")]


@pytest.mark.eval
async def test_hybrid_rerank_outperforms_baseline():
    """校验 hybrid_rerank 模式下 38 题高难问答 Recall@5 >= 0.90 且 7 题拒答 >= 0.85。"""
    hits = 0
    for case in QA_CASES:
        doc_type = (
            DOCTYPE_CONTRABAND if case.get("documentType") == "CONTRABAND" else DOCTYPE_RULE
        )
        docs, version = await retrieve(
            case["q"], k=5, document_type=doc_type, mode="hybrid_rerank"
        )
        assert version is not None, "Milvus 知识库索引未就绪"
        matched = any(
            str((doc.metadata or {}).get("source_path", "")).endswith(case["doc"])
            and (doc.metadata or {}).get("title") == case["section"]
            for doc in docs
        )
        if matched:
            hits += 1

    recall_at_5 = hits / len(QA_CASES)
    assert recall_at_5 >= 0.90, f"hybrid_rerank Recall@5={recall_at_5:.3f} < 0.90"

    refusals = 0
    for case in REFUSAL_CASES:
        docs, _ = await retrieve(case["q"], k=5, document_type=DOCTYPE_RULE, mode="hybrid_rerank")
        if not docs:
            refusals += 1
    refusal_acc = refusals / len(REFUSAL_CASES)
    assert refusal_acc >= 0.85, f"CRAG refusal accuracy={refusal_acc:.3f} < 0.85"
