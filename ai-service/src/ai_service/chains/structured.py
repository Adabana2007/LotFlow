"""结构化能力的统一执行入口。"""

from __future__ import annotations

import json
from typing import Any

from ai_service.chains.registry import CAPABILITIES
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.llm import run_structured


async def run_capability(capability: str, payload: dict[str, Any]) -> tuple[Any, dict]:
    spec = CAPABILITIES.get(capability)
    if spec is None:
        raise AiServiceError(ErrorCode.NOT_FOUND, f"未知的 AI 能力: {capability}")

    # 输入序列化成 JSON 文本，和原 Java 版 toJson(Map) 的行为保持一致。
    variables: dict[str, Any] = {
        "payload": json.dumps(payload, ensure_ascii=False, default=str)
    }
    if spec.context_builder is not None:
        # 依据先检索再生成：模型只能使用注入的条款，不能自造规则。
        variables["context"] = await spec.context_builder(payload)
    return await run_structured(spec.prompt, spec.schema, variables)
