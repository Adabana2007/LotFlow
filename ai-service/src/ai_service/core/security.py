"""内部鉴权：只接受 Java 业务侧带过来的共享 token。"""

from __future__ import annotations

import hmac

from fastapi import Header

from ai_service.core.config import get_settings
from ai_service.core.errors import AiServiceError, ErrorCode


async def require_internal_token(
    x_internal_token: str | None = Header(default=None, alias="X-Internal-Token"),
) -> None:
    expected = get_settings().internal_token
    # 固定时间比较，避免通过响应时间猜 token。
    if not x_internal_token or not hmac.compare_digest(x_internal_token, expected):
        raise AiServiceError(ErrorCode.UNAUTHORIZED, "内部凭证无效")
