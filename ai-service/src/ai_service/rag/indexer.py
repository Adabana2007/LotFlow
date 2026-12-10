"""平台规则语料加载、动态文档管理与 Milvus 3 原生混合索引（Dense + BM25）构建。"""

from __future__ import annotations

import logging
import re
from dataclasses import dataclass
from datetime import UTC, datetime
from functools import lru_cache
from pathlib import Path

from langchain_core.documents import Document
from langchain_text_splitters import MarkdownHeaderTextSplitter, RecursiveCharacterTextSplitter

from ai_service.core.config import get_settings
from ai_service.core.errors import AiServiceError, ErrorCode
from ai_service.llm import embedding_model
from ai_service.rag.version import corpus_version, version_store

logger = logging.getLogger(__name__)

AUDIENCE_PUBLIC = "PUBLIC"
DOCTYPE_RULE = "PLATFORM_RULE"
DOCTYPE_CONTRABAND = "CONTRABAND"

SAFE_FILENAME_PATTERN = re.compile(r"^[a-zA-Z0-9][a-zA-Z0-9._-]{0,80}\.md$")


@dataclass(frozen=True)
class Corpus:
    version: str
    documents: list[Document]


def _knowledge_sources() -> list[tuple[Path, str]]:
    """语料来源与文档类型。规则库用于问答，违禁品库用于审核，检索时按类型隔离。"""
    base = Path(get_settings().knowledge_dir)
    return [
        (base / get_settings().prompt_version, DOCTYPE_RULE),
        (base / "contraband", DOCTYPE_CONTRABAND),
    ]


def list_documents() -> list[dict]:
    """列出知识库全部 Markdown 文档元数据，供运营后台展示与审计。"""
    items: list[dict] = []
    for directory, doc_type in _knowledge_sources():
        if not directory.exists():
            continue
        for path in sorted(directory.glob("*.md")):
            stat = path.stat()
            first_line = ""
            with path.open("r", encoding="utf-8") as handle:
                for line in handle:
                    stripped = line.strip()
                    if stripped:
                        first_line = stripped.lstrip("#").strip()
                        break
            items.append(
                {
                    "filename": path.name,
                    "sourcePath": f"knowledge/{directory.name}/{path.name}",
                    "documentType": doc_type,
                    "title": first_line or path.stem,
                    "sizeBytes": stat.st_size,
                    "updatedAt": datetime.fromtimestamp(stat.st_mtime, tz=UTC).isoformat(),
                }
            )
    return items


def save_document(filename: str, content: str, document_type: str = DOCTYPE_RULE) -> dict:
    """安全写入运营后台上传的 Markdown 知识库文档，严格校验文件名防路径穿越。"""
    clean_name = (filename or "").strip()
    if not SAFE_FILENAME_PATTERN.match(clean_name):
        raise AiServiceError(
            ErrorCode.VALIDATION_FAILED,
            "文件名不合法：仅允许字母、数字、点、短横线、下划线且必须以 .md 结尾",
        )
    text = (content or "").strip()
    if not text or len(text) > 50_000:
        raise AiServiceError(ErrorCode.VALIDATION_FAILED, "文档内容不能为空且不超过 50000 字符")

    base = Path(get_settings().knowledge_dir).resolve()
    sub_dir = "contraband" if document_type == DOCTYPE_CONTRABAND else get_settings().prompt_version
    target_dir = (base / sub_dir).resolve()
    target_dir.mkdir(parents=True, exist_ok=True)
    target_path = (target_dir / clean_name).resolve()
    if target_path.parent != target_dir:
        raise AiServiceError(ErrorCode.VALIDATION_FAILED, "非法的文档路径")

    target_path.write_text(text + "\n", encoding="utf-8")
    return {
        "filename": clean_name,
        "sourcePath": f"knowledge/{sub_dir}/{clean_name}",
        "documentType": DOCTYPE_CONTRABAND if document_type == DOCTYPE_CONTRABAND else DOCTYPE_RULE,
        "sizeBytes": target_path.stat().st_size,
    }


def load_corpus() -> Corpus:
    sources = [
        (directory, doc_type)
        for directory, doc_type in _knowledge_sources()
        if directory.exists()
    ]
    files = [path for directory, _ in sources for path in sorted(directory.glob("*.md"))]
    if not files:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台规则语料为空")

    # 版本由全部语料共同决定：任意一个文件变化都必须重建，否则会出现新旧规则混读。
    version = corpus_version(files)
    header_splitter = MarkdownHeaderTextSplitter(
        headers_to_split_on=[("#", "doc_title"), ("##", "section"), ("###", "subsection")],
        strip_headers=False,
    )
    size = get_settings().rag_chunk_size
    text_splitter = RecursiveCharacterTextSplitter(
        chunk_size=size,
        chunk_overlap=get_settings().rag_chunk_overlap,
        separators=["\n\n", "\n", "。", "；", "，", " "],
        keep_separator=True,
    )

    documents: list[Document] = []
    for directory, doc_type in sources:
        for path in sorted(directory.glob("*.md")):
            text = path.read_text(encoding="utf-8").strip()
            if not text:
                continue
            sections = header_splitter.split_text(text)
            fallback_title = path.stem
            for section_index, section in enumerate(sections):
                for chunk_index, chunk in enumerate(text_splitter.split_documents([section])):
                    content = (chunk.page_content or "").strip()
                    if not content:
                        continue
                    doc_title = chunk.metadata.get("doc_title") or fallback_title
                    section_title = chunk.metadata.get("section") or doc_title
                    subsection = chunk.metadata.get("subsection")
                    # Contextual Prefix：在正文前注入完整标题路径，增强跨小节指代的语义与 BM25 命中率。
                    path_parts = [doc_title]
                    if section_title and section_title != doc_title:
                        path_parts.append(section_title)
                    if subsection:
                        path_parts.append(subsection)
                    section_path = " > ".join(path_parts)
                    documents.append(
                        Document(
                            id=f"{directory.name}:{path.stem}:{version}:{section_index}:{chunk_index}",
                            page_content=f"【{section_path}】\n{content}",
                            metadata={
                                "source_path": f"knowledge/{directory.name}/{path.name}",
                                "title": section_path,
                                "corpus_version": version,
                                "audience": AUDIENCE_PUBLIC,
                                "document_type": doc_type,
                                "chunk_index": chunk_index,
                            },
                        )
                    )

    if not documents:
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台规则语料没有可索引片段")
    return Corpus(version=version, documents=documents)


_hybrid_enabled: bool = True


def is_hybrid_enabled() -> bool:
    return _hybrid_enabled


@lru_cache
def vector_store():
    """构建 Milvus 3 官方混合检索向量库（Dense 语义向量 + 内置中文 BM25 全文检索）。"""
    global _hybrid_enabled
    settings = get_settings()
    from langchain_milvus import Milvus

    try:
        from langchain_milvus import BM25BuiltInFunction

        bm25_fn = BM25BuiltInFunction(
            input_field_names="text",
            output_field_names="sparse",
            enable_match=True,
            analyzer_params={"type": "chinese"},
        )
        store = Milvus(
            embedding_function=embedding_model(),
            builtin_function=bm25_fn,
            vector_field=["dense", "sparse"],
            index_params=[
                {"index_type": "AUTOINDEX", "metric_type": "COSINE"},
                {"index_type": "SPARSE_INVERTED_INDEX", "metric_type": "BM25"},
            ],
            collection_name=settings.policy_collection,
            connection_args={"uri": settings.milvus_uri},
            auto_id=True,
            drop_old=False,
        )
        _hybrid_enabled = True
        return store
    except Exception as exc:
        logger.warning(
            "milvus native BM25 init fallback to dense-only: %s", type(exc).__name__
        )
        _hybrid_enabled = False
        return Milvus(
            embedding_function=embedding_model(),
            collection_name=settings.policy_collection,
            connection_args={"uri": settings.milvus_uri},
            auto_id=True,
            drop_old=False,
        )


@dataclass
class IndexStatus:
    ready: bool
    active_version: str | None
    last_error: str | None = None
    chunks: int = 0


_status = IndexStatus(ready=False, active_version=None)


def status() -> IndexStatus:
    return _status


def _set_status(
    ready: bool, version: str | None, error: str | None = None, chunks: int = 0
) -> None:
    global _status
    _status = IndexStatus(ready=ready, active_version=version, last_error=error, chunks=chunks)


async def rebuild(force: bool = False) -> IndexStatus:
    """幂等蓝绿重建。相同语料版本且非 forced 时直接返回。"""
    store = version_store()
    corpus = load_corpus()
    active = await store.active()
    if not force and active == corpus.version:
        _set_status(True, active, chunks=len(corpus.documents))
        return _status

    token = await store.acquire()
    if token is None:
        logger.info("other instance is rebuilding knowledge index")
        return _status
    try:
        # 再判断一次，避免两个实例先后拿到锁时重复写入。
        active = await store.active()
        if not force and active == corpus.version:
            _set_status(True, active, chunks=len(corpus.documents))
            return _status

        store_client = vector_store()
        # 同一版本重跑重建时先清空该版本，否则 auto_id 会追加出重复 chunk。
        try:
            await store_client.adelete(expr=f'corpus_version == "{corpus.version}"')
        except Exception as exc:
            # 首次建集合时 collection 尚未创建，清空旧同版本可安全跳过。
            logger.debug("skip clearing existing version chunks: %s", type(exc).__name__)
        await store_client.aadd_documents(corpus.documents)
        # 先写新版本再发布，检索方在切换前始终读旧版本。
        await store.publish(corpus.version)
        _set_status(True, corpus.version, chunks=len(corpus.documents))
        await _cleanup_old(store_client, corpus.version)
        logger.info(
            "knowledge index rebuilt, version=%s chunks=%s hybrid=%s",
            corpus.version,
            len(corpus.documents),
            _hybrid_enabled,
        )
        return _status
    except AiServiceError:
        raise
    except Exception as exc:
        _set_status(False, None, error=f"{type(exc).__name__}: {exc}"[:300])
        logger.warning("knowledge index rebuild failed: %s", type(exc).__name__)
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "平台规则知识库重建失败") from exc
    finally:
        await store.release(token)


async def _cleanup_old(store_client, active_version: str) -> None:
    """旧版本清理失败不影响检索正确性，留待下次重建继续清理。"""
    try:
        expr = f'corpus_version != "{active_version}"'
        await store_client.adelete(expr=expr)
    except Exception as exc:
        logger.warning("cleanup inactive chunks failed: %s", type(exc).__name__)


async def ensure_ready() -> str | None:
    """启动与请求前同步状态，返回当前活动版本。"""
    store = version_store()
    try:
        active = await store.active()
    except Exception as exc:
        _set_status(False, None, error=f"redis unavailable: {type(exc).__name__}")
        raise AiServiceError(ErrorCode.AI_UNAVAILABLE, "无法读取知识库版本") from exc
    if not active:
        _set_status(False, None, error="knowledge index not built")
        return None
    _set_status(True, active, chunks=_status.chunks)
    return active
