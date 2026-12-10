"""五个结构化能力的输出契约。

字段与 Java 侧 record 逐字对齐（camelCase 由 CamelModel 生成别名），
校验规则替代原 Bean Validation 注解。
"""

from __future__ import annotations

from typing import Literal

from pydantic import Field

from ai_service.schemas.common import CamelModel

RiskLevel = Literal["LOW", "MEDIUM", "HIGH"]


class ListingDraft(CamelModel):
    title: str = Field(min_length=1, max_length=160)
    description: str = Field(min_length=1, max_length=5000)
    category_code: str = Field(min_length=1)
    condition_code: str = Field(min_length=1)
    defects: str | None = None
    suggested_start_price: str | None = None
    suggested_seckill_price: str | None = None
    suggested_shop_price: str | None = None
    missing_information: list[str] = Field(default_factory=list)


class ReviewRisk(CamelModel):
    risk_level: RiskLevel
    matched_rules: list[str] = Field(default_factory=list)
    evidence_summary: str | None = Field(default=None, max_length=3000)


class ChatRisk(CamelModel):
    risk_level: RiskLevel
    categories: list[str] = Field(default_factory=list)
    evidence_summary: str | None = Field(default=None, max_length=2000)


class SellerAnalysis(CamelModel):
    summary: str = Field(min_length=1)
    recommendations: list[str] = Field(default_factory=list)
    suggested_seckill_price: str | None = None
    suggested_shop_price: str | None = None


class DisputeSummary(CamelModel):
    timeline: str = Field(min_length=1)
    evidence_gaps: list[str] = Field(default_factory=list)
    recommendation: str = Field(min_length=1)
