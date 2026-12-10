from __future__ import annotations

from typing import Any, Generic, TypeVar

from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel

T = TypeVar("T")


class CamelModel(BaseModel):
    """Java 侧是 camelCase，这里统一做别名转换，避免字段名对不上。"""

    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="ignore")


class RequestMeta(CamelModel):
    trace_id: str | None = None
    user_id: int | None = None
    prompt_version: str | None = None


class TaskRequest(CamelModel):
    task_id: int | None = None
    input: dict[str, Any] = Field(default_factory=dict)
    meta: RequestMeta = Field(default_factory=RequestMeta)


class AiCallMeta(CamelModel):
    """回传给 Java 落库的调用元数据，缺一项 Java 就要回表补。"""

    model: str | None = None
    prompt_tokens: int | None = None
    completion_tokens: int | None = None
    latency_ms: int = 0
    prompt_version: str = "v1"
    cache_hit: bool = False


class Envelope(CamelModel, Generic[T]):
    data: T
    meta: AiCallMeta


class ErrorBody(CamelModel):
    code: str
    message: str
    retryable: bool = False
