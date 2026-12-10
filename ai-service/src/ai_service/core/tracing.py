"""跨语言分布式链路追踪（W3C TraceContext + OpenTelemetry）与可选 Langfuse 官方回调。

沿用 Java Spring Boot 通过 RestClient/WebClient 传下来的 traceparent 头，
并在日志、反向调用 Java 内部 API 以及 LLM 调用链中保持同一 32 位 traceId。
"""

from __future__ import annotations

import contextlib
import logging
import os

from ai_service.core.config import get_settings

logger = logging.getLogger(__name__)

_tracer = None


class TraceIdLogFilter(logging.Filter):
    """将当前 OTel span 的 traceId 注入所有 Python 日志记录，方便与 Java 日志对齐检索。"""

    def filter(self, record: logging.LogRecord) -> bool:
        record.trace_id = current_trace_id() or "-"
        return True


def configure_tracing(app=None) -> None:
    """初始化 OpenTelemetry TracerProvider、可选 OTLP Exporter 与 FastAPI 自动插桩。"""
    global _tracer
    with contextlib.suppress(Exception):
        from opentelemetry import trace
        from opentelemetry.sdk.resources import Resource
        from opentelemetry.sdk.trace import TracerProvider

        provider = TracerProvider(resource=Resource.create({"service.name": "lotflow-ai"}))
        otlp_endpoint = os.getenv("OTEL_EXPORTER_OTLP_ENDPOINT", "").strip()
        if otlp_endpoint:
            from opentelemetry.exporter.otlp.proto.http.trace_exporter import OTLPSpanExporter
            from opentelemetry.sdk.trace.export import BatchSpanProcessor

            provider.add_span_processor(BatchSpanProcessor(OTLPSpanExporter()))
        trace.set_tracer_provider(provider)
        _tracer = trace.get_tracer("lotflow.ai")
        if app is not None:
            from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor

            FastAPIInstrumentor.instrument_app(app)


def inject_trace_headers(headers: dict[str, str]) -> dict[str, str]:
    """将当前活跃 Span 上下文按 W3C traceparent 规范注入出站 HTTP 请求头。"""
    with contextlib.suppress(Exception):
        from opentelemetry.propagate import inject

        inject(headers)
    return headers


def current_trace_id() -> str | None:
    with contextlib.suppress(Exception):
        from opentelemetry import trace

        span = trace.get_current_span()
        ctx = span.get_span_context()
        if ctx.is_valid:
            return format(ctx.trace_id, "032x")
    return None


def langfuse_callbacks(user_id: int, thread_id: str) -> list:
    """当环境配置了 Langfuse 凭据且已安装 langfuse SDK 时返回官方 CallbackHandler。"""
    settings = get_settings()
    if not settings.langfuse_configured:
        return []
    with contextlib.suppress(Exception):
        from langfuse.langchain import CallbackHandler

        return [
            CallbackHandler(
                public_key=settings.langfuse_public_key,
                secret_key=settings.langfuse_secret_key,
                host=settings.langfuse_host or None,
                user_id=str(user_id),
                session_id=thread_id,
                trace_id=current_trace_id(),
            )
        ]
    return []
