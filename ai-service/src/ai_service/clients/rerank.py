"""DashScope qwen3-rerank 重排组件（实现 LangChain 官方 BaseDocumentCompressor 扩展点）。

使用进程级复用 httpx.AsyncClient 连接池，避免每次检索重建 TLS 连接；
上游重排超时或故障时自动降级回原始 RRF 顺序，绝不阻断 RAG 主链路。
"""

from __future__ import annotations

import logging
from collections.abc import Sequence
from dataclasses import dataclass

import httpx
from langchain_core.callbacks import Callbacks
from langchain_core.documents import BaseDocumentCompressor, Document

from ai_service.core.config import get_settings

logger = logging.getLogger(__name__)

RERANK_URL = "https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank"

_shared_client: httpx.AsyncClient | None = None


def _http_client() -> httpx.AsyncClient:
    global _shared_client
    if _shared_client is None or _shared_client.is_closed:
        _shared_client = httpx.AsyncClient(
            timeout=httpx.Timeout(6.0, connect=2.0),
            limits=httpx.Limits(max_connections=20, max_keepalive_connections=10),
        )
    return _shared_client


async def close_rerank_client() -> None:
    global _shared_client
    if _shared_client is not None and not _shared_client.is_closed:
        await _shared_client.aclose()
    _shared_client = None


@dataclass(frozen=True)
class RerankHit:
    index: int
    relevance_score: float


async def rerank_with_scores(
    query: str, documents: Sequence[str], *, top_n: int | None = None
) -> list[RerankHit]:
    """调用 DashScope Text-Rerank 返回按相关性降序排列的下标与分数；异常时返回空列表表示降级。"""
    settings = get_settings()
    if not settings.rag_rerank_enabled or not settings.dashscope_key or not documents:
        return []
    limit = min(len(documents), top_n or len(documents))
    payload = {
        "model": settings.rag_rerank_model,
        "input": {"query": query, "documents": list(documents)},
        "parameters": {"return_documents": False, "top_n": limit},
    }
    try:
        response = await _http_client().post(
            RERANK_URL,
            json=payload,
            headers={"Authorization": f"Bearer {settings.dashscope_key}"},
        )
        response.raise_for_status()
        results = response.json().get("output", {}).get("results", [])
        hits: list[RerankHit] = []
        for item in results:
            idx = int(item["index"])
            score = float(item.get("relevance_score", 0.0))
            if 0 <= idx < len(documents):
                hits.append(RerankHit(index=idx, relevance_score=score))
        return hits
    except Exception as exc:
        logger.warning("dashscope rerank degraded to initial recall: %s", type(exc).__name__)
        return []


async def rerank(query: str, documents: Sequence[str]) -> list[int]:
    """兼容旧调用签名，返回按相关度排序后的下标列表。"""
    hits = await rerank_with_scores(query, documents)
    return [hit.index for hit in hits]


class DashScopeRerankCompressor(BaseDocumentCompressor):
    """LangChain 标准文档压缩/精排器，封装 qwen3-rerank 并写入 metadata['rerank_score']。"""

    top_n: int = 5
    score_threshold: float | None = None

    def compress_documents(
        self,
        documents: Sequence[Document],
        query: str,
        callbacks: Callbacks | None = None,
    ) -> Sequence[Document]:
        # 同步入口直接回退截取，异步主链路统一走 acompress_documents。
        return list(documents)[: self.top_n]

    async def acompress_documents(
        self,
        documents: Sequence[Document],
        query: str,
        callbacks: Callbacks | None = None,
    ) -> Sequence[Document]:
        docs = list(documents)
        if not docs:
            return []
        hits = await rerank_with_scores(
            query,
            [doc.page_content for doc in docs],
            top_n=min(len(docs), self.top_n),
        )
        if not hits:
            return docs[: self.top_n]

        compressed: list[Document] = []
        for hit in hits:
            doc = docs[hit.index]
            meta = dict(doc.metadata)
            meta["rerank_score"] = round(hit.relevance_score, 4)
            meta["passed_threshold"] = (
                self.score_threshold is None or hit.relevance_score >= self.score_threshold
            )
            if self.score_threshold is None or hit.relevance_score >= self.score_threshold:
                compressed.append(Document(page_content=doc.page_content, metadata=meta))
        return compressed
