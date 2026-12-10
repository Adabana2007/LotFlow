"""混合检索（Milvus 原生 Dense + BM25 + RRF）+ DashScope qwen3-rerank 精排 + CRAG 阈值过滤。

支持三种检索模式（vector / hybrid / hybrid_rerank），既服务线上助手主链路，
也直接支撑后台 RAG 召回调试器与 Wave 4 三阶段消融实验对比。
"""

from __future__ import annotations

import logging
from typing import Literal

from langchain_core.documents import Document

from ai_service.clients.rerank import DashScopeRerankCompressor, rerank_with_scores
from ai_service.core.config import get_settings
from ai_service.rag.indexer import DOCTYPE_RULE, ensure_ready, is_hybrid_enabled, vector_store

logger = logging.getLogger(__name__)

RetrievalMode = Literal["vector", "hybrid", "hybrid_rerank"]


def format_docs(documents: list[Document]) -> str:
    """给每条资料编号，prompt 里要求用 [K1] 引用，输出后按编号回查。"""
    blocks = []
    for index, document in enumerate(documents, start=1):
        title = document.metadata.get("title") or "平台规则"
        blocks.append(f"[K{index}] {title}\n{document.page_content}")
    return "\n\n".join(blocks)


def _filter_metadata(
    pairs: list[tuple[Document, float]],
    active: str,
    document_type: str | None,
) -> list[tuple[Document, float]]:
    return [
        (doc, score)
        for doc, score in pairs
        if doc.metadata.get("corpus_version") == active
        and doc.metadata.get("audience") == "PUBLIC"
        and (document_type is None or doc.metadata.get("document_type") == document_type)
    ]


async def _raw_recall(
    query: str,
    candidate_k: int,
    expression: str,
    active: str,
    document_type: str | None,
    *,
    use_hybrid: bool,
) -> list[tuple[Document, float]]:
    """执行 Milvus 粗排召回（支持 RRF 混合检索或纯向量召回，并带版本隔离兜底）。"""
    store = vector_store()
    kwargs: dict = {"k": candidate_k, "expr": expression}
    if use_hybrid and is_hybrid_enabled():
        kwargs["ranker_type"] = "rrf"
        kwargs["ranker_params"] = {"k": 60}

    try:
        pairs = await store.asimilarity_search_with_score(query, **kwargs)
    except Exception as exc:
        logger.warning(
            "hybrid/expr search fallback (%s), retrying without ranker/expr",
            type(exc).__name__,
        )
        try:
            pairs = await store.asimilarity_search_with_score(
                query, k=candidate_k, expr=expression
            )
        except Exception:
            pairs = await store.asimilarity_search_with_score(query, k=candidate_k * 2)

    filtered = _filter_metadata(list(pairs), active, document_type)
    return filtered[:candidate_k]


async def retrieve(
    query: str,
    k: int | None = None,
    document_type: str | None = None,
    *,
    mode: RetrievalMode = "hybrid_rerank",
) -> tuple[list[Document], str | None]:
    """按语料版本与文档类型执行多阶段检索与 CRAG 阈值过滤。"""
    settings = get_settings()
    limit = k or settings.rag_top_k
    active = await ensure_ready()
    if not active:
        return [], None

    conditions = [f'corpus_version == "{active}"', 'audience == "PUBLIC"']
    if document_type:
        conditions.append(f'document_type == "{document_type}"')
    expression = " and ".join(conditions)

    use_hybrid = mode in ("hybrid", "hybrid_rerank")
    use_rerank = mode == "hybrid_rerank" and settings.rag_rerank_enabled
    candidate_k = limit * settings.rag_candidate_multiplier if use_rerank else limit

    recalled_pairs = await _raw_recall(
        query,
        candidate_k,
        expression,
        active,
        document_type,
        use_hybrid=use_hybrid,
    )
    if not recalled_pairs:
        return [], active

    candidates: list[Document] = []
    for doc, score in recalled_pairs:
        meta = dict(doc.metadata)
        meta["recall_score"] = round(float(score), 4)
        candidates.append(Document(page_content=doc.page_content, metadata=meta))

    if use_rerank:
        compressor = DashScopeRerankCompressor(
            top_n=limit,
            score_threshold=settings.rag_rerank_threshold,
        )
        reranked = list(await compressor.acompress_documents(candidates, query))
        # 当重排模型实际执行且过滤后为空，说明全部候选低于 CRAG 阈值，诚实返回空列表触发拒答。
        return reranked[:limit], active

    # 未启用重排时按相似度阈值过滤（仅对非 RRF 余弦相似度生效；RRF 分数区间约 0.01~0.03）。
    if not use_hybrid:
        filtered_docs = [
            doc
            for doc in candidates
            if float(doc.metadata.get("recall_score", 0.0)) >= settings.rag_similarity_threshold
        ]
        return filtered_docs[:limit], active

    return candidates[:limit], active


async def debug_search(
    query: str,
    k: int = 5,
    document_type: str | None = DOCTYPE_RULE,
) -> dict:
    """运营后台 RAG 召回调试器：同屏对比初召回（Dense/BM25/RRF）与 qwen3-rerank 精排变化。"""
    settings = get_settings()
    limit = max(1, min(k, 15))
    active = await ensure_ready()
    if not active:
        return {
            "activeVersion": None,
            "hybridEnabled": is_hybrid_enabled(),
            "rerankModel": settings.rag_rerank_model,
            "rerankThreshold": settings.rag_rerank_threshold,
            "initialRecall": [],
            "reranked": [],
        }

    conditions = [f'corpus_version == "{active}"', 'audience == "PUBLIC"']
    if document_type:
        conditions.append(f'document_type == "{document_type}"')
    expression = " and ".join(conditions)
    candidate_k = limit * settings.rag_candidate_multiplier

    recalled_pairs = await _raw_recall(
        query,
        candidate_k,
        expression,
        active,
        document_type,
        use_hybrid=True,
    )

    initial_items = []
    for rank, (doc, score) in enumerate(recalled_pairs[:limit], start=1):
        initial_items.append(
            {
                "rank": rank,
                "title": doc.metadata.get("title") or "平台规则",
                "sourcePath": doc.metadata.get("source_path") or "knowledge",
                "excerpt": doc.page_content[:260],
                "rrfScore": round(float(score), 4),
            }
        )

    docs = [doc for doc, _ in recalled_pairs]
    score_by_idx = {idx: round(float(score), 4) for idx, (_, score) in enumerate(recalled_pairs)}
    hits = await rerank_with_scores(query, [d.page_content for d in docs], top_n=limit)

    reranked_items = []
    for rank, hit in enumerate(hits, start=1):
        doc = docs[hit.index]
        reranked_items.append(
            {
                "rank": rank,
                "initialRank": hit.index + 1,
                "title": doc.metadata.get("title") or "平台规则",
                "sourcePath": doc.metadata.get("source_path") or "knowledge",
                "excerpt": doc.page_content[:260],
                "rrfScore": score_by_idx.get(hit.index),
                "rerankScore": round(hit.relevance_score, 4),
                "passedThreshold": hit.relevance_score >= settings.rag_rerank_threshold,
            }
        )

    return {
        "activeVersion": active,
        "hybridEnabled": is_hybrid_enabled(),
        "rerankModel": settings.rag_rerank_model,
        "rerankThreshold": settings.rag_rerank_threshold,
        "initialRecall": initial_items,
        "reranked": reranked_items,
    }
