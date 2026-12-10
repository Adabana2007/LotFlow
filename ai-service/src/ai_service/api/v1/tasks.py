"""五个结构化能力共用一个端点，capability 由路径决定。"""

from __future__ import annotations

from fastapi import APIRouter, Depends

from ai_service.api.deps import envelope
from ai_service.chains.structured import run_capability
from ai_service.core.security import require_internal_token
from ai_service.schemas.common import TaskRequest

router = APIRouter(dependencies=[Depends(require_internal_token)])


@router.post("/tasks/{capability}")
async def run_task(capability: str, request: TaskRequest) -> dict:
    data, meta = await run_capability(capability, request.input)
    return envelope(data, meta)
