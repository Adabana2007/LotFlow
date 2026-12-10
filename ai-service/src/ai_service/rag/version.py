"""语料版本与分布式锁。

版本切换必须原子：先写入新版本 chunk，再切换 active-version，最后清理旧版本。
重建期间检索仍读旧版本，不会混读两套规则。
"""

from __future__ import annotations

import hashlib
import uuid
from pathlib import Path

from redis.asyncio import Redis

from ai_service.core.config import get_settings

ACTIVE_KEY = "lotflow:ai:rag:active-version"
LOCK_KEY = "lotflow:ai:rag:knowledge-index-lock"

_RELEASE_LUA = """
if redis.call('get', KEYS[1]) == ARGV[1] then
  return redis.call('del', KEYS[1])
end
return 0
"""


def corpus_version(files: list[Path]) -> str:
    digest = hashlib.sha256()
    for path in files:
        digest.update(path.name.encode("utf-8"))
        digest.update(b"\x00")
        digest.update(path.read_bytes())
        digest.update(b"\x00")
    return digest.hexdigest()[:16]


class VersionStore:
    def __init__(self, url: str | None = None) -> None:
        self._redis = Redis.from_url(url or get_settings().redis_url, decode_responses=True)

    async def active(self) -> str | None:
        value = await self._redis.get(ACTIVE_KEY)
        return value or None

    async def publish(self, version: str) -> None:
        await self._redis.set(ACTIVE_KEY, version)

    async def acquire(self, ttl: int = 300) -> str | None:
        token = uuid.uuid4().hex
        acquired = await self._redis.set(LOCK_KEY, token, nx=True, ex=ttl)
        return token if acquired else None

    async def release(self, token: str) -> None:
        await self._redis.eval(_RELEASE_LUA, 1, LOCK_KEY, token)

    async def close(self) -> None:
        await self._redis.aclose()


_store: VersionStore | None = None


def version_store() -> VersionStore:
    global _store
    if _store is None:
        _store = VersionStore()
    return _store
