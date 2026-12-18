"""
Bridge runner invoked by the Spring Boot backend.
Executes the multi-agent debate algorithm from Modern-Debate-system-between-llms
(DebateState, DebateEngine, ConsensusEngine, ModelManager) using user-supplied
settings (API key, provider/base URL, per-agent models, max rounds, and
dynamic early-exit confidence threshold) and streams JSON-line events to stdout.
"""

import asyncio
import contextvars
import json
import os
import random
import re
import sys
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

# Redirect framework print() logs to stderr so stdout carries clean JSONL events.
_EVENT_OUT = sys.stdout
sys.stdout = sys.stderr

# Ensure UTF-8 on Windows pipes
if hasattr(_EVENT_OUT, "reconfigure"):
    _EVENT_OUT.reconfigure(encoding="utf-8")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8")

_CURRENT_AGENT: contextvars.ContextVar[str] = contextvars.ContextVar("current_agent", default="agent_1")

PROVIDER_BASE_URLS = {
    "groq": "https://api.groq.com/openai/v1",
    "openrouter": "https://openrouter.ai/api/v1",
    "openai": "https://api.openai.com/v1",
    "gemini": "https://generativelanguage.googleapis.com/v1beta/openai",
    "custom": "http://localhost:11434/v1",
}

ROLE_LABELS = {
    "agent_1": "Agent 1 · Analytical",
    "agent_2": "Agent 2 · Adversarial",
    "agent_3": "Agent 3 · Methodical",
    "agent_judge": "Consensus Judge",
}


def emit(event_type: str, data: Dict[str, Any]) -> None:
    payload = {"type": event_type, "data": data}
    _EVENT_OUT.write(json.dumps(payload, ensure_ascii=False) + "\n")
    _EVENT_OUT.flush()


def _resolve_framework_dir() -> Path:
    env_dir = os.getenv("DEBATE_FRAMEWORK_DIR")
    if env_dir and Path(env_dir).is_dir():
        return Path(env_dir)
    candidate = Path(__file__).resolve().parents[2] / "Modern-Debate-system-between-llms"
    if candidate.is_dir():
        return candidate
    raise RuntimeError(f"Modern-Debate-system-between-llms directory not found near {Path(__file__).resolve()}")


FRAMEWORK_DIR = _resolve_framework_dir()
if str(FRAMEWORK_DIR) not in sys.path:
    sys.path.insert(0, str(FRAMEWORK_DIR))

from openai import AsyncOpenAI  # noqa: E402
import models.model_manager as framework_model_manager  # noqa: E402
from debate.consensus import ConsensusEngine  # noqa: E402
from debate.engine import DebateEngine  # noqa: E402
from debate.state import DebateState  # noqa: E402
from models.model_manager import ModelManager  # noqa: E402


def _try_parse_json_dict(candidate: str) -> Optional[Dict[str, Any]]:
    if not candidate:
        return None
    attempts = [
        candidate,
        re.sub(r",\s*([\}\]])", r"\1", candidate),
        re.sub(r'\\(?!["\\/bfnrtu])', r"\\\\", candidate),
        re.sub(r",\s*([\}\]])", r"\1", re.sub(r'\\(?!["\\/bfnrtu])', r"\\\\", candidate)),
    ]
    for text in attempts:
        try:
            data = json.loads(text, strict=False)
            if isinstance(data, dict):
                return data
        except Exception:
            continue
    return None


def robust_extract_and_repair_json(text: str) -> Optional[Dict[str, Any]]:
    """
    Hardened JSON extractor/repairer for LLM outputs:
    - Strips Qwen/DeepSeek <think>...</think> blocks so LaTeX braces inside reasoning thoughts don't hijack parsing.
    - Strips markdown code fences.
    - Repairs trailing commas and unescaped LaTeX backslashes (e.g. \\frac, \\implies).
    - Allows unescaped control characters via json.loads(..., strict=False).
    """
    if not text:
        return None

    cleaned = re.sub(r"<think>[\s\S]*?</think>", "", text, flags=re.IGNORECASE)
    cleaned = re.sub(r"<think>[\s\S]*$", "", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"```json\s*", "", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"```\s*", "", cleaned).strip()

    direct = _try_parse_json_dict(cleaned)
    if direct is not None:
        return direct

    start_idx = cleaned.find("{")
    if start_idx != -1:
        brace_count = 0
        end_idx = -1
        in_string = False
        escape = False

        for i in range(start_idx, len(cleaned)):
            char = cleaned[i]
            if escape:
                escape = False
                continue
            if char == "\\":
                escape = True
                continue
            if char == '"':
                in_string = not in_string
                continue
            if not in_string:
                if char == "{":
                    brace_count += 1
                elif char == "}":
                    brace_count -= 1
                    if brace_count == 0:
                        end_idx = i
                        break

        if end_idx != -1:
            candidate = cleaned[start_idx : end_idx + 1]
            parsed = _try_parse_json_dict(candidate)
            if parsed is not None:
                return parsed

    match = re.search(r"\{.*\}", cleaned, re.DOTALL)
    if match:
        parsed = _try_parse_json_dict(match.group(0))
        if parsed is not None:
            return parsed

    return None


# Patch the framework's JSON repair helper so ModelManager.generate_response uses it directly.
framework_model_manager.extract_and_repair_json = robust_extract_and_repair_json


def _strip_trailing_slash(url: str) -> str:
    return url.rstrip("/")


def _resolve_base_url(provider: str, custom_url: Optional[str]) -> str:
    if custom_url and custom_url.strip():
        return _strip_trailing_slash(custom_url.strip())
    key = (provider or "groq").strip().lower()
    return PROVIDER_BASE_URLS.get(key, PROVIDER_BASE_URLS["groq"])


def _requires_api_key(provider: str, base_url: str) -> bool:
    if (provider or "").strip().lower() == "custom":
        return False
    return "localhost" not in (base_url or "") and "127.0.0.1" not in (base_url or "")


_NON_CHAT_MODEL_KEYWORDS = (
    "whisper",
    "tts",
    "playai",
    "guard",
    "safeguard",
    "embedding",
    "moderation",
    "dall-e",
    "sora",
    "realtime",
    "transcribe",
    "audio",
    "image",
)

_FALLBACK_PRIORITY = (
    "llama-3.1-8b-instant",
    "llama-3.3-70b-versatile",
    "qwen/qwen3-32b",
    "qwen/qwen3.8-27b",
    "gpt-4o-mini",
    "gemini-2.5-flash",
    "gemini-2.0-flash",
)


_FILLER_WORDS = frozenset({
    "is", "are", "was", "were", "be", "the", "a", "an",
    "old", "years", "year", "yrs", "yr", "and",
})


def _canonicalize_answer(answer: str) -> str:
    """
    Normalizes an agent's final_answer for early-exit agreement checks so
    formatting/filler differences (e.g. 'Father: 30 years, Son: 10 years' vs
    'Father is 30 years old, son is 10 years old.') match while preserving
    order, numbers, and negations.
    """
    text = (answer or "").strip().lower()
    text = re.sub(r"^(?:final\s+answer|answer)\s*[:\-]\s*", "", text)
    text = re.sub(r"^(?:option|choice)\s+([a-z0-9]+)$", r"\1", text)
    text = re.sub(r"[,:;!?\(\)\[\]\"'`]+", " ", text)
    text = re.sub(r"(?<!\d)\.(?!\d)", " ", text)
    tokens = [tok for tok in text.split() if tok and tok not in _FILLER_WORDS]
    return " ".join(tokens)


def _is_chat_model(model_id: str) -> bool:
    lower = (model_id or "").lower()
    return bool(lower) and not any(kw in lower for kw in _NON_CHAT_MODEL_KEYWORDS)


def _parse_rate_limit_hints(err_str: str) -> Tuple[Optional[int], Optional[float]]:
    limit_tokens: Optional[int] = None
    retry_after_sec: Optional[float] = None

    limit_match = re.search(r"Limit\s+(\d+)\s*,\s*Requested\s+(\d+)", err_str, re.IGNORECASE)
    if limit_match:
        limit_tokens = int(limit_match.group(1))

    wait_match = re.search(r"try again in\s+(\d+(?:\.\d+)?)\s*(ms|s|m)", err_str, re.IGNORECASE)
    if wait_match:
        val = float(wait_match.group(1))
        unit = wait_match.group(2).lower()
        if unit == "ms":
            retry_after_sec = val / 1000.0
        elif unit == "m":
            retry_after_sec = val * 60.0
        else:
            retry_after_sec = val

    return limit_tokens, retry_after_sec


class ConfiguredModelManager(ModelManager):
    """
    Extends Modern-Debate-system-between-llms ModelManager so its generate_response,
    JSON repair, semaphore, and adaptive response_format run with user-supplied
    API keys, providers, per-agent models, and rate-limit / token-budget resilience.
    """

    def __init__(self, settings: Dict[str, Any]):
        self.semaphore = asyncio.Semaphore(4)
        self.provider = (settings.get("provider") or "groq").strip().lower()
        self.primary_api_key = (settings.get("apiKey") or "").strip()
        self.primary_base_url = _resolve_base_url(self.provider, settings.get("customBaseUrl"))
        raw_max_tokens = settings.get("maxTokens")
        try:
            self.default_max_tokens = max(256, min(4096, int(raw_max_tokens))) if raw_max_tokens else 600
        except (TypeError, ValueError):
            self.default_max_tokens = 600

        self.models = {
            "agent_1": (settings.get("agent1Model") or "llama-3.3-70b-versatile").strip(),
            "agent_2": (settings.get("agent2Model") or "llama-3.1-8b-instant").strip(),
            "agent_3": (settings.get("agent3Model") or "llama-3.3-70b-versatile").strip(),
            "agent_judge": (settings.get("judgeModel") or "llama-3.3-70b-versatile").strip(),
        }
        self.model_chains = {
            slot: [model_id] for slot, model_id in self.models.items()
        }

        agent_keys = settings.get("agentApiKeys") or {}
        agent_urls = settings.get("agentBaseUrls") or {}

        self._clients: Dict[str, AsyncOpenAI] = {}
        self._slot_urls: Dict[str, str] = {}
        self._model_locks: Dict[Tuple[str, str], asyncio.Lock] = {}

        for slot in ["agent_1", "agent_2", "agent_3", "agent_judge"]:
            slot_url = _resolve_base_url(self.provider, agent_urls.get(slot) or settings.get("customBaseUrl"))
            slot_key = (agent_keys.get(slot) or self.primary_api_key).strip()
            if _requires_api_key(self.provider, slot_url) and not slot_key:
                raise ValueError("API key is required. Please open the Settings page and enter your API key.")

            extra_headers = {}
            if "openrouter.ai" in slot_url:
                extra_headers = {
                    "HTTP-Referer": "http://localhost:5173",
                    "X-Title": "Multi-Agent Debate Studio",
                }

            self._slot_urls[slot] = slot_url
            self._clients[slot] = AsyncOpenAI(
                api_key=slot_key or "not-needed",
                base_url=slot_url,
                default_headers=extra_headers or None,
                timeout=90.0,
            )

            lock_key = (slot_url, self.models[slot])
            if lock_key not in self._model_locks:
                self._model_locks[lock_key] = asyncio.Lock()

    def _get_client_for_model(self, model_id: str) -> AsyncOpenAI:
        slot = _CURRENT_AGENT.get()
        return self._clients.get(slot, self._clients["agent_1"])

    async def _discover_fallback_model(self, agent_name: str, excluded_models: set) -> Optional[str]:
        client = self._clients.get(agent_name, self._clients["agent_1"])
        try:
            page = await client.models.list()
            candidates = [
                m.id.strip()
                for m in getattr(page, "data", [])
                if getattr(m, "id", None) and _is_chat_model(m.id) and m.id.strip() not in excluded_models
            ]
        except Exception:
            return None

        if not candidates:
            return None

        for preferred in _FALLBACK_PRIORITY:
            if preferred in candidates:
                return preferred

        for keyword in ("llama", "qwen", "gpt", "gemini", "mistral", "deepseek"):
            match = next((c for c in candidates if keyword in c.lower()), None)
            if match:
                return match

        return candidates[0]

    async def generate_response(
        self,
        agent_name: str,
        messages: list,
        response_schema: dict = None,
        retries: int = 5,
        **kwargs,
    ) -> str:
        token = _CURRENT_AGENT.set(agent_name)
        try:
            current_messages = list(messages)
            if response_schema:
                guidance = {
                    "role": "system",
                    "content": (
                        "Formatting rules: Keep `reasoning` concise (under 220 words) and keep `final_answer` brief and direct "
                        "(state only the core result, e.g. 'Father: 30, Son: 10' or '42'). "
                        "Escape all backslashes in JSON strings or prefer plain Unicode math symbols (e.g. ^2, <=, >=, =>) instead of raw LaTeX."
                    ),
                }
                if not any("Formatting rules:" in (m.get("content") or "") for m in current_messages):
                    current_messages.insert(0, guidance)

            current_max_tokens = kwargs.pop("max_tokens", None)
            if current_max_tokens is None:
                current_max_tokens = min(4096, self.default_max_tokens + (150 if agent_name == "agent_judge" else 0))

            current_temp = kwargs.pop("temperature", 0.7)
            slot_url = self._slot_urls.get(agent_name, self.primary_base_url)
            failed_404_models: set = set()

            last_err: Optional[Exception] = None
            for attempt in range(retries):
                active_model = self.get_model_name(agent_name)
                lock_key = (slot_url, active_model)
                model_lock = self._model_locks.setdefault(lock_key, asyncio.Lock())
                try:
                    # Serialize identical model calls on Groq to prevent simultaneous OTPM bursts
                    if "groq.com" in slot_url:
                        async with model_lock:
                            return await super().generate_response(
                                agent_name=agent_name,
                                messages=current_messages,
                                response_schema=response_schema,
                                retries=2,
                                max_tokens=current_max_tokens,
                                temperature=current_temp,
                                **kwargs,
                            )
                    return await super().generate_response(
                        agent_name=agent_name,
                        messages=current_messages,
                        response_schema=response_schema,
                        retries=2,
                        max_tokens=current_max_tokens,
                        temperature=current_temp,
                        **kwargs,
                    )
                except Exception as exc:
                    last_err = exc
                    err_str = str(exc)
                    err_lower = err_str.lower()
                    if "401" in err_lower or "403" in err_lower or "invalid_api_key" in err_lower:
                        break

                    if (
                        "model_not_found" in err_lower
                        or "http 404" in err_lower
                        or "error code: 404" in err_lower
                        or "does not exist or you do not have access" in err_lower
                    ):
                        failed_404_models.add(active_model)
                        fallback_model = await self._discover_fallback_model(agent_name, failed_404_models)
                        if fallback_model:
                            print(
                                f"[Fallback] Model '{active_model}' unavailable on {slot_url}; "
                                f"switching {agent_name} to '{fallback_model}'."
                            )
                            self.models[agent_name] = fallback_model
                            self.model_chains[agent_name] = [fallback_model]
                            continue
                        last_err = RuntimeError(
                            f"Model '{active_model}' returned 404 on endpoint {slot_url}. "
                            f"Check Provider/Base URL in Settings. Details: {err_str}"
                        )
                        break

                    limit_tokens, retry_after_sec = _parse_rate_limit_hints(err_str)

                    if limit_tokens is not None:
                        reduced = max(180, int(limit_tokens * 0.65))
                        if reduced < current_max_tokens:
                            current_max_tokens = reduced
                    elif "reduce max_tokens" in err_lower or "429" in err_str or "rate_limit" in err_lower:
                        current_max_tokens = max(220, int(current_max_tokens * 0.7))

                    if "malformed or unparseable json" in err_lower:
                        current_temp = 0.2

                    if attempt < retries - 1:
                        delay = retry_after_sec if retry_after_sec is not None else ((1.6 ** attempt) + random.uniform(0.3, 1.0))
                        if "429" in err_str or "rate_limit" in err_lower:
                            delay = max(delay, 2.5)
                        await asyncio.sleep(min(delay, 20.0))

            raise last_err if last_err is not None else RuntimeError(f"Failed to generate response for {agent_name}")
        finally:
            _CURRENT_AGENT.reset(token)


class StreamingDebateEngine(DebateEngine):
    """
    Uses Modern-Debate-system-between-llms DebateEngine while emitting live SSE
    events and respecting user-configured dynamic early-exit confidence threshold.
    """

    def __init__(
        self,
        manager: ConfiguredModelManager,
        early_exit_enabled: bool,
        early_exit_threshold: float,
    ):
        super().__init__(manager)
        self.early_exit_enabled = early_exit_enabled
        self.early_exit_threshold = early_exit_threshold
        self.early_exit_reason: Optional[str] = None

    def _to_agent_dto(self, agent_name: str, data: Dict[str, Any]) -> Dict[str, Any]:
        reasoning = str(data.get("reasoning", "") or "")
        final_answer = str(data.get("final_answer", "N/A") or "N/A").strip() or "N/A"
        try:
            conf = float(data.get("confidence_score", 0.0))
        except (TypeError, ValueError):
            conf = 0.0
        conf = max(0.0, min(1.0, round(conf, 2)))
        failed = final_answer == "N/A" and conf == 0.0 and reasoning.startswith("Agent unavailable:")

        return {
            "agentName": agent_name,
            "roleLabel": ROLE_LABELS.get(agent_name, agent_name),
            "model": self.manager.get_model_name(agent_name),
            "reasoning": reasoning,
            "finalAnswer": final_answer,
            "confidenceScore": conf,
            "failed": failed,
            "errorMessage": reasoning if failed else None,
        }

    async def _generate_agent_argument(self, agent: str, state: DebateState) -> Tuple[str, Dict[str, Any]]:
        agent_name, response_data = await super()._generate_agent_argument(agent, state)
        emit(
            "agent_completed",
            {
                "roundNumber": state.round_number + 1,
                "agent": self._to_agent_dto(agent_name, response_data),
            },
        )
        return agent_name, response_data

    async def _generate_agent_critique(
        self, agent: str, state: DebateState, previous_round_data: Dict[str, Any]
    ) -> Tuple[str, Dict[str, Any]]:
        agent_name, response_data = await super()._generate_agent_critique(agent, state, previous_round_data)
        emit(
            "agent_completed",
            {
                "roundNumber": state.round_number + 1,
                "agent": self._to_agent_dto(agent_name, response_data),
            },
        )
        return agent_name, response_data

    def _check_early_exit(self, state: DebateState, round_data: Dict[str, Any]):
        if not self.early_exit_enabled:
            return

        canonical_answers = []
        confidences = []
        raw_answers = []
        for agent, data in round_data.items():
            ans = str(data.get("final_answer", "")).strip()
            try:
                conf = float(data.get("confidence_score", 0.0))
            except (TypeError, ValueError):
                conf = 0.0
            if ans and ans != "N/A" and conf > 0.0:
                canonical = _canonicalize_answer(ans)
                if canonical:
                    canonical_answers.append(canonical)
                    raw_answers.append(ans)
                    confidences.append(conf)

        if len(canonical_answers) >= 2:
            first_ans = canonical_answers[0]
            all_agree = all(ans == first_ans for ans in canonical_answers)
            avg_conf = sum(confidences) / len(confidences) if confidences else 0.0

            if all_agree and avg_conf >= self.early_exit_threshold:
                reason = (
                    f"All {len(canonical_answers)} active agents agreed on '{raw_answers[0]}' "
                    f"with avg confidence {avg_conf:.2f} (threshold {self.early_exit_threshold:.2f}) "
                    f"in Round {state.round_number}."
                )
                self.early_exit_reason = reason
                state.is_completed = True
                state.early_exit = True
                emit(
                    "early_exit",
                    {
                        "roundNumber": state.round_number,
                        "reason": reason,
                        "averageConfidence": round(avg_conf, 2),
                        "threshold": self.early_exit_threshold,
                    },
                )


async def _check_semantic_early_exit(
    manager: ConfiguredModelManager,
    engine: StreamingDebateEngine,
    state: DebateState,
    round_data: Dict[str, Any],
    original_query: str,
) -> None:
    """
    Fallback semantic agreement check when agents have >= threshold confidence
    but phrased the same answer slightly differently (e.g. reordered clauses).
    """
    if not engine.early_exit_enabled or state.early_exit:
        return

    valid_entries = []
    confidences = []
    for agent, data in round_data.items():
        ans = str(data.get("final_answer", "")).strip()
        try:
            conf = float(data.get("confidence_score", 0.0))
        except (TypeError, ValueError):
            conf = 0.0
        if ans and ans != "N/A" and conf > 0.0:
            valid_entries.append((agent, ans))
            confidences.append(conf)

    if len(valid_entries) < 2:
        return

    avg_conf = sum(confidences) / len(confidences)
    if avg_conf < engine.early_exit_threshold:
        return

    answers_text = "\n".join(f"- {agent}: {ans}" for agent, ans in valid_entries)
    messages = [
        {
            "role": "system",
            "content": (
                "Determine whether ALL listed final answers express the exact same substantive conclusion "
                "for the user's question (ignoring wording, ordering, units formatting, or punctuation differences). "
                "Respond ONLY with JSON: {\"all_agree\": true/false, \"canonical_answer\": \"short shared answer\"}"
            ),
        },
        {
            "role": "user",
            "content": f"Question: {original_query}\n\nAnswers:\n{answers_text}",
        },
    ]

    try:
        raw = await manager.generate_response(
            agent_name="agent_judge",
            messages=messages,
            response_schema={"type": "object"},
            retries=2,
            temperature=0.0,
            max_tokens=120,
        )
        parsed = json.loads(raw)
        if parsed.get("all_agree") is True:
            shared = str(parsed.get("canonical_answer") or valid_entries[0][1]).strip()
            reason = (
                f"All {len(valid_entries)} active agents semantically agreed on '{shared}' "
                f"with avg confidence {avg_conf:.2f} (threshold {engine.early_exit_threshold:.2f}) "
                f"in Round {state.round_number}."
            )
            engine.early_exit_reason = reason
            state.is_completed = True
            state.early_exit = True
            emit(
                "early_exit",
                {
                    "roundNumber": state.round_number,
                    "reason": reason,
                    "averageConfidence": round(avg_conf, 2),
                    "threshold": engine.early_exit_threshold,
                },
            )
    except Exception:
        # If semantic check fails or hits rate limit, safely continue debate rounds
        pass


def _format_query_with_history(query: str, history: List[Dict[str, Any]]) -> str:
    if not history:
        return query
    recent = history[-4:]
    lines = ["Previous Conversation Context:"]
    for turn in recent:
        q = (turn.get("question") or "").strip()
        a = (turn.get("answer") or "").strip()
        if q:
            lines.append(f"User: {q}")
        if a:
            lines.append(f"Consensus Answer: {a}")
    lines.append(f"\nCurrent Question:\n{query}")
    return "\n".join(lines)


def _build_round_dto(
    round_num: int,
    round_type: str,
    round_data: Dict[str, Any],
    engine: StreamingDebateEngine,
    early_exit_triggered: bool,
    early_exit_reason: Optional[str],
) -> Dict[str, Any]:
    agents_dto = {}
    for agent_name in ["agent_1", "agent_2", "agent_3"]:
        if agent_name in round_data:
            agents_dto[agent_name] = engine._to_agent_dto(agent_name, round_data[agent_name])

    return {
        "roundNumber": round_num,
        "roundType": round_type,
        "agents": agents_dto,
        "earlyExitTriggered": early_exit_triggered,
        "earlyExitReason": early_exit_reason if early_exit_triggered else None,
    }


def _compute_canonical_majority(state: DebateState) -> Dict[str, Any]:
    if not state.history:
        return {"top_answer": "N/A", "total_weight": 0.0, "avg_confidence": 0.0, "is_unanimous": False, "vote_tally": {}}

    final_round_data = state.history[-1]["data"]
    tally: Dict[str, float] = {}
    display_labels: Dict[str, str] = {}
    conf_sums: Dict[str, float] = {}
    counts: Dict[str, int] = {}

    for _, data in final_round_data.items():
        ans = str(data.get("final_answer", "")).strip()
        try:
            conf = float(data.get("confidence_score", 0.0))
        except (TypeError, ValueError):
            conf = 0.0
        if ans and ans != "N/A" and conf > 0.0:
            key = _canonicalize_answer(ans) or ans.lower()
            display_labels.setdefault(key, ans)
            tally[key] = tally.get(key, 0.0) + conf
            conf_sums[key] = conf_sums.get(key, 0.0) + conf
            counts[key] = counts.get(key, 0) + 1

    if not tally:
        return {"top_answer": "N/A", "total_weight": 0.0, "avg_confidence": 0.0, "is_unanimous": False, "vote_tally": {}}

    top_key = max(tally, key=tally.get)
    avg_conf = conf_sums[top_key] / counts[top_key] if counts.get(top_key) else 0.0
    is_unanimous = len(tally) == 1 and counts[top_key] >= 2
    readable_tally = {display_labels[k]: round(v, 2) for k, v in tally.items()}

    return {
        "top_answer": display_labels[top_key],
        "total_weight": tally[top_key],
        "avg_confidence": avg_conf,
        "is_unanimous": is_unanimous,
        "vote_tally": readable_tally,
    }


async def run_debate_from_payload(payload: Dict[str, Any]) -> Dict[str, Any]:
    start_ns = time.perf_counter_ns()
    original_query = (payload.get("query") or "").strip()
    if not original_query:
        raise ValueError("Question cannot be empty.")

    settings = payload.get("settings") or {}
    max_rounds = max(1, min(10, int(settings.get("maxRounds", 3))))
    early_exit_enabled = bool(settings.get("earlyExitEnabled", True))
    early_exit_threshold = max(0.0, min(1.0, float(settings.get("earlyExitConfidenceThreshold", 0.60))))

    manager = ConfiguredModelManager(settings)
    engine = StreamingDebateEngine(manager, early_exit_enabled, early_exit_threshold)
    consensus_engine = ConsensusEngine(manager)

    emit(
        "debate_started",
        {
            "query": original_query,
            "maxRounds": max_rounds,
            "earlyExitEnabled": early_exit_enabled,
            "earlyExitConfidenceThreshold": early_exit_threshold,
        },
    )

    debater_query = _format_query_with_history(original_query, payload.get("conversationHistory") or [])
    state = DebateState(query=debater_query, max_rounds=max_rounds)

    rounds_dto: List[Dict[str, Any]] = []

    emit("round_started", {"roundNumber": 1, "roundType": "INITIAL"})
    round1_data = await engine.run_initial_arguments(state)
    await _check_semantic_early_exit(manager, engine, state, round1_data, original_query)
    round1_dto = _build_round_dto(
        1,
        "INITIAL",
        round1_data,
        engine,
        state.early_exit,
        engine.early_exit_reason,
    )
    rounds_dto.append(round1_dto)
    emit("round_completed", {"round": round1_dto})

    while not state.is_completed and state.round_number < max_rounds:
        next_round_num = state.round_number + 1
        emit("round_started", {"roundNumber": next_round_num, "roundType": "CRITIQUE"})
        round_data = await engine.run_critique_round(state)
        await _check_semantic_early_exit(manager, engine, state, round_data, original_query)
        round_dto = _build_round_dto(
            next_round_num,
            "CRITIQUE",
            round_data,
            engine,
            state.early_exit,
            engine.early_exit_reason,
        )
        rounds_dto.append(round_dto)
        emit("round_completed", {"round": round_dto})

    emit(
        "judge_started",
        {
            "judgeModel": manager.get_model_name("agent_judge"),
            "roundsCompleted": state.round_number,
        },
    )

    state.query = original_query
    majority_info = _compute_canonical_majority(state)
    judge_result = await consensus_engine.evaluate_and_conclude(state)

    vote_tally = {
        str(k): round(float(v), 2)
        for k, v in (majority_info.get("vote_tally") or {}).items()
    }

    consensus_dto = {
        "query": original_query,
        "reasoning": str(judge_result.get("reasoning", "")),
        "finalAnswer": str(judge_result.get("final_answer", majority_info.get("top_answer", "N/A"))),
        "confidenceScore": max(0.0, min(1.0, round(float(judge_result.get("confidence_score", 0.0)), 2))),
        "judgeModel": manager.get_model_name("agent_judge"),
        "majorityTopAnswer": str(majority_info.get("top_answer", "N/A")),
        "majorityTotalWeight": round(float(majority_info.get("total_weight", 0.0)), 2),
        "majorityAvgConfidence": round(float(majority_info.get("avg_confidence", 0.0)), 2),
        "unanimous": bool(majority_info.get("is_unanimous", False)),
        "voteTally": vote_tally,
    }

    duration_ms = (time.perf_counter_ns() - start_ns) // 1_000_000

    result_dto = {
        "query": original_query,
        "roundsCompleted": state.round_number,
        "maxRounds": max_rounds,
        "earlyExit": bool(state.early_exit),
        "earlyExitReason": engine.early_exit_reason,
        "earlyExitConfidenceThreshold": early_exit_threshold,
        "rounds": rounds_dto,
        "finalConsensus": consensus_dto,
        "durationMs": duration_ms,
    }

    emit("debate_completed", {"result": result_dto})
    return result_dto


async def main() -> None:
    raw_input = sys.stdin.read()
    if not raw_input.strip():
        emit("error", {"error": "Empty request payload received by debate runner."})
        sys.exit(1)

    try:
        payload = json.loads(raw_input)
        await run_debate_from_payload(payload)
    except Exception as exc:
        emit("error", {"error": str(exc)})
        sys.exit(1)


if __name__ == "__main__":
    asyncio.run(main())
