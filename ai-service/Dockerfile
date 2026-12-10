# syntax=docker/dockerfile:1.7

FROM python:3.13-slim AS builder
WORKDIR /app

# 引入官方 uv 实现极速、可复现的 Python 依赖安装
COPY --from=ghcr.io/astral-sh/uv:0.6 /uv /usr/local/bin/uv

ENV UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy

COPY pyproject.toml README.md ./
COPY src ./src

RUN uv venv /app/.venv \
    && uv pip install --python /app/.venv/bin/python --no-cache .

FROM python:3.13-slim AS runtime
WORKDIR /app

RUN groupadd --system --gid 1001 lotflow \
    && useradd --system --uid 1001 --gid lotflow --home /app --shell /sbin/nologin lotflow

COPY --from=builder --chown=lotflow:lotflow /app/.venv /app/.venv
COPY --chown=lotflow:lotflow src ./src
COPY --chown=lotflow:lotflow knowledge ./knowledge

USER lotflow

ENV PATH="/app/.venv/bin:$PATH" \
    PYTHONPATH="/app/src" \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

EXPOSE 8000

HEALTHCHECK --interval=20s --timeout=5s --start-period=25s --retries=5 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=4)"]

CMD ["uvicorn", "ai_service.main:app", "--host", "0.0.0.0", "--port", "8000"]
