from __future__ import annotations

from fastapi import APIRouter

from ai_service.api.v1 import admin, assistant, tasks

router = APIRouter()
router.include_router(tasks.router, prefix="/ai", tags=["tasks"])
router.include_router(assistant.router, prefix="/ai", tags=["assistant"])
router.include_router(admin.router, prefix="/ai", tags=["admin"])
