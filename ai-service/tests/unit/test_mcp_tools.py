from __future__ import annotations

import pytest

from ai_service.mcp_server import server


async def test_mcp_registers_four_tools():
    tools = await server.mcp.list_tools()
    assert {tool.name for tool in tools} == {
        "get_platform_rule",
        "list_my_orders",
        "get_wallet",
        "list_my_listings",
    }


def test_user_id_required(monkeypatch):
    monkeypatch.delenv("LOTFLOW_USER_ID", raising=False)
    with pytest.raises(RuntimeError):
        server.current_user_id()


def test_user_id_from_env(monkeypatch):
    monkeypatch.setenv("LOTFLOW_USER_ID", "42")
    assert server.current_user_id() == 42


def test_user_id_rejects_non_numeric(monkeypatch):
    monkeypatch.setenv("LOTFLOW_USER_ID", "1 OR 1=1")
    with pytest.raises(RuntimeError):
        server.current_user_id()
