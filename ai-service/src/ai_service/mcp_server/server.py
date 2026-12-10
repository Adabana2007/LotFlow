"""LotFlow MCP Server：把平台能力暴露给外部 AI 客户端（基于 Anthropic 官方 mcp SDK）。

身份不通过工具参数传递：模型只能决定查哪个维度，不能决定查哪个用户。
连接方在启动配置里绑定 LOTFLOW_USER_ID，越权查询在工具内部就被阻断。
"""

from __future__ import annotations

import os

from mcp.server.mcpserver import MCPServer

from ai_service.clients import java_api
from ai_service.rag.indexer import DOCTYPE_RULE
from ai_service.rag.retriever import format_docs, retrieve

mcp = MCPServer("lotflow")


def current_user_id() -> int:
    raw = os.getenv("LOTFLOW_USER_ID", "").strip()
    if not raw.isdigit():
        # 没有绑定用户时直接失败：任何"查所有用户"的兜底路径都是越权。
        raise RuntimeError("LOTFLOW_USER_ID 未配置，MCP 连接必须先绑定一个用户")
    return int(raw)


@mcp.tool()
async def get_platform_rule(keyword: str) -> str:
    """按关键词查询 LotFlow 平台规则条款，返回带 [K] 编号的原文片段。"""
    documents, _ = await retrieve(keyword, k=4, document_type=DOCTYPE_RULE)
    if not documents:
        return "未检索到相关条款。请告知用户平台规则中没有足够依据，不要凭常识补充。"
    return format_docs(documents)


@mcp.tool()
async def list_my_orders() -> str:
    """查询当前绑定用户自己的订单列表，只读。"""
    return await java_api.my_orders(current_user_id())


@mcp.tool()
async def get_wallet() -> str:
    """查询当前绑定用户自己的钱包余额，只读。"""
    return await java_api.my_wallet(current_user_id())


@mcp.tool()
async def list_my_listings() -> str:
    """查询当前绑定用户自己的商品列表，只读。"""
    return await java_api.my_listings(current_user_id())


if __name__ == "__main__":
    # 默认 stdio，供 Claude Desktop / Cursor 本地连接；远程用 streamable-http transport。
    mcp.run()
