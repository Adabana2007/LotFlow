from __future__ import annotations

import logging

from fastapi import APIRouter, BackgroundTasks, Depends
from pydantic import Field

from ai_service.core.security import require_internal_token
from ai_service.rag import indexer, retriever
from ai_service.schemas.common import CamelModel

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/admin", dependencies=[Depends(require_internal_token)])


class KnowledgeDebugRequest(CamelModel):
    query: str = Field(min_length=1, max_length=500)
    top_k: int = Field(default=5, ge=1, le=15)
    document_type: str | None = Field(default=indexer.DOCTYPE_RULE)


class KnowledgeDocumentUploadRequest(CamelModel):
    filename: str = Field(min_length=4, max_length=85)
    content: str = Field(min_length=1, max_length=50000)
    document_type: str = Field(default=indexer.DOCTYPE_RULE)
    trigger_rebuild: bool = Field(default=True)


async def _safe_rebuild(force: bool) -> None:
    """后台重建任务异常只落状态与日志，避免 FastAPI BackgroundTasks 在响应发出后抛出未捕获异常。"""
    try:
        await indexer.rebuild(force)
    except Exception as exc:
        logger.warning("background knowledge rebuild finished with error: %s", type(exc).__name__)


@router.post("/knowledge/rebuild", status_code=202)
async def rebuild_knowledge(background: BackgroundTasks, force: bool = False) -> dict:
    background.add_task(_safe_rebuild, force)
    return {"status": "accepted", "force": force}


@router.get("/knowledge/status")
async def knowledge_status() -> dict:
    await indexer.ensure_ready()
    state = indexer.status()
    return {
        "ready": state.ready,
        "activeVersion": state.active_version,
        "lastError": state.last_error,
        "chunks": state.chunks,
    }


@router.get("/knowledge/documents")
async def list_knowledge_documents() -> dict:
    return {"items": indexer.list_documents()}


@router.post("/knowledge/documents", status_code=201)
async def upload_knowledge_document(
    request: KnowledgeDocumentUploadRequest,
    background: BackgroundTasks,
) -> dict:
    saved = indexer.save_document(request.filename, request.content, request.document_type)
    if request.trigger_rebuild:
        background.add_task(_safe_rebuild, True)
    return {**saved, "rebuildTriggered": request.trigger_rebuild}


@router.post("/knowledge/debug-search")
async def debug_knowledge_search(request: KnowledgeDebugRequest) -> dict:
    return await retriever.debug_search(
        request.query,
        k=request.top_k,
        document_type=request.document_type,
    )
