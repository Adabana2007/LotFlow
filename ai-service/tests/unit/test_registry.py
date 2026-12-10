from __future__ import annotations

from ai_service.chains.registry import CAPABILITIES


def test_all_five_capabilities_registered():
    assert set(CAPABILITIES) == {
        "listing-draft",
        "review-risk",
        "chat-risk",
        "seller-analysis",
        "dispute-summary",
    }


def test_each_capability_has_schema_and_prompt():
    for name, spec in CAPABILITIES.items():
        assert spec.schema is not None, name
        assert spec.prompt is not None, name
        assert spec.description, name
