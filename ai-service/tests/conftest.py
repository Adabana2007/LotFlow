"""测试环境准备。

本地 Redis 启用了 ACL 的 root 用户，.env 里的连接串可能只带密码不带用户名。
测试默认值在这里兜底，CI 用真实环境变量覆盖（环境变量优先级高于 .env）。
"""

from __future__ import annotations

import os

os.environ.setdefault("REDIS_URL", "redis://root:1234@localhost:6379/0")
os.environ.setdefault("MILVUS_URI", "http://localhost:19530")
os.environ.setdefault("LOTFLOW_INTERNAL_TOKEN", "dev-internal-token")
