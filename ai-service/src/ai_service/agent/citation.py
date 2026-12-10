"""引用编号解析与结构化溯源条目构建。

模型只会返回 [K1] 这样的标记，真正的来源必须从本次检索到的文档回查，
越界编号直接丢弃，避免把不存在或未使用的资料展示成引用。
"""

from __future__ import annotations

import re
from collections.abc import Iterable

from langchain_core.documents import Document

CITATION_PATTERN = re.compile(r"\[K(\d{1,3})\]")


def referenced_numbers(answer: str) -> list[int]:
    seen: list[int] = []
    for match in CITATION_PATTERN.finditer(answer or ""):
        number = int(match.group(1))
        if number not in seen:
            seen.append(number)
    return seen


def citations(answer: str, documents: Iterable[Document]) -> list[str]:
    docs = list(documents)
    result: list[str] = []
    for number in referenced_numbers(answer):
        if number < 1 or number > len(docs):
            continue
        metadata = docs[number - 1].metadata
        title = metadata.get("title") or "平台规则"
        source = metadata.get("source_path") or "knowledge"
        result.append(f"[K{number}] {title} · {source}")
    return result


def citation_items(answer: str, documents: Iterable[Document]) -> list[dict]:
    """构建结构化引用列表，供 SSE citation 事件与前端右侧原文抽屉直接展示。"""
    docs = list(documents)
    items: list[dict] = []
    for number in referenced_numbers(answer):
        if number < 1 or number > len(docs):
            continue
        doc = docs[number - 1]
        metadata = doc.metadata or {}
        items.append(
            {
                "code": f"K{number}",
                "title": metadata.get("title") or "平台规则",
                "sourcePath": metadata.get("source_path") or "knowledge",
                "excerpt": (doc.page_content or "")[:600],
            }
        )
    return items
