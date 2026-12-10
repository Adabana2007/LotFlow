from __future__ import annotations

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from ai_service import __version__
from ai_service.agent.graph import init_assistant
from ai_service.api.v1.router import router as v1_router
from ai_service.clients.rerank import close_rerank_client
from ai_service.core.config import get_settings
from ai_service.core.errors import (
    AiServiceError,
    ai_error_handler,
    unhandled_error_handler,
)
from ai_service.core.tracing import TraceIdLogFilter, configure_tracing
from ai_service.rag.indexer import ensure_ready, status


def _configure_logging() -> None:
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s [lotflow-ai,%(trace_id)s] %(name)s - %(message)s",
    )
    trace_filter = TraceIdLogFilter()
    root_logger = logging.getLogger()
    for handler in root_logger.handlers:
        handler.addFilter(trace_filter)
    root_logger.addFilter(trace_filter)


_configure_logging()
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    if not settings.chat_configured:
        logger.warning("DEEPSEEK_API_KEY 未配置，AI 能力将不可用")
    try:
        await ensure_ready()
    except AiServiceError as exc:
        # 索引没建好不影响进程启动，/ready 会如实反映。
        logger.warning("knowledge index not ready: %s", exc.message)
    try:
        await init_assistant()
    except Exception as exc:
        # checkpointer 不可用时助手返回 AI_UNAVAILABLE，其余能力不受影响。
        logger.warning("assistant graph init failed: %s", type(exc).__name__)
    try:
        yield
    finally:
        await close_rerank_client()


def create_app() -> FastAPI:
    app = FastAPI(title="LotFlow AI Service", version=__version__, lifespan=lifespan)
    app.add_exception_handler(AiServiceError, ai_error_handler)
    app.add_exception_handler(Exception, unhandled_error_handler)
    configure_tracing(app)
    app.include_router(v1_router, prefix="/v1")

    @app.get("/health")
    async def health() -> dict:
        return {"status": "ok", "version": __version__}

    @app.get("/ready")
    async def ready() -> dict:
        settings = get_settings()
        state = status()
        checks = {
            "chatConfigured": settings.chat_configured,
            "knowledgeReady": state.ready,
            "knowledgeVersion": state.active_version,
        }
        return {"ready": all([checks["chatConfigured"], checks["knowledgeReady"]]), **checks}

    return app


app = create_app()
