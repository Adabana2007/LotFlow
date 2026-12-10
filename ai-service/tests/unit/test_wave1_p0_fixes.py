"""Wave 1 P0 回归测试：语义缓存隔离、引用保留、真实 Token 统计、助手超时与 traceparent 透传。"""

from __future__ import annotations

import asyncio

import pytest
from fastapi.testclient import TestClient
from langchain_core.documents import Document
from langchain_core.messages import AIMessage
from langgraph.checkpoint.memory import MemorySaver

from ai_service.agent import graph
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.core.semantic_cache import CachedRuleAnswer
from ai_service.main import app


@pytest.mark.asyncio
async def test_my_data_never_leaks_across_users_via_semantic_cache(monkeypatch):
    """不同用户问相同的 my_data 问题，必须各自查询自己的数据，绝不读写语义缓存。"""
    cache_reads = 0
    cache_writes = 0

    async def fake_ensure_ready():
        return "v1-test"

    async def fake_lookup(question: str, version: str):
        nonlocal cache_reads
        cache_reads += 1
        return CachedRuleAnswer(answer="LEAKED_CACHE", citations=[])

    async def fake_remember(question: str, answer: str, cited: list[str], version: str, *, items=None):
        nonlocal cache_writes
        cache_writes += 1

    async def fake_run_structured(prompt, schema, variables, *, timeout=None):
        return (
            graph.IntentDecision(intent="my_data", reason="查询个人钱包"),
            {"prompt_tokens": 40, "completion_tokens": 12},
        )

    class FakeAgent:
        def __init__(self, user_id: int):
            self._user_id = user_id

        async def ainvoke(self, payload: dict):
            return {
                "messages": [
                    AIMessage(
                        content=f"用户 {self._user_id} 可用余额为 {self._user_id * 10}.00 元",
                        usage_metadata={"input_tokens": 120, "output_tokens": 35, "total_tokens": 155},
                    )
                ]
            }

    def fake_create_agent(*, model, tools, system_prompt):
        # build_tools 返回闭包，直接借助 state 校验不同用户。
        return FakeAgent(user_id=captured_users[-1])

    captured_users: list[int] = []

    def fake_build_tools(user_id: int):
        captured_users.append(user_id)
        return []

    monkeypatch.setattr(graph, "ensure_ready", fake_ensure_ready)
    monkeypatch.setattr(graph, "lookup_rule_qa", fake_lookup)
    monkeypatch.setattr(graph, "remember_rule_qa", fake_remember)
    monkeypatch.setattr(graph, "run_structured", fake_run_structured)
    monkeypatch.setattr(graph, "create_agent", fake_create_agent)
    monkeypatch.setattr(graph, "build_tools", fake_build_tools)
    monkeypatch.setattr(graph, "chat_model", lambda: object())
    monkeypatch.setattr(graph, "_compiled", graph._build().compile(checkpointer=MemorySaver()))

    data_u1, meta_u1 = await graph.answer(101, "查一下我的钱包余额")
    data_u2, meta_u2 = await graph.answer(202, "查一下我的钱包余额")

    assert "1010.00" in data_u1["answer"]
    assert "2020.00" in data_u2["answer"]
    assert data_u1["answer"] != data_u2["answer"]
    assert cache_reads == 0
    assert cache_writes == 0
    assert meta_u1["cache_hit"] is False
    assert meta_u2["cache_hit"] is False
    assert meta_u1["prompt_tokens"] == 160
    assert meta_u1["completion_tokens"] == 47


@pytest.mark.asyncio
async def test_rule_qa_cache_preserves_citations_and_token_stats(monkeypatch):
    """公共 rule_qa 首次写入缓存时保留 citations，二次命中直接返回且不丢失引用。"""
    memory_cache: dict[tuple[str, str], CachedRuleAnswer] = {}
    retrieve_calls = 0

    async def fake_ensure_ready():
        return "v1-test"

    async def fake_lookup(question: str, version: str):
        return memory_cache.get((question, version))

    async def fake_remember(question: str, answer: str, cited: list[str], version: str, *, items=None):
        memory_cache[(question, version)] = CachedRuleAnswer(answer=answer, citations=list(cited))

    async def fake_run_structured(prompt, schema, variables, *, timeout=None):
        return (
            graph.IntentDecision(intent="rule_qa", reason="询问拍卖顺延规则"),
            {"prompt_tokens": 50, "completion_tokens": 10},
        )

    async def fake_retrieve(query: str, document_type: str | None = None):
        nonlocal retrieve_calls
        retrieve_calls += 1
        doc = Document(
            page_content="拍卖结束前 5 分钟内出价顺延 2 分钟，最多顺延 30 分钟。",
            metadata={"source_path": "knowledge/v1/03-auction-rules.md", "title": "出价规则"},
        )
        return [doc], "v1-test"

    class FakeModel:
        async def ainvoke(self, messages):
            return AIMessage(
                content="根据平台规则，拍卖结束前 5 分钟内有效出价会顺延 2 分钟 [K1]。",
                usage_metadata={"input_tokens": 200, "output_tokens": 45, "total_tokens": 245},
            )

    monkeypatch.setattr(graph, "ensure_ready", fake_ensure_ready)
    monkeypatch.setattr(graph, "lookup_rule_qa", fake_lookup)
    monkeypatch.setattr(graph, "remember_rule_qa", fake_remember)
    monkeypatch.setattr(graph, "run_structured", fake_run_structured)
    monkeypatch.setattr(graph, "retrieve", fake_retrieve)
    monkeypatch.setattr(graph, "chat_model", lambda: FakeModel())
    monkeypatch.setattr(graph, "_compiled", graph._build().compile(checkpointer=MemorySaver()))

    first_data, first_meta = await graph.answer(1, "拍卖最后五分钟出价会顺延多久？")
    second_data, second_meta = await graph.answer(2, "拍卖最后五分钟出价会顺延多久？")

    assert retrieve_calls == 1
    assert first_meta["cache_hit"] is False
    assert first_meta["prompt_tokens"] == 250
    assert first_meta["completion_tokens"] == 55
    assert first_data["citations"] == ["[K1] 出价规则 · knowledge/v1/03-auction-rules.md"]

    assert second_meta["cache_hit"] is True
    assert second_data["answer"] == first_data["answer"]
    assert second_data["citations"] == ["[K1] 出价规则 · knowledge/v1/03-auction-rules.md"]
    assert second_meta["prompt_tokens"] == 50
    assert second_meta["completion_tokens"] == 10


@pytest.mark.asyncio
async def test_assistant_uses_assistant_timeout(monkeypatch):
    """助手执行必须受 assistant_timeout 约束，而不是误用更长的 request_timeout。"""
    settings = graph.get_settings()
    monkeypatch.setattr(settings, "assistant_timeout", 0.05)
    monkeypatch.setattr(settings, "request_timeout", 60.0)

    async def fake_ensure_ready():
        return "v1-test"

    class SlowGraph:
        async def ainvoke(self, state, config):
            await asyncio.sleep(0.3)
            return {}

    monkeypatch.setattr(graph, "ensure_ready", fake_ensure_ready)
    monkeypatch.setattr(graph, "_compiled", SlowGraph())

    with pytest.raises(AiServiceError) as exc_info:
        await graph.answer(1, "测试超时")
    assert exc_info.value.code == ErrorCode.UPSTREAM_TIMEOUT


def test_w3c_traceparent_propagates_identical_trace_id(monkeypatch):
    """收到 Java 侧传入的 W3C traceparent 头时，返回相同的 32 位 traceId。"""
    expected_trace_id = "4bf92f3577b34da6a3ce929d0e0e4736"
    traceparent = f"00-{expected_trace_id}-00f067aa0ba902b7-01"

    async def fake_answer(user_id: int, question: str, *, thread_id: str | None = None):
        from ai_service.core.tracing import current_trace_id

        return (
            {"answer": "ok", "citations": [], "threadId": "t1", "status": "completed"},
            {
                "model": "deepseek-chat",
                "prompt_tokens": 10,
                "completion_tokens": 5,
                "latency_ms": 12,
                "prompt_version": "v1",
                "trace_id": current_trace_id(),
                "cache_hit": False,
            },
        )

    monkeypatch.setattr("ai_service.api.v1.assistant.answer", fake_answer)
    client = TestClient(app)
    response = client.post(
        "/v1/ai/assistant",
        json={"input": {"question": "hi"}, "meta": {"userId": 1}},
        headers={
            "X-Internal-Token": "dev-internal-token",
            "traceparent": traceparent,
        },
    )
    assert response.status_code == 200
    assert response.json()["meta"]["traceId"] == expected_trace_id
