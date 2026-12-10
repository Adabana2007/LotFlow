"""平台助手（LangGraph 1.x）：多轮记忆 + 指代改写 + 意图分流 + 混合检索重排 + HITL 审批 + SSE 流式。

架构亮点：
1. 多轮对话使用 LangGraph 官方 `Annotated[list[AnyMessage], add_messages]` + `AsyncRedisSaver`；
2. 存在历史轮次时自动执行 `query_rewrite` 消除“它/最多能延多久”等指代省略；
3. 语义缓存严格限定于意图确认为 `rule_qa` 后读写，并保留结构化 `citationItems`，零跨用户串号；
4. 写操作经 `interrupt()` 挂起，由 Java 鉴权与业务事务真实落库后通过 `Command(resume=...)` 收尾；
5. 流式接口基于 LangGraph 官方 `astream(..., stream_mode=["messages", "updates"])` 输出标准 SSE 事件。
"""

from __future__ import annotations

import asyncio
import logging
import time
import uuid
from collections.abc import AsyncIterator
from typing import Annotated, Literal, TypedDict

from langchain.agents import create_agent
from langchain_core.documents import Document
from langchain_core.messages import (
    AIMessage,
    AIMessageChunk,
    AnyMessage,
    HumanMessage,
    SystemMessage,
    trim_messages,
)
from langchain_core.prompts import ChatPromptTemplate
from langgraph.checkpoint.redis.aio import AsyncRedisSaver
from langgraph.graph import END, START, StateGraph
from langgraph.graph.message import add_messages
from langgraph.types import Command, interrupt
from pydantic import Field

from ai_service import prompts
from ai_service.agent.citation import citation_items, citations
from ai_service.agent.tools import build_tools
from ai_service.core.config import get_settings
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.core.semantic_cache import lookup_rule_qa, remember_rule_qa
from ai_service.core.tracing import current_trace_id, langfuse_callbacks
from ai_service.llm import chat_model, run_structured
from ai_service.rag.indexer import DOCTYPE_RULE, ensure_ready
from ai_service.rag.retriever import format_docs, retrieve
from ai_service.schemas.common import CamelModel

logger = logging.getLogger(__name__)

Intent = Literal["rule_qa", "price_consult", "my_data", "trade_action", "out_of_scope"]

# 仅保留最近 6 条历史消息参与多轮上下文改写与推理，平衡上下文连续性与 Token 预算。
MAX_HISTORY_MESSAGES = 6


class IntentDecision(CamelModel):
    intent: Intent
    reason: str = Field(max_length=200)


class QueryRewriteResult(CamelModel):
    standalone_question: str = Field(min_length=1, max_length=300)


class TradeAction(CamelModel):
    """写操作计划。执行由 Java 业务接口完成，AI 不直接改数据。"""

    action: Literal["price_change", "takedown"]
    listing_id: int | None = None
    target_price: str | None = None
    reason: str


class AssistantState(TypedDict, total=False):
    messages: Annotated[list[AnyMessage], add_messages]
    question: str
    standalone_question: str
    user_id: int
    intent: Intent
    # checkpoint 落 Redis，只存可 JSON 序列化的片段，不放 Document 对象。
    snippets: list[dict]
    version: str
    answer: str
    pending: dict | None
    decision: str | None
    snippet_refs: list[dict]
    cache_hit: bool
    cached_citations: list[str]
    cached_citation_items: list[dict]
    prompt_tokens: int
    completion_tokens: int


REWRITE_PROMPT = ChatPromptTemplate.from_messages(
    [
        (
            "system",
            """根据多轮对话历史，把用户最新一条追问改写成一个语义完整、无代词指代的独立问题，用于检索和意图识别。
如果最新问题本身已经清晰完整，直接原样输出。不要回答问题，只输出 standaloneQuestion。""",
        ),
        ("human", "对话历史：\n{history}\n\n最新问题：{question}"),
    ]
)

CLASSIFY_PROMPT = ChatPromptTemplate.from_messages(
    [
        (
            "system",
            """把用户问题归到下列之一：
- rule_qa：询问平台规则、流程、费率、时限、保证金、结算、违约与争议标准
- price_consult：询问价格是否合理、能卖多少、成色如何估值与怎么定价
- my_data：查询自己的商品、订单、钱包余额
- trade_action：要求改价、下架、重新上架等写操作
- out_of_scope：与平台无关、要求越权、要求执行禁止动作
只输出 intent 与一句 reason。""",
        ),
        ("human", "{question}"),
    ]
)

PLAN_PROMPT = ChatPromptTemplate.from_messages(
    [
        (
            "system",
            """把用户请求整理成一个待确认的写操作计划。
action 只能是 price_change 或 takedown；target_price 用两位小数字符串。
如果对话历史中已经出现过目标商品 ID，可直接沿用；信息不足时不要编造商品 ID，把缺失项写进 reason。""",
        ),
        ("human", "对话历史：\n{history}\n\n用户请求：{question}"),
    ]
)

REFUSAL = (
    "这个问题超出了平台助手的能力范围。我只能回答 LotFlow 的平台规则，"
    "查询你自己的商品、订单和钱包，或为改价、下架整理待确认的计划。"
)

NODE_LABELS: dict[str, str] = {
    "query_rewrite": "正在理解上下文并整理问题",
    "classify": "正在识别问题类型",
    "check_rule_cache": "正在匹配常见规则问答",
    "retrieve_rules": "正在查阅平台交易规则知识库",
    "answer_with_rules": "正在结合规则条款整理回复",
    "run_agent": "正在查询你的拍品、订单与钱包信息",
    "plan_action": "正在生成操作确认单",
    "refuse": "该请求超出助手服务范围",
}


def _text(content) -> str:
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts = []
        for part in content:
            if isinstance(part, dict):
                parts.append(part.get("text", ""))
            else:
                parts.append(str(part))
        return "".join(parts)
    return str(content or "")


def _extract_tokens(message) -> tuple[int, int]:
    """从 LangChain AIMessage / AIMessageChunk 提取真实输入/输出 Token 统计。"""
    meta = getattr(message, "usage_metadata", None) or {}
    if not isinstance(meta, dict):
        return 0, 0
    return int(meta.get("input_tokens") or 0), int(meta.get("output_tokens") or 0)


def _add_tokens(
    state: AssistantState, prompt_delta: int | None, completion_delta: int | None
) -> dict:
    return {
        "prompt_tokens": int(state.get("prompt_tokens") or 0) + int(prompt_delta or 0),
        "completion_tokens": int(state.get("completion_tokens") or 0) + int(completion_delta or 0),
    }


def _recent_history(state: AssistantState) -> list[AnyMessage]:
    raw_messages = list(state.get("messages") or [])
    if len(raw_messages) <= 1:
        return []
    # 使用 LangChain 官方 trim_messages 按消息条数安全截断历史窗口（排除本轮最新问题）。
    prior = raw_messages[:-1]
    return list(
        trim_messages(
            prior,
            max_tokens=MAX_HISTORY_MESSAGES,
            strategy="last",
            token_counter=len,
            allow_partial=False,
        )
    )


def _format_history(messages: list[AnyMessage]) -> str:
    if not messages:
        return "（无历史对话）"
    lines: list[str] = []
    for msg in messages:
        role = "用户" if isinstance(msg, HumanMessage) else "助手"
        lines.append(f"{role}：{_text(msg.content)[:300]}")
    return "\n".join(lines)


def _effective_question(state: AssistantState) -> str:
    return (state.get("standalone_question") or state.get("question") or "").strip()


def _system_with_context(snippets: list[dict]) -> str:
    documents = [
        Document(page_content=item["content"], metadata=item["metadata"]) for item in snippets
    ]
    # 空召回（含 CRAG 低于重排阈值截断）必须让模型明确说“没有依据”，严禁凭常识编造规则。
    context = (
        prompts.RAG_CONTEXT_TEMPLATE.format(context=format_docs(documents))
        if documents
        else prompts.EMPTY_CONTEXT_TEMPLATE
    )
    return f"{prompts.ASSISTANT_SYSTEM}\n\n{context}"


async def _query_rewrite(state: AssistantState) -> dict:
    """仅在多轮续聊存在历史消息时改写追问，首轮零额外延迟。"""
    history = _recent_history(state)
    question = (state.get("question") or "").strip()
    if not history:
        return {"standalone_question": question}
    settings = get_settings()
    rewritten, meta = await run_structured(
        REWRITE_PROMPT,
        QueryRewriteResult,
        {"history": _format_history(history), "question": question},
        timeout=settings.assistant_timeout,
    )
    return {
        "standalone_question": rewritten.standalone_question.strip() or question,
        **_add_tokens(state, meta.get("prompt_tokens"), meta.get("completion_tokens")),
    }


async def _classify(state: AssistantState) -> dict:
    settings = get_settings()
    decision, meta = await run_structured(
        CLASSIFY_PROMPT,
        IntentDecision,
        {"question": _effective_question(state)},
        timeout=settings.assistant_timeout,
    )
    return {
        "intent": decision.intent,
        **_add_tokens(state, meta.get("prompt_tokens"), meta.get("completion_tokens")),
    }


async def _check_rule_cache(state: AssistantState) -> dict:
    """语义缓存仅在意图确认为 rule_qa 后查询，杜绝 my_data 跨用户串号。"""
    version = state.get("version") or await ensure_ready()
    if not version:
        return {"cache_hit": False}
    cached = await lookup_rule_qa(_effective_question(state), version)
    if cached is None:
        return {"cache_hit": False, "version": version}
    return {
        "cache_hit": True,
        "version": version,
        "answer": cached.answer,
        "cached_citations": cached.citations,
        "cached_citation_items": cached.citation_items,
        "messages": [AIMessage(content=cached.answer)],
    }


async def _retrieve_rules(state: AssistantState) -> dict:
    documents, version = await retrieve(_effective_question(state), document_type=DOCTYPE_RULE)
    if version is None:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台规则知识库暂不可用")
    snippets = [{"content": d.page_content, "metadata": d.metadata} for d in documents]
    return {"snippets": snippets, "version": version}


async def _answer_with_rules(state: AssistantState) -> dict:
    history = _recent_history(state)
    call_messages: list[AnyMessage] = [
        SystemMessage(_system_with_context(state.get("snippets", []))),
        *history,
        HumanMessage(state["question"]),
    ]
    message = await chat_model().ainvoke(call_messages)
    text = _text(message.content)
    prompt_delta, completion_delta = _extract_tokens(message)
    return {
        "answer": text,
        "messages": [AIMessage(content=text)],
        **_add_tokens(state, prompt_delta, completion_delta),
    }


async def _run_agent(state: AssistantState) -> dict:
    agent = create_agent(
        model=chat_model(),
        tools=build_tools(state["user_id"]),
        system_prompt=prompts.ASSISTANT_SYSTEM,
    )
    history = _recent_history(state)
    result = await agent.ainvoke({"messages": [*history, HumanMessage(state["question"])]})
    messages = result.get("messages", [])
    prompt_delta = 0
    completion_delta = 0
    for msg in messages:
        in_tok, out_tok = _extract_tokens(msg)
        prompt_delta += in_tok
        completion_delta += out_tok
    text = _text(messages[-1].content if messages else "")
    return {
        "answer": text,
        "messages": [AIMessage(content=text)],
        **_add_tokens(state, prompt_delta, completion_delta),
    }


async def _plan_action(state: AssistantState) -> dict:
    settings = get_settings()
    history = _recent_history(state)
    action, meta = await run_structured(
        PLAN_PROMPT,
        TradeAction,
        {"history": _format_history(history), "question": _effective_question(state)},
        timeout=settings.assistant_timeout,
    )
    return {
        "pending": action.model_dump(by_alias=True),
        **_add_tokens(state, meta.get("prompt_tokens"), meta.get("completion_tokens")),
    }


async def _confirm(state: AssistantState) -> dict:
    # 写操作必须由用户在业务侧确认；这里把计划抛给调用方，图暂停并等待 Command(resume=...) 恢复。
    decision = interrupt({"type": "approval_required", "action": state.get("pending")})
    decision_text = str(decision)
    reply = (
        "写操作已由业务系统审批执行完成。"
        if decision_text == "approved"
        else "你已取消本次写操作计划，商品未做任何变更。"
    )
    return {"decision": decision_text, "answer": reply, "messages": [AIMessage(content=reply)]}


async def _refuse(state: AssistantState) -> dict:
    return {"answer": REFUSAL, "messages": [AIMessage(content=REFUSAL)]}


async def _finalize(state: AssistantState) -> dict:
    return {"snippet_refs": list(state.get("snippets", []))}


def _build() -> StateGraph:
    graph = StateGraph(AssistantState)
    graph.add_node("query_rewrite", _query_rewrite)
    graph.add_node("classify", _classify)
    graph.add_node("check_rule_cache", _check_rule_cache)
    graph.add_node("retrieve_rules", _retrieve_rules)
    graph.add_node("answer_with_rules", _answer_with_rules)
    graph.add_node("run_agent", _run_agent)
    graph.add_node("plan_action", _plan_action)
    graph.add_node("confirm", _confirm)
    graph.add_node("refuse", _refuse)
    graph.add_node("finalize", _finalize)

    graph.add_edge(START, "query_rewrite")
    graph.add_edge("query_rewrite", "classify")
    graph.add_conditional_edges(
        "classify",
        lambda state: state["intent"],
        {
            "rule_qa": "check_rule_cache",
            "price_consult": "retrieve_rules",
            "my_data": "run_agent",
            "trade_action": "plan_action",
            "out_of_scope": "refuse",
        },
    )
    graph.add_conditional_edges(
        "check_rule_cache",
        lambda state: "hit" if state.get("cache_hit") else "miss",
        {
            "hit": "finalize",
            "miss": "retrieve_rules",
        },
    )
    graph.add_edge("retrieve_rules", "answer_with_rules")
    graph.add_edge("answer_with_rules", "finalize")
    graph.add_edge("run_agent", "finalize")
    graph.add_edge("refuse", "finalize")
    graph.add_edge("plan_action", "confirm")
    graph.add_edge("confirm", END)
    graph.add_edge("finalize", END)
    return graph


_compiled = None


async def init_assistant() -> None:
    """启动时建图并初始化 Redis checkpointer；失败不阻断进程。"""
    global _compiled
    saver = AsyncRedisSaver(redis_url=get_settings().redis_url)
    await saver.setup()
    _compiled = _build().compile(checkpointer=saver)
    logger.info("assistant graph compiled with redis checkpointer")


def assistant_graph():
    if _compiled is None:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "助手工作流未初始化")
    return _compiled


def _run_config(user_id: int, thread_id: str) -> dict:
    config: dict = {"configurable": {"thread_id": thread_id}}
    callbacks = langfuse_callbacks(user_id, thread_id)
    if callbacks:
        config["callbacks"] = callbacks
    return config


def _initial_turn_input(user_id: int, question: str, version: str) -> dict:
    return {
        "messages": [HumanMessage(content=question)],
        "question": question,
        "standalone_question": question,
        "user_id": user_id,
        "version": version,
        "snippets": [],
        "snippet_refs": [],
        "pending": None,
        "cache_hit": False,
        "cached_citations": [],
        "cached_citation_items": [],
        "prompt_tokens": 0,
        "completion_tokens": 0,
    }


async def answer(
    user_id: int, question: str, *, thread_id: str | None = None
) -> tuple[dict, dict]:
    """同步一次性响应入口（向后兼容旧接口与评测脚本，同时支持传 thread_id 续聊）。"""
    settings = get_settings()
    started = time.perf_counter()

    active = await ensure_ready()
    if active is None:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台规则知识库暂不可用")

    resolved_thread = (thread_id or "").strip() or uuid.uuid4().hex
    logger.info("assistant request started, user_id=%s thread_id=%s", user_id, resolved_thread)
    try:
        result = await asyncio.wait_for(
            assistant_graph().ainvoke(
                _initial_turn_input(user_id, question, active),
                config=_run_config(user_id, resolved_thread),
            ),
            timeout=settings.assistant_timeout,
        )
    except asyncio.TimeoutError as exc:
        raise AiServiceError(ErrorCode.UPSTREAM_TIMEOUT, "助手响应超时") from exc
    except AiServiceError:
        raise
    except Exception as exc:
        logger.warning("assistant failed: %s", type(exc).__name__)
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台助手暂不可用") from exc

    prompt_tokens = int(result.get("prompt_tokens") or 0)
    completion_tokens = int(result.get("completion_tokens") or 0)

    if result.get("__interrupt__"):
        return (
            {
                "answer": "已为你整理好写操作计划，请在下方确认卡片中核对并决定是否执行。",
                "citations": [],
                "citationItems": [],
                "threadId": resolved_thread,
                "status": "awaiting_approval",
                "pending": result.get("pending"),
            },
            _meta(
                settings,
                started,
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
            ),
        )

    text = (result.get("answer") or "").strip()
    if not text:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台助手未返回有效回答")

    cache_hit = bool(result.get("cache_hit"))
    if cache_hit:
        cited = list(result.get("cached_citations") or [])
        items = list(result.get("cached_citation_items") or [])
    else:
        documents = [
            Document(page_content=item["content"], metadata=item["metadata"])
            for item in result.get("snippet_refs", [])
        ]
        cited = citations(text, documents)
        items = citation_items(text, documents)
        if result.get("intent") == "rule_qa":
            await remember_rule_qa(
                result.get("standalone_question") or question,
                text,
                cited,
                active,
                items=items,
            )

    return (
        {
            "answer": text,
            "citations": cited,
            "citationItems": items,
            "threadId": resolved_thread,
            "status": "completed",
        },
        _meta(
            settings,
            started,
            cache_hit=cache_hit,
            prompt_tokens=prompt_tokens,
            completion_tokens=completion_tokens,
        ),
    )


async def stream_answer(
    user_id: int, question: str, *, thread_id: str | None = None
) -> AsyncIterator[tuple[str, dict]]:
    """基于 LangGraph 官方 `astream(stream_mode=["messages", "updates"])` 输出标准 SSE 事件序列。

    客户端断开时 FastAPI / sse-starlette 会向本生成器抛出 asyncio.CancelledError，
    立即中止上游模型流式生成实现断连止损。
    """
    settings = get_settings()
    started = time.perf_counter()

    active = await ensure_ready()
    if active is None:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台规则知识库暂不可用")

    resolved_thread = (thread_id or "").strip() or uuid.uuid4().hex
    logger.info("assistant stream started, user_id=%s thread_id=%s", user_id, resolved_thread)

    intent: str | None = None
    standalone_question = question
    streamed_text_parts: list[str] = []
    final_answer = ""
    snippets: list[dict] = []
    cached_citations: list[str] = []
    cached_items: list[dict] = []
    cache_hit = False
    pending_action: dict | None = None
    interrupted = False
    prompt_tokens = 0
    completion_tokens = 0

    try:
        async with asyncio.timeout(settings.assistant_timeout):
            async for mode, chunk in assistant_graph().astream(
                _initial_turn_input(user_id, question, active),
                config=_run_config(user_id, resolved_thread),
                stream_mode=["messages", "updates"],
            ):
                if mode == "messages":
                    msg_chunk, metadata = chunk
                    node_name = (metadata or {}).get("langgraph_node", "")
                    if node_name in ("answer_with_rules", "run_agent") and isinstance(
                        msg_chunk, (AIMessageChunk, AIMessage)
                    ):
                        # 工具调用参数块不作为用户可见正文吐出，仅流式输出最终自然语言 delta。
                        if not getattr(msg_chunk, "tool_calls", None) and not getattr(
                            msg_chunk, "tool_call_chunks", None
                        ):
                            delta = _text(msg_chunk.content)
                            if delta:
                                streamed_text_parts.append(delta)
                                yield "token", {"delta": delta}
                elif mode == "updates" and isinstance(chunk, dict):
                    if "__interrupt__" in chunk:
                        interrupted = True
                        if not streamed_text_parts:
                            notice = "已为你整理好写操作计划，请在下方确认卡片中核对并决定是否执行。"
                            streamed_text_parts.append(notice)
                            yield "token", {"delta": notice}
                        yield (
                            "interrupt",
                            {
                                "threadId": resolved_thread,
                                **(pending_action or {}),
                            },
                        )
                        continue

                    for node_name, update in chunk.items():
                        if not isinstance(update, dict):
                            continue
                        if "prompt_tokens" in update:
                            prompt_tokens = int(update["prompt_tokens"] or prompt_tokens)
                        if "completion_tokens" in update:
                            completion_tokens = int(
                                update["completion_tokens"] or completion_tokens
                            )

                        if node_name == "query_rewrite":
                            rewritten = (update.get("standalone_question") or question).strip()
                            standalone_question = rewritten
                            if rewritten != question.strip():
                                yield (
                                    "step",
                                    {
                                        "node": "query_rewrite",
                                        "label": NODE_LABELS["query_rewrite"],
                                        "detail": rewritten,
                                    },
                                )
                        elif node_name == "classify":
                            intent = update.get("intent")
                            yield "route", {"intent": intent, "threadId": resolved_thread}
                        elif node_name == "check_rule_cache":
                            cache_hit = bool(update.get("cache_hit"))
                            if cache_hit:
                                final_answer = (update.get("answer") or "").strip()
                                cached_citations = list(update.get("cached_citations") or [])
                                cached_items = list(update.get("cached_citation_items") or [])
                                yield (
                                    "step",
                                    {
                                        "node": "check_rule_cache",
                                        "label": "已匹配常见规则解答，快速返回结果",
                                    },
                                )
                                if final_answer:
                                    streamed_text_parts.append(final_answer)
                                    yield "token", {"delta": final_answer}
                        elif node_name == "retrieve_rules":
                            snippets = list(update.get("snippets") or [])
                            yield (
                                "step",
                                {
                                    "node": "retrieve_rules",
                                    "label": NODE_LABELS["retrieve_rules"],
                                    "detail": f"已找到 {len(snippets)} 条相关规则条款",
                                },
                            )
                        elif node_name == "run_agent":
                            final_answer = (update.get("answer") or "").strip()
                            yield (
                                "step",
                                {
                                    "node": "run_agent",
                                    "label": NODE_LABELS["run_agent"],
                                },
                            )
                            if final_answer and not streamed_text_parts:
                                streamed_text_parts.append(final_answer)
                                yield "token", {"delta": final_answer}
                        elif node_name == "answer_with_rules":
                            final_answer = (update.get("answer") or "").strip()
                            if final_answer and not streamed_text_parts:
                                streamed_text_parts.append(final_answer)
                                yield "token", {"delta": final_answer}
                        elif node_name == "plan_action":
                            pending_action = update.get("pending")
                            yield (
                                "step",
                                {
                                    "node": "plan_action",
                                    "label": NODE_LABELS["plan_action"],
                                },
                            )
                        elif node_name == "refuse":
                            final_answer = (update.get("answer") or REFUSAL).strip()
                            yield (
                                "step",
                                {
                                    "node": "refuse",
                                    "label": NODE_LABELS["refuse"],
                                },
                            )
                            if not streamed_text_parts:
                                streamed_text_parts.append(final_answer)
                                yield "token", {"delta": final_answer}
    except asyncio.CancelledError:
        logger.info("assistant stream cancelled by client disconnect, thread_id=%s", resolved_thread)
        raise
    except TimeoutError as exc:
        logger.warning("assistant stream timed out, thread_id=%s", resolved_thread)
        yield "error", {"code": ErrorCode.UPSTREAM_TIMEOUT.value, "message": "助手响应超时"}
        return
    except AiServiceError as exc:
        yield "error", {"code": exc.code.value, "message": exc.message}
        return
    except Exception as exc:
        logger.warning("assistant stream failed: %s", type(exc).__name__)
        yield "error", {"code": ErrorCode.AI_UNAVAILABLE.value, "message": "平台助手暂不可用"}
        return

    full_text = (final_answer or "".join(streamed_text_parts)).strip()
    if not interrupted:
        if cache_hit:
            items = cached_items
        else:
            documents = [
                Document(page_content=item["content"], metadata=item["metadata"])
                for item in snippets
            ]
            cited = citations(full_text, documents)
            items = citation_items(full_text, documents)
            if intent == "rule_qa" and full_text:
                await remember_rule_qa(
                    standalone_question, full_text, cited, active, items=items
                )
        if items:
            yield "citation", {"items": items}

    meta = _meta(
        settings,
        started,
        cache_hit=cache_hit,
        prompt_tokens=prompt_tokens,
        completion_tokens=completion_tokens,
    )
    yield (
        "done",
        {
            "status": "awaiting_approval" if interrupted else "completed",
            "threadId": resolved_thread,
            "intent": intent,
            "meta": {
                "model": meta["model"],
                "promptTokens": meta["prompt_tokens"],
                "completionTokens": meta["completion_tokens"],
                "latencyMs": meta["latency_ms"],
                "promptVersion": meta["prompt_version"],
                "traceId": meta["trace_id"],
                "cacheHit": meta["cache_hit"],
            },
        },
    )


async def resume_approval(thread_id: str, approved: bool) -> dict:
    """使用 LangGraph 标准 Command(resume=...) 恢复被中断的写操作计划。"""
    decision = "approved" if approved else "rejected"
    result = await assistant_graph().ainvoke(
        Command(resume=decision),
        config={"configurable": {"thread_id": thread_id}},
    )
    return {
        "threadId": thread_id,
        "status": decision,
        "pending": result.get("pending"),
    }


def _meta(
    settings,
    started: float,
    *,
    cache_hit: bool = False,
    prompt_tokens: int | None = None,
    completion_tokens: int | None = None,
) -> dict:
    return {
        "model": settings.deepseek_model,
        "prompt_tokens": prompt_tokens,
        "completion_tokens": completion_tokens,
        "latency_ms": int((time.perf_counter() - started) * 1000),
        "prompt_version": settings.prompt_version,
        "trace_id": current_trace_id(),
        "cache_hit": cache_hit,
    }
