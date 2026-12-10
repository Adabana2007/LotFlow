"""平台助手只读工具。

userId 由闭包注入，不进模型可见的参数 schema，
因此模型只能选择查哪个维度，不能指定查哪个用户。
"""

from __future__ import annotations

from langchain_core.tools import tool

from ai_service.clients import java_api


async def _safe(call) -> str:
    try:
        return await call()
    except Exception as exc:
        # 工具故障不能让整轮对话崩掉，交给模型如实告知。
        return f"查询失败({type(exc).__name__})，请告知用户暂时无法获取该数据。"


def build_tools(user_id: int) -> list:
    @tool
    async def my_listings() -> str:
        """查询当前登录用户自己的商品列表，只读。"""
        return await _safe(lambda: java_api.my_listings(user_id))

    @tool
    async def my_orders() -> str:
        """查询当前登录用户自己的订单，只读。"""
        return await _safe(lambda: java_api.my_orders(user_id))

    @tool
    async def my_wallet() -> str:
        """查询当前登录用户自己的钱包余额，只读。"""
        return await _safe(lambda: java_api.my_wallet(user_id))

    return [my_listings, my_orders, my_wallet]
