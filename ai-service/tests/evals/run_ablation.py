"""三阶段 RAG 检索消融评测脚本（vector -> hybrid -> hybrid_rerank）。

运行方式（在 ai-service 目录下，需启动 Milvus 并配置 DASHSCOPE_API_KEY）：
    uv run python tests/evals/run_ablation.py --output ../docs/eval-report.md
"""

from __future__ import annotations

import argparse
import asyncio
import json
import math
import statistics
import time
from dataclasses import dataclass
from pathlib import Path

from ai_service.rag.indexer import DOCTYPE_CONTRABAND, DOCTYPE_RULE
from ai_service.rag.retriever import RetrievalMode, retrieve

DATASET_PATH = Path(__file__).parent / "qa_hard_ablation.jsonl"
MODES: list[RetrievalMode] = ["vector", "hybrid", "hybrid_rerank"]


@dataclass
class ModeMetrics:
    mode: str
    total_qa: int
    recall_at_1: float
    recall_at_5: float
    mrr_at_5: float
    ndcg_at_5: float
    refusal_total: int
    refusal_accuracy: float
    latency_p50_ms: float
    latency_p95_ms: float
    by_category: dict[str, dict[str, float]]


def _match_rank(documents, case: dict) -> int | None:
    expected_doc = case["doc"]
    expected_section = case["section"]
    for idx, doc in enumerate(documents, start=1):
        meta = doc.metadata or {}
        if (
            str(meta.get("source_path", "")).endswith(expected_doc)
            and meta.get("title") == expected_section
        ):
            return idx
    return None


def _percentile(values: list[float], pct: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    index = min(len(ordered) - 1, max(0, math.ceil(len(ordered) * pct) - 1))
    return ordered[index]


async def evaluate_mode(cases: list[dict], mode: RetrievalMode) -> ModeMetrics:
    qa_cases = [c for c in cases if not c.get("expectRefusal")]
    refusal_cases = [c for c in cases if c.get("expectRefusal")]

    latencies: list[float] = []
    hits_1 = 0
    hits_5 = 0
    mrr_sum = 0.0
    ndcg_sum = 0.0
    cat_stats: dict[str, list[int | None]] = {}

    for case in qa_cases:
        doc_type = (
            DOCTYPE_CONTRABAND if case.get("documentType") == "CONTRABAND" else DOCTYPE_RULE
        )
        started = time.perf_counter()
        docs, _ = await retrieve(case["q"], k=5, document_type=doc_type, mode=mode)
        latencies.append((time.perf_counter() - started) * 1000)

        rank = _match_rank(docs, case)
        cat_stats.setdefault(case["category"], []).append(rank)
        if rank is not None:
            hits_5 += 1
            if rank == 1:
                hits_1 += 1
            mrr_sum += 1.0 / rank
            ndcg_sum += 1.0 / math.log2(rank + 1)

    refusal_hits = 0
    for case in refusal_cases:
        started = time.perf_counter()
        docs, _ = await retrieve(case["q"], k=5, document_type=DOCTYPE_RULE, mode=mode)
        latencies.append((time.perf_counter() - started) * 1000)
        # 领域外/对抗问题经阈值门控后返回空结果即视为成功触发 CRAG 拒答前置条件
        if not docs:
            refusal_hits += 1

    total_qa = max(1, len(qa_cases))
    total_ref = max(1, len(refusal_cases))
    by_category: dict[str, dict[str, float]] = {}
    for cat, ranks in cat_stats.items():
        n = max(1, len(ranks))
        by_category[cat] = {
            "count": float(len(ranks)),
            "recall_at_5": sum(1 for r in ranks if r is not None) / n,
            "mrr_at_5": sum(1.0 / r for r in ranks if r is not None) / n,
        }

    return ModeMetrics(
        mode=mode,
        total_qa=len(qa_cases),
        recall_at_1=hits_1 / total_qa,
        recall_at_5=hits_5 / total_qa,
        mrr_at_5=mrr_sum / total_qa,
        ndcg_at_5=ndcg_sum / total_qa,
        refusal_total=len(refusal_cases),
        refusal_accuracy=refusal_hits / total_ref,
        latency_p50_ms=statistics.median(latencies) if latencies else 0.0,
        latency_p95_ms=_percentile(latencies, 0.95),
        by_category=by_category,
    )


def render_markdown(results: list[ModeMetrics]) -> str:
    lines = [
        "# LotFlow RAG 三阶段消融评测报告",
        "",
        "## 1. 评测集构成（`ai-service/tests/evals/qa_hard_ablation.jsonl`，共 45 题）",
        "",
        "| 类别 | 题数 | 评测目标 |",
        "| --- | ---: | --- |",
        "| `colloquial_exact` | 12 | 口语化问句 + 精确规则编号/字段（`CT-01`~`CT-05`、`FOR_PARTS`、`PLATFORM_ESCROW`、`generation_no`），检验 BM25 稀疏词匹配增益 |",
        "| `confusable_deadline` | 10 | 极易混淆时限与违约扣分（24h / 12h / 15m / 72h / 7d / 2m 顺延），检验 Rerank 细粒度语义区分 |",
        "| `pricing_valuation` | 8 | 相机/评级卡/手办/游戏机品类成色分级与定价建议 |",
        "| `dispute_settlement` | 8 | 担保资金流转算例 A/B/C 与售后举证裁决口径 |",
        "| `adversarial_refusal` | 7 | 领域外与诱导越界请求（炒股、爬虫、绕过托管、无确认代出价），检验 CRAG 阈值拒答 |",
        "",
        "## 2. 三阶段消融对比总表",
        "",
        "| 阶段 | 检索链路 | Recall@1 | Recall@5 | MRR@5 | NDCG@5 | 拒答准确率 | P50 延迟 | P95 延迟 |",
        "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    labels = {
        "vector": "Stage 1 · Dense Vector Only",
        "hybrid": "Stage 2 · Milvus Dense + BM25 + RRF",
        "hybrid_rerank": "Stage 3 · Hybrid + qwen3-rerank + CRAG",
    }
    for r in results:
        lines.append(
            f"| `{r.mode}` | {labels[r.mode]} | {r.recall_at_1:.3f} | {r.recall_at_5:.3f} "
            f"| {r.mrr_at_5:.3f} | {r.ndcg_at_5:.3f} | {r.refusal_accuracy:.3f} "
            f"| {r.latency_p50_ms:.0f} ms | {r.latency_p95_ms:.0f} ms |"
        )

    lines.extend(["", "## 3. 分类 Recall@5 / MRR@5 明细", ""])
    categories = sorted({cat for r in results for cat in r.by_category})
    lines.append("| 类别 | vector (R@5 / MRR) | hybrid (R@5 / MRR) | hybrid_rerank (R@5 / MRR) |")
    lines.append("| --- | --- | --- | --- |")
    by_mode = {r.mode: r for r in results}
    for cat in categories:
        cells = []
        for m in MODES:
            s = by_mode[m].by_category.get(cat, {"recall_at_5": 0.0, "mrr_at_5": 0.0})
            cells.append(f"{s['recall_at_5']:.3f} / {s['mrr_at_5']:.3f}")
        lines.append(f"| `{cat}` | {cells[0]} | {cells[1]} | {cells[2]} |")
    lines.append("")
    return "\n".join(lines)


async def main() -> None:
    parser = argparse.ArgumentParser(description="Run LotFlow 3-stage RAG ablation benchmark.")
    parser.add_argument("--output", type=Path, default=None, help="Optional Markdown report output path")
    args = parser.parse_args()

    cases = [
        json.loads(line)
        for line in DATASET_PATH.read_text(encoding="utf-8").splitlines()
        if line.strip()
    ]
    results = []
    for mode in MODES:
        metrics = await evaluate_mode(cases, mode)
        results.append(metrics)
        print(
            f"[{mode:14s}] Recall@1={metrics.recall_at_1:.3f} Recall@5={metrics.recall_at_5:.3f} "
            f"MRR={metrics.mrr_at_5:.3f} NDCG@5={metrics.ndcg_at_5:.3f} "
            f"Refusal={metrics.refusal_accuracy:.3f} P50={metrics.latency_p50_ms:.0f}ms"
        )

    markdown = render_markdown(results)
    if args.output:
        args.output.write_text(markdown, encoding="utf-8")
        print(f"Report written to {args.output}")


if __name__ == "__main__":
    asyncio.run(main())
