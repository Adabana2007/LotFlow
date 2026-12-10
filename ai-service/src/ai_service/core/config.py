from functools import lru_cache

from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """服务配置。密钥只从环境变量或本地 .env 读取，不写进代码。"""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    app_name: str = "lotflow-ai"
    internal_token: str = Field(
        default="dev-internal-token",
        validation_alias=AliasChoices("LOTFLOW_INTERNAL_TOKEN", "INTERNAL_TOKEN"),
    )

    deepseek_key: str = Field(default="", validation_alias=AliasChoices("DEEPSEEK_API_KEY"))
    deepseek_base_url: str = Field(
        default="https://api.deepseek.com/v1",
        validation_alias=AliasChoices("DEEPSEEK_BASE_URL"),
    )
    deepseek_model: str = Field(
        default="deepseek-chat", validation_alias=AliasChoices("DEEPSEEK_MODEL")
    )

    dashscope_key: str = Field(default="", validation_alias=AliasChoices("DASHSCOPE_API_KEY"))
    dashscope_base_url: str = Field(
        default="https://dashscope.aliyuncs.com/compatible-mode/v1",
        validation_alias=AliasChoices("DASHSCOPE_BASE_URL"),
    )
    embedding_model: str = "qwen3.7-text-embedding-flash"
    embedding_dimensions: int = 1024

    milvus_uri: str = "http://localhost:19530"
    # v3 集合启用 Milvus 3 原生 Dense + BM25 Sparse 混合索引，避免污染旧 v2 集合结构。
    policy_collection: str = "policy_chunks_v3"

    redis_url: str = "redis://root:1234@localhost:6379/0"
    semantic_cache_enabled: bool = True
    semantic_cache_threshold: float = 0.10

    java_base_url: str = "http://localhost:8080"

    rag_top_k: int = 5
    rag_candidate_multiplier: int = 3
    rag_similarity_threshold: float = 0.35
    rag_rerank_enabled: bool = True
    rag_rerank_model: str = "qwen3-rerank"
    rag_rerank_threshold: float = 0.25
    rag_chunk_size: int = 600
    rag_chunk_overlap: int = 80

    request_timeout: float = 60.0
    assistant_timeout: float = 30.0

    prompt_version: str = "v1"
    knowledge_dir: str = "knowledge"

    langfuse_public_key: str = Field(
        default="", validation_alias=AliasChoices("LANGFUSE_PUBLIC_KEY")
    )
    langfuse_secret_key: str = Field(
        default="", validation_alias=AliasChoices("LANGFUSE_SECRET_KEY")
    )
    langfuse_host: str = Field(
        default="", validation_alias=AliasChoices("LANGFUSE_HOST", "LANGFUSE_BASE_URL")
    )

    @property
    def chat_configured(self) -> bool:
        return bool(self.deepseek_key)

    @property
    def embedding_configured(self) -> bool:
        return bool(self.dashscope_key)

    @property
    def langfuse_configured(self) -> bool:
        return bool(self.langfuse_public_key and self.langfuse_secret_key)


@lru_cache
def get_settings() -> Settings:
    return Settings()
