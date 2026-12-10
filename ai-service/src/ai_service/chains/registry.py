"""能力注册表：capability → (输出契约, prompt, 可选检索依据)。

新增能力只需在这里加一行，api 层和 Java 侧都不用改协议。
"""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from typing import Any

from langchain_core.prompts import ChatPromptTemplate
from pydantic import BaseModel

from ai_service import prompts
from ai_service.rag.indexer import DOCTYPE_CONTRABAND
from ai_service.rag.retriever import format_docs, retrieve
from ai_service.schemas.capabilities import (
    ChatRisk,
    DisputeSummary,
    ListingDraft,
    ReviewRisk,
    SellerAnalysis,
)

ContextBuilder = Callable[[dict[str, Any]], Awaitable[str]]


@dataclass(frozen=True)
class Capability:
    schema: type[BaseModel]
    prompt: ChatPromptTemplate
    description: str
    context_builder: ContextBuilder | None = None


async def _contraband_context(payload: dict[str, Any]) -> str:
    """按商品标题与类目检索禁售条款。

    只查 CONTRABAND 库：交易规则（保证金、结算）与审核判定无关，
    混进来会让模型把定价条款误当成禁售依据。
    """
    query = " ".join(
        str(payload.get(key, "")) for key in ("title", "category", "condition", "defects")
    ).strip()
    if not query:
        return ""
    documents, _ = await retrieve(query, k=6, document_type=DOCTYPE_CONTRABAND)
    if not documents:
        # 空召回必须显式告知"没有依据"，否则模型会退回常识判断并编造规则。
        return "未检索到匹配的禁售条款。"
    return format_docs(documents)


CAPABILITIES: dict[str, Capability] = {
    "listing-draft": Capability(
        ListingDraft,
        prompts.prompt(prompts.LISTING_DRAFT_SYSTEM),
        "发布草稿生成",
    ),
    "review-risk": Capability(
        ReviewRisk,
        prompts.prompt_with_context(prompts.REVIEW_RISK_SYSTEM),
        "商品审核风险初筛",
        context_builder=_contraband_context,
    ),
    "chat-risk": Capability(
        ChatRisk,
        prompts.prompt(prompts.CHAT_RISK_SYSTEM),
        "聊天风险初筛",
    ),
    "seller-analysis": Capability(
        SellerAnalysis,
        prompts.prompt(prompts.SELLER_ANALYSIS_SYSTEM),
        "商家经营建议",
    ),
    "dispute-summary": Capability(
        DisputeSummary,
        prompts.prompt(prompts.DISPUTE_SUMMARY_SYSTEM),
        "争议证据整理",
    ),
}
