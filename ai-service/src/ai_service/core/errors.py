"""统一错误码与异常，对齐 Java 侧的 ResultCode.AI_UNAVAILABLE 语义。"""

from __future__ import annotations

from enum import StrEnum

from fastapi import Request
from fastapi.responses import JSONResponse


class ErrorCode(StrEnum):
    VALIDATION_FAILED = "VALIDATION_FAILED"
    UPSTREAM_FAILED = "UPSTREAM_FAILED"
    AI_UNAVAILABLE = "AI_UNAVAILABLE"
    UPSTREAM_TIMEOUT = "UPSTREAM_TIMEOUT"
    UNAUTHORIZED = "UNAUTHORIZED"
    NOT_FOUND = "NOT_FOUND"


_STATUS = {
    ErrorCode.VALIDATION_FAILED: 422,
    ErrorCode.UPSTREAM_FAILED: 502,
    ErrorCode.AI_UNAVAILABLE: 503,
    ErrorCode.UPSTREAM_TIMEOUT: 504,
    ErrorCode.UNAUTHORIZED: 401,
    ErrorCode.NOT_FOUND: 404,
}

_RETRYABLE = {
    ErrorCode.UPSTREAM_FAILED: True,
    ErrorCode.UPSTREAM_TIMEOUT: True,
    ErrorCode.AI_UNAVAILABLE: True,
}


class AiServiceError(Exception):
    """业务可识别的错误。message 会原样返回给调用方，不要放敏感信息。"""

    def __init__(self, code: ErrorCode, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message

    @property
    def status_code(self) -> int:
        return _STATUS[self.code]

    @property
    def retryable(self) -> bool:
        return _RETRYABLE.get(self.code, False)


async def ai_error_handler(_: Request, exc: AiServiceError) -> JSONResponse:
    return JSONResponse(
        status_code=exc.status_code,
        content={"code": exc.code.value, "message": exc.message, "retryable": exc.retryable},
    )


async def unhandled_error_handler(_: Request, exc: Exception) -> JSONResponse:
    # 不把内部异常文本透给调用方，避免泄漏 prompt 或连接串。
    return JSONResponse(
        status_code=503,
        content={
            "code": ErrorCode.AI_UNAVAILABLE.value,
            "message": "AI 服务暂不可用",
            "retryable": True,
        },
    )
