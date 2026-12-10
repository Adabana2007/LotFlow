"""Wave 2 回归测试：混合检索重排压缩器、文档安全上传、多轮改写、SSE 流式事件序列与 HITL Command(resume)。"""

from __future__ import annotations

import pytest
from langchain_core.documents import Document
from langchain_core.messages import AIMessage
from langgraph.checkpoint.memory import MemorySaver

from ai_service.agent import graph
from ai_service.agent.citation import citation_items
from ai_service.clients import rerank as rerank_mod
from ai_service.core.errors import AiServiceError
from ai_service.rag import indexer


def test_citation_items_builds_structured_drawer_entries():
    docs = [
        Document(
            page_content="【拍卖规则 > 出价规则】拍卖结束前 5 分钟内出价顺延 2 分钟。",
            metadata={"title": "拍卖规则 > 出价规则", "source_path": "knowledge/v1/03-auction-rules.md"},
        )
    ]
    items = citation_items("最后 5 分钟出价会自动顺延 [K1]，越界 [K9] 忽略。", docs)
    assert len(items) == 1
    assert items[0]["code"] == "K1"
    assert items[0]["sourcePath"] == "knowledge/v1/03-auction-rules.md"
    assert "顺延 2 分钟" in items[0]["excerpt"]


@pytest.mark.asyncio
async def test_rerank_compressor_sorts_and_filters_by_threshold(monkeypatch):
    async def fake_rerank(query, documents, *, top_n=None):
        return [
            rerank_mod.RerankHit(index=1, relevance_score=0.91),
            rerank_mod.RerankHit(index=0, relevance_score=0.12),
        ]

    monkeypatch.setattr(rerank_mod, "rerank_with_scores", fake_rerank)
    docs = [
        Document(page_content="低相关干扰片段", metadata={"title": "噪声"}),
        Document(page_content="高相关目标规则", metadata={"title": "目标"}),
    ]
    compressor = rerank_mod.DashScopeRerankCompressor(top_n=3, score_threshold=0.25)
    result = await compressor.acompress_documents(docs, "目标规则")
    assert len(result) == 1
    assert result[0].metadata["title"] == "目标"
    assert result[0].metadata["rerank_score"] == 0.91


def test_save_document_rejects_path_traversal(tmp_path, monkeypatch):
    settings = indexer.get_settings()
    monkeypatch.setattr(settings, "knowledge_dir", str(tmp_path))

    with pytest.raises(AiServiceError):
        indexer.save_document("../escape.md", "# 越权内容")

    saved = indexer.save_document("99-demo-rule.md", "# 演示规则\n\n测试正文")
    assert saved["filename"] == "99-demo-rule.md"
    assert (tmp_path / settings.prompt_version / "99-demo-rule.md").exists()


@pytest.mark.asyncio
async def test_stream_answer_emits_standard_events_and_hitl_interrupt(monkeypatch):
    """验证写操作路径流式吐出 route → step → token → interrupt → done，并支持 Command(resume) 恢复。"""

    async def fake_ensure_ready():
        return "v1-wave2"

    async def fake_run_structured(prompt, schema, variables, *, timeout=None):
        if schema is graph.IntentDecision:
            return (
                graph.IntentDecision(intent="trade_action", reason="卖家请求改价"),
                {"prompt_tokens": 45, "completion_tokens": 12},
            )
        if schema is graph.TradeAction:
            return (
                graph.TradeAction(
                    action="price_change",
                    listing_id=102,
                    target_price="1200.00",
                    reason="卖家申请降价",
                ),
                {"prompt_tokens": 60, "completion_tokens": 20},
            )
        return (
            graph.QueryRewriteResult(standalone_question=variables["question"]),
            {"prompt_tokens": 20, "completion_tokens": 8},
        )

    monkeypatch.setattr(graph, "ensure_ready", fake_ensure_ready)
    monkeypatch.setattr(graph, "run_structured", fake_run_structured)
    monkeypatch.setattr(graph, "_compiled", graph._build().compile(checkpointer=MemorySaver()))

    events: list[tuple[str, dict]] = []
    async for ev, payload in graph.stream_answer(7, "把商品 102 改价到 1200 元", thread_id="t-hitl-1"):
        events.append((ev, payload))

    names = [name for name, _ in events]
    assert "route" in names
    assert "step" in names
    assert "interrupt" in names
    assert names[-1] == "done"

    interrupt_payload = dict(events)["interrupt"]
    assert interrupt_payload["threadId"] == "t-hitl-1"
    assert interrupt_payload["action"] == "price_change"
    assert interrupt_payload["listingId"] == 102
    assert interrupt_payload["targetPrice"] == "1200.00"

    done_payload = dict(events)["done"]
    assert done_payload["status"] == "awaiting_approval"
    assert done_payload["meta"]["promptTokens"] == 105
    assert done_payload["meta"]["completionTokens"] == 32

    resumed = await graph.resume_approval("t-hitl-1", True)
    assert resumed["status"] == "approved"
    assert resumed["threadId"] == "t-hitl-1"


@pytest.mark.asyncio
async def test_multi_turn_triggers_query_rewrite_on_second_turn(monkeypatch):
    """同一 threadId 第二轮追问时必须触发 query_rewrite，把代词补全为完整检索词。"""
    rewrite_calls = 0

    async def fake_ensure_ready():
        return "v1-wave2"

    async def fake_lookup(question: str, version: str):
        return None

    async def fake_remember(question: str, answer: str, cited: list[str], version: str, *, items=None):
        return None

    async def fake_run_structured(prompt, schema, variables, *, timeout=None):
        nonlocal rewrite_calls
        if schema is graph.QueryRewriteResult:
            rewrite_calls += 1
            return (
                graph.QueryRewriteResult(standalone_question="拍卖防狙击最多累计顺延多久？"),
                {"prompt_tokens": 30, "completion_tokens": 12},
            )
        return (
            graph.IntentDecision(intent="rule_qa", reason="规则咨询"),
            {"prompt_tokens": 40, "completion_tokens": 10},
        )

    async def fake_retrieve(query: str, document_type: str | None = None):
        doc = Document(
            page_content="单场拍卖最多累计顺延 30 分钟。",
            metadata={"title": "拍卖规则", "source_path": "knowledge/v1/03-auction-rules.md"},
        )
        return [doc], "v1-wave2"

    class FakeModel:
        async def ainvoke(self, messages):
            return AIMessage(
                content="最多累计顺延 30 分钟 [K1]。",
                usage_metadata={"input_tokens": 100, "output_tokens": 20, "total_tokens": 120},
            )

    monkeypatch.setattr(graph, "ensure_ready", fake_ensure_ready)
    monkeypatch.setattr(graph, "lookup_rule_qa", fake_lookup)
    monkeypatch.setattr(graph, "remember_rule_qa", fake_remember)
    monkeypatch.setattr(graph, "run_structured", fake_run_structured)
    monkeypatch.setattr(graph, "retrieve", fake_retrieve)
    monkeypatch.setattr(graph, "chat_model", lambda: FakeModel())
    monkeypatch.setattr(graph, "_compiled", graph._build().compile(checkpointer=MemorySaver()))

    await graph.answer(1, "拍卖最后五分钟出价会顺延吗？", thread_id="thread-multi-1")
    assert rewrite_calls == 0

    await graph.answer(1, "那最多能延多久？", thread_id="thread-multi-1")
    assert rewrite_calls == 1
