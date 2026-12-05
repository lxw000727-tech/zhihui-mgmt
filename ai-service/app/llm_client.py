"""百炼生成客户端（OpenAI 兼容模式）。

口径：
- 主模型 **deepseek-v4.1-flash**、备用 **qwen3.8-flash**，与收口后小批的切换结果一致；
- 本阶段（第 8 部分）只做客户端骨架与配置自检，不实现编排/重排/拒答（那是第 9 部分）；
- 密钥只在内存里用，不打印、不写日志、不回显。
"""
from __future__ import annotations

import logging
from typing import Any, AsyncIterator, Dict, List, Optional

from app.config import Settings

logger = logging.getLogger(__name__)


class LlmNotConfigured(RuntimeError):
    """未配置 API key：调用生成会明确报错，而不是悄悄返回空回答。"""


class LlmClient:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings

    @property
    def configured(self) -> bool:
        return bool(self._settings.llm_api_key)

    def describe(self) -> Dict[str, Any]:
        """给诊断端点用的配置摘要（**不含密钥**）。"""
        return {
            "base_url": self._settings.llm_base_url,
            "primary_model": self._settings.llm_primary_model,
            "backup_model": self._settings.llm_backup_model,
            "api_key_configured": self.configured,
        }

    def _client(self):
        if not self.configured:
            raise LlmNotConfigured("未配置 TUOPU_LLM_API_KEY")
        from openai import AsyncOpenAI

        return AsyncOpenAI(
            api_key=self._settings.llm_api_key,
            base_url=self._settings.llm_base_url,
            timeout=self._settings.llm_timeout_seconds,
        )

    async def complete(
        self,
        messages: List[Dict[str, str]],
        model: Optional[str] = None,
        temperature: float = 0.3,
        max_tokens: int = 1024,
    ) -> str:
        """非流式生成（第 9 部分编排会用到）。"""
        client = self._client()
        resp = await client.chat.completions.create(
            model=model or self._settings.llm_primary_model,
            messages=messages,
            temperature=temperature,
            max_tokens=max_tokens,
        )
        return resp.choices[0].message.content or ""

    async def stream(
        self,
        messages: List[Dict[str, str]],
        model: Optional[str] = None,
        temperature: float = 0.3,
    ) -> AsyncIterator[str]:
        """流式生成：逐块产出文本增量。"""
        client = self._client()
        stream = await client.chat.completions.create(
            model=model or self._settings.llm_primary_model,
            messages=messages,
            temperature=temperature,
            stream=True,
        )
        async for chunk in stream:
            delta = chunk.choices[0].delta.content if chunk.choices else None
            if delta:
                yield delta