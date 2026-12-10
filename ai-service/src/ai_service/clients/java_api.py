"""Java 内部只读 API 客户端。

工具不允许直连业务库：商品、订单、钱包的可见性规则在 Java 里，
重复实现一份必然出现越权。同时自动透传 W3C traceparent 链路头。
"""

from __future__ import annotations

import httpx

from ai_service.core.config import get_settings
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.core.tracing import inject_trace_headers


async def _get(path: str, user_id: int) -> str:
    settings = get_settings()
    headers = inject_trace_headers(
        {"X-Internal-Token": settings.internal_token, "X-User-Id": str(user_id)}
    )
    url = f"{settings.java_base_url}{path}"
    try:
        async with httpx.AsyncClient(timeout=3.0) as client:
            response = await client.get(url, headers=headers)
        response.raise_for_status()
        return response.text
    except httpx.HTTPError as exc:
        raise AiServiceError(ErrorCode.UPSTREAM_FAILED, "业务数据暂时查不到") from exc


async def my_listings(user_id: int) -> str:
    return await _get("/internal/ai/my-listings", user_id)


async def my_orders(user_id: int) -> str:
    return await _get("/internal/ai/my-orders", user_id)


async def my_wallet(user_id: int) -> str:
    return await _get("/internal/ai/my-wallet", user_id)
