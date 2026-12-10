from __future__ import annotations

from langchain_core.documents import Document

from ai_service.agent.citation import citations, referenced_numbers


def _doc(title: str, path: str) -> Document:
    return Document(page_content="规则正文", metadata={"title": title, "source_path": path})


def test_referenced_numbers_dedup_and_order():
    assert referenced_numbers("看 [K2] 和 [K1]，再看 [K2]") == [2, 1]


def test_citations_skip_out_of_range():
    docs = [_doc("保证金规则", "knowledge/v1/04-deposit-wallet.md")]
    result = citations("依据 [K1]，另见 [K9]", docs)
    assert result == ["[K1] 保证金规则 · knowledge/v1/04-deposit-wallet.md"]


def test_citations_empty_when_no_marker():
    assert citations("没有引用", [_doc("A", "a.md")]) == []


def test_citations_ignore_huge_number():
    docs = [_doc("A", "a.md")]
    assert citations("[K1234]", docs) == []
