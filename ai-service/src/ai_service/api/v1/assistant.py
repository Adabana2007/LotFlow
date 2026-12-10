from __future__ import annotations

import json
import logging

from fastapi import APIRouter, Depends, Request
from pydantic import Field

from ai_service.agent.graph import answer, resume_approval, stream_answer
from ai_service.api.deps import envelope
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.core.security import require_internal_token
from ai_service.schemas.common import CamelModel, TaskRequest

logger = logging.getLogger(__name__)

router = APIRouter(dependencies=[Depends(require_internal_token)])


class ApprovalRequest(CamelModel):
    approved: bool


class AssistantStreamRequest(CamelModel):
    question: str = Field(min_length=1, max_length=2000)
    user_id: int = Field(gt=0)
    thread_id: str | None = Field(default=None, max_length=64)


@router.post("/assistant")
async def assistant(request: TaskRequest) -> dict:
    question = (request.input or {}).get("question")
    thread_id = (request.input or {}).get("threadId")
    user_id = request.meta.user_id
    if not question or not str(question).strip():
        raise AiServiceError(ErrorCode.VALIDATION_FAILED, "question 不能为空")
    if not user_id:
        raise AiServiceError(ErrorCode.VALIDATION_FAILED, "缺少用户身份")
    data, meta = await answer(
        int(user_id),
        str(question),
        thread_id=str(thread_id) if thread_id else None,
    )
    return envelope(data, meta)


@router.post("/assistant/stream")
async def assistant_stream(request: AssistantStreamRequest, raw_request: Request):
    """基于 sse-starlette 输出标准 SSE 流，客户端断连时立即取消上游图执行实现止损。"""
    from sse_starlette.sse import EventSourceResponse

    async def event_generator():
        async for event_name, payload in stream_answer(
            request.user_id,
            request.question.strip(),
            thread_id=request.thread_id,
        ):
            if await raw_request.is_disconnected():
                logger.info("sse client disconnected, stopping stream")
                break
            yield {
                "event": event_name,
                "data": json.dumps(payload, ensure_ascii=False),
            }

    return EventSourceResponse(
        event_generator(),
        ping=15,
        headers={"X-Accel-Buffering": "no", "Cache-Control": "no-cache"},
    )


@router.post("/assistant/approvals/{thread_id}")
async def approve(thread_id: str, request: ApprovalRequest) -> dict:
    # 确认动作只推进被中断的 LangGraph 状态，实际改价/下架已由 Java 业务事务原子完成。
    return await resume_approval(thread_id, request.approved)
