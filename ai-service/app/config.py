"""配置：环境变量读取，内部 token 强制注入（缺失即启动失败，绝不回退默认值）。"""
from __future__ import annotations

import os
from dataclasses import dataclass


class ConfigError(RuntimeError):
    """配置缺失/非法。启动期抛出，宁可起不来也不带着空令牌跑。"""


def _require(name: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        raise ConfigError(f"缺少必需环境变量 {name}")
    return value


@dataclass(frozen=True)
class Settings:
    # 服务间鉴权（不入库、不上仓，只从环境变量注入）
    shared_token: str

    # Java 侧检索接口基址（宿主机 48082 或容器网络内的服务名）
    java_base: str = "http://127.0.0.1:48082"
    java_timeout_seconds: float = 30.0

    # 生成模型：与收口后小批切换结果一致（role 1 → deepseek-v4.1-flash，备用 qwen3.8-flash）
    llm_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    llm_primary_model: str = "deepseek-v4.1-flash"
    llm_backup_model: str = "qwen3.8-flash"
    llm_api_key: str = ""  # 由 Java 侧配置下发或在阶段三第 9 部分接入；本阶段允许为空
    llm_timeout_seconds: float = 60.0


def load_settings() -> Settings:
    """从环境变量装配配置。缺 token 直接抛错。"""
    return Settings(
        shared_token=_require("TUOPU_AI_SHARED_TOKEN"),
        java_base=os.environ.get("TUOPU_JAVA_BASE", "http://127.0.0.1:48082").rstrip("/"),
        java_timeout_seconds=float(os.environ.get("TUOPU_JAVA_TIMEOUT_SECONDS", "30")),
        llm_base_url=os.environ.get("TUOPU_LLM_BASE_URL",
                                    "https://dashscope.aliyuncs.com/compatible-mode/v1"),
        llm_primary_model=os.environ.get("TUOPU_LLM_PRIMARY_MODEL", "deepseek-v4.1-flash"),
        llm_backup_model=os.environ.get("TUOPU_LLM_BACKUP_MODEL", "qwen3.8-flash"),
        llm_api_key=os.environ.get("TUOPU_LLM_API_KEY", "").strip(),
        llm_timeout_seconds=float(os.environ.get("TUOPU_LLM_TIMEOUT_SECONDS", "60")),
    )