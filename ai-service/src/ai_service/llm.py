"""模型工厂与统一结构化调用。

所有能力都走 run_structured，避免 prompt、重试、用量统计散落在各业务模块。
"""

from __future__ import annotations

import asyncio
import logging
import time
from functools import lru_cache
from typing import TypeVar

from langchain_core.language_models import BaseChatModel
from pydantic import BaseModel

from ai_service.core.config import get_settings
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.core.tracing import current_trace_id

logger = logging.getLogger(__name__)

TModel = TypeVar("TModel", bound=BaseModel)


@lru_cache
def chat_model() -> BaseChatModel:
    settings = get_settings()
    if not settings.chat_configured:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "对话模型未配置")
    # DeepSeek 走 OpenAI 兼容协议，官方集成包已经在 base_url 与字段处理上做过适配。
    from langchain_deepseek import ChatDeepSeek

    return ChatDeepSeek(
        model=settings.deepseek_model,
        api_key=settings.deepseek_key,
        api_base=settings.deepseek_base_url,
        temperature=0.2,
        timeout=settings.request_timeout,
        max_retries=1,
    )


@lru_cache
def embedding_model():
    settings = get_settings()
    if not settings.embedding_configured:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "向量模型未配置")
    from langchain_openai import OpenAIEmbeddings

    return OpenAIEmbeddings(
        model=settings.embedding_model,
        api_key=settings.dashscope_key,
        base_url=settings.dashscope_base_url,
        dimensions=settings.embedding_dimensions,
        # 百炼不支持 tiktoken 预切分，必须关掉，否则请求直接报错。
        check_embedding_ctx_length=False,
        # 百炼 text-embedding-v4 单次批量上限为 10 条，超过会返回 InvalidParameter。
        chunk_size=10,
    )


def _usage(raw) -> tuple[int | None, int | None, str | None]:
    if raw is None:
        return None, None, None
    meta = getattr(raw, "usage_metadata", None) or {}
    response_meta = getattr(raw, "response_metadata", None) or {}
    return (
        meta.get("input_tokens"),
        meta.get("output_tokens"),
        response_meta.get("model_name") or response_meta.get("model"),
    )


async def run_structured(
    prompt_template,
    schema: type[TModel],
    variables: dict,
    *,
    timeout: float | None = None,
) -> tuple[TModel, dict]:
    """结构化调用：失败重试一次，仍失败按上游错误抛出。"""
    settings = get_settings()
    model = chat_model().with_structured_output(schema, include_raw=True)
    chain = prompt_template | model
    deadline = timeout or settings.request_timeout
    started = time.perf_counter()
    last_error: Exception | None = None

    for attempt in range(2):
        try:
            result = await asyncio.wait_for(
                chain.ainvoke(variables), timeout=deadline
            )
            parsed = result.get("parsed") if isinstance(result, dict) else result
            if parsed is None:
                raise ValueError(str(result.get("parsing_error") if isinstance(result, dict) else ""))
            prompt_tokens, completion_tokens, model_name = _usage(
                result.get("raw") if isinstance(result, dict) else None
            )
            meta = {
                "model": model_name or settings.deepseek_model,
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
                "latency_ms": int((time.perf_counter() - started) * 1000),
                "prompt_version": settings.prompt_version,
                "trace_id": current_trace_id(),
            }
            return parsed, meta
        except asyncio.TimeoutError as exc:
            last_error = exc
            logger.warning("structured call timeout, attempt=%s", attempt + 1)
        except Exception as exc:  # 解析失败与网络失败都重试一次
            last_error = exc
            logger.warning("structured call failed, attempt=%s, error=%s", attempt + 1, type(exc).__name__)

    if isinstance(last_error, asyncio.TimeoutError):
        raise AiServiceError(ErrorCode.UPSTREAM_TIMEOUT, "模型调用超时")
    raise AiServiceError(ErrorCode.UPSTREAM_FAILED, "模型结构化输出失败")
