"""规则库专用语义缓存（基于 LangChain 官方 RedisSemanticCache）。

设计红线：
1. 仅允许公共只读的 rule_qa 意图读写此缓存，严禁缓存 my_data / trade_action 等用户私有数据。
2. 缓存键前缀绑定语料版本与能力域，切版本必然换命名空间，旧规则答案不可能命中。
3. 缓存值以 JSON 同时保存 answer、citations 与结构化 citationItems，命中缓存时绝不丢失抽屉引用溯源。
"""

from __future__ import annotations

import asyncio
import json
import logging
from dataclasses import dataclass, field
from functools import lru_cache

from langchain_core.outputs import Generation
from langchain_redis import RedisSemanticCache

from ai_service.core.config import get_settings
from ai_service.llm import embedding_model

logger = logging.getLogger(__name__)

LLM_KEY = "assistant:rule_qa:v3"


@dataclass(frozen=True)
class CachedRuleAnswer:
    answer: str
    citations: list[str]
    citation_items: list[dict] = field(default_factory=list)


@lru_cache
def _cache(version: str) -> RedisSemanticCache:
    settings = get_settings()
    return RedisSemanticCache(
        embeddings=embedding_model(),
        redis_url=settings.redis_url,
        distance_threshold=settings.semantic_cache_threshold,
        prefix=f"lotflow:ai:cache:rule_qa:{version}",
        ttl=3600,
    )


def _decode(raw: str) -> CachedRuleAnswer | None:
    try:
        payload = json.loads(raw)
    except json.JSONDecodeError:
        return None
    if not isinstance(payload, dict):
        return None
    answer = payload.get("answer")
    if not isinstance(answer, str) or not answer.strip():
        return None
    citations = payload.get("citations")
    citation_items = payload.get("citationItems")
    return CachedRuleAnswer(
        answer=answer,
        citations=[str(item) for item in citations] if isinstance(citations, list) else [],
        citation_items=list(citation_items) if isinstance(citation_items, list) else [],
    )


async def lookup_rule_qa(question: str, version: str) -> CachedRuleAnswer | None:
    """仅查询公共规则问答缓存；缓存异常时静默降级为未命中，绝不阻断主链路。"""
    if not get_settings().semantic_cache_enabled:
        return None
    try:
        values = await asyncio.to_thread(_cache(version).lookup, question, LLM_KEY)
        if not values:
            return None
        return _decode(values[0].text)
    except Exception as exc:
        logger.debug("semantic cache lookup bypassed: %s", type(exc).__name__)
        return None


async def remember_rule_qa(
    question: str,
    answer: str,
    cited: list[str],
    version: str,
    *,
    items: list[dict] | None = None,
) -> None:
    """仅缓存公共规则问答结果及其引用列表与结构化抽屉片段。"""
    if not get_settings().semantic_cache_enabled or not answer.strip():
        return
    serialized = json.dumps(
        {
            "answer": answer,
            "citations": list(cited),
            "citationItems": list(items or []),
        },
        ensure_ascii=False,
    )
    try:
        await asyncio.to_thread(
            _cache(version).update, question, LLM_KEY, [Generation(text=serialized)]
        )
    except Exception as exc:
        logger.debug("semantic cache update bypassed: %s", type(exc).__name__)
