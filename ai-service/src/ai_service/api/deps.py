"""响应信封：把内部 snake_case 元数据转成 Java 侧能直接读的 camelCase。"""

from __future__ import annotations

from typing import Any

from pydantic import BaseModel

from ai_service.schemas.common import AiCallMeta


def envelope(data: BaseModel | dict[str, Any], meta: dict[str, Any]) -> dict[str, Any]:
    payload = data.model_dump(by_alias=True) if isinstance(data, BaseModel) else data
    call_meta = AiCallMeta(**meta).model_dump(by_alias=True)
    return {"data": payload, "meta": call_meta}
