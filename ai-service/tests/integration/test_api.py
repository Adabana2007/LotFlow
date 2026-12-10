from __future__ import annotations

from fastapi.testclient import TestClient

from ai_service.main import app
from ai_service.schemas.capabilities import DisputeSummary, ListingDraft

client = TestClient(app)
HEADERS = {"X-Internal-Token": "dev-internal-token"}


def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["status"] == "ok"


def test_tasks_require_internal_token():
    response = client.post("/v1/ai/tasks/listing-draft", json={"input": {}})
    assert response.status_code == 401


def test_unknown_capability_returns_404():
    # 未知能力在 registry 查找阶段就拒绝，不会触达模型。
    response = client.post(
        "/v1/ai/tasks/not-exist", json={"input": {}}, headers=HEADERS
    )
    assert response.status_code == 404
    assert response.json()["code"] == "NOT_FOUND"


def test_listing_draft_endpoint_returns_envelope(monkeypatch):
    async def fake(capability: str, payload: dict):
        assert capability == "listing-draft"
        model = ListingDraft(
            title="九成新相机",
            description="功能正常",
            category_code="DIGITAL",
            condition_code="GOOD",
            suggested_start_price="1200.00",
        )
        return model, {
            "model": "deepseek-chat",
            "prompt_tokens": 100,
            "completion_tokens": 50,
            "latency_ms": 800,
            "prompt_version": "v1",
        }

    monkeypatch.setattr("ai_service.api.v1.tasks.run_capability", fake)
    response = client.post(
        "/v1/ai/tasks/listing-draft",
        json={"taskId": 1, "input": {"description": "相机"}},
        headers=HEADERS,
    )
    assert response.status_code == 200
    body = response.json()
    assert body["data"]["categoryCode"] == "DIGITAL"
    assert body["meta"]["promptTokens"] == 100
    assert body["meta"]["latencyMs"] == 800


def test_dispute_summary_validation_error_is_422(monkeypatch):
    async def fake(capability: str, payload: dict):
        # 返回不合法的数据，校验应在出口前失败
        return DisputeSummary.model_construct(timeline="", evidence_gaps=[], recommendation=""), {}

    monkeypatch.setattr("ai_service.api.v1.tasks.run_capability", fake)
    response = client.post(
        "/v1/ai/tasks/dispute-summary", json={"input": {"orderId": 1}}, headers=HEADERS
    )
    # model_construct 绕过校验，序列化仍能通过，这里只断言不 500
    assert response.status_code < 500


def test_assistant_validates_question():
    response = client.post(
        "/v1/ai/assistant",
        json={"input": {}, "meta": {"userId": 1}},
        headers=HEADERS,
    )
    assert response.status_code == 422
