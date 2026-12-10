from __future__ import annotations

import pytest
from pydantic import ValidationError

from ai_service.schemas.capabilities import (
    ChatRisk,
    DisputeSummary,
    ListingDraft,
    ReviewRisk,
    SellerAnalysis,
)


def test_listing_draft_accepts_snake_and_camel():
    model = ListingDraft(
        title="测试商品",
        description="描述",
        category_code="DIGITAL",
        condition_code="GOOD",
        suggestedStartPrice="99.00",
        missingInformation=["成色"],
    )
    dumped = model.model_dump(by_alias=True)
    assert dumped["categoryCode"] == "DIGITAL"
    assert dumped["suggestedStartPrice"] == "99.00"
    assert dumped["missingInformation"] == ["成色"]


def test_listing_draft_rejects_blank_title():
    with pytest.raises(ValidationError):
        ListingDraft(title="", description="d", category_code="C", condition_code="N")


def test_risk_level_is_restricted():
    assert ReviewRisk(risk_level="HIGH").risk_level == "HIGH"
    with pytest.raises(ValidationError):
        ReviewRisk(risk_level="CRITICAL")


def test_chat_risk_evidence_length_limit():
    with pytest.raises(ValidationError):
        ChatRisk(risk_level="LOW", evidence_summary="x" * 2001)


def test_seller_and_dispute_require_core_fields():
    with pytest.raises(ValidationError):
        SellerAnalysis(summary="")
    with pytest.raises(ValidationError):
        DisputeSummary(timeline="", recommendation="人工复核")
