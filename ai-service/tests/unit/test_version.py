from __future__ import annotations

from pathlib import Path

from ai_service.rag.version import corpus_version


def test_corpus_version_is_stable(tmp_path: Path):
    first = tmp_path / "01-a.md"
    second = tmp_path / "02-b.md"
    first.write_text("内容 A", encoding="utf-8")
    second.write_text("内容 B", encoding="utf-8")

    version = corpus_version([first, second])
    assert version == corpus_version([first, second])
    assert len(version) == 16


def test_corpus_version_changes_with_content(tmp_path: Path):
    path = tmp_path / "01-a.md"
    path.write_text("内容 A", encoding="utf-8")
    before = corpus_version([path])
    path.write_text("内容 A 改", encoding="utf-8")
    assert corpus_version([path]) != before
