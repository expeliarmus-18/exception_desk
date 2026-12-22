from typing import TypeVar
import httpx
from pydantic import BaseModel, ValidationError

from app.config import Settings
from app.errors import ServiceError

T = TypeVar("T", bound=BaseModel)
GROQ_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"


class GroqProvider:
    """The only runtime LLM provider. HTTP transport can be injected for tests."""

    def __init__(self, settings: Settings, transport: httpx.BaseTransport | None = None):
        self.settings = settings
        self.transport = transport

    def generate(self, system: str, user: str, output_type: type[T]) -> T:
        if not self.settings.groq_api_key:
            raise ServiceError(503, "GROQ_API_KEY is not configured")
        payload = {
            "model": self.settings.groq_model,
            "messages": [
                {"role": "system", "content": system},
                {"role": "user", "content": user},
            ],
            "max_completion_tokens": 2048,
            "temperature": 0.2,
            "response_format": {
                "type": "json_schema",
                "json_schema": {
                    "name": output_type.__name__,
                    "strict": True,
                    "schema": output_type.model_json_schema(),
                },
            },
        }
        if self.settings.groq_model.startswith("openai/gpt-oss-"):
            payload["reasoning_effort"] = "low"

        try:
            with httpx.Client(timeout=httpx.Timeout(35.0, connect=5.0),
                              transport=self.transport, follow_redirects=False) as client:
                response = client.post(GROQ_ENDPOINT, json=payload, headers={
                    "Authorization": f"Bearer {self.settings.groq_api_key}",
                    "Content-Type": "application/json",
                })
        except httpx.TimeoutException as exc:
            raise ServiceError(504, "Groq request timed out") from exc
        except httpx.RequestError as exc:
            raise ServiceError(502, "Groq network request failed") from exc

        if response.status_code == 429:
            raise ServiceError(429, "Groq rate limit reached; retry later")
        if response.status_code in (401, 403):
            raise ServiceError(502, "Groq rejected the configured credentials")
        if response.status_code != 200:
            raise ServiceError(502, "Groq request failed; verify model and account configuration")

        try:
            choice = response.json()["choices"][0]
            if choice["finish_reason"] != "stop":
                raise ValueError("Incomplete generation")
            return output_type.model_validate_json(choice["message"]["content"])
        except (KeyError, IndexError, TypeError, ValueError, ValidationError) as exc:
            raise ServiceError(502, "Groq returned an invalid or incomplete structured response") from exc
