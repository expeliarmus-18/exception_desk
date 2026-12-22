from dataclasses import dataclass, field
from functools import lru_cache
from pathlib import Path
import os

from dotenv import load_dotenv


@dataclass(frozen=True)
class Settings:
    groq_api_key: str = field(default="", repr=False)
    groq_model: str = "openai/gpt-oss-20b"
    internal_secret: str = field(default="", repr=False)
    db_host: str = "localhost"
    db_port: int = 5432
    db_name: str = "exceptiondesk"
    db_user: str = "exceptiondesk_ai_app"
    db_password: str = field(default="", repr=False)


@lru_cache
def get_settings() -> Settings:
    # Load only the AI service's own .env; OS environment wins.
    load_dotenv(Path(__file__).resolve().parents[1] / ".env", override=False)
    return Settings(
        groq_api_key=os.getenv("GROQ_API_KEY", "").strip(),
        groq_model=os.getenv("GROQ_MODEL", "openai/gpt-oss-20b").strip(),
        internal_secret=os.getenv("INTERNAL_SERVICE_SECRET", ""),
        db_host=os.getenv("AI_DB_HOST", "localhost"),
        db_port=int(os.getenv("AI_DB_PORT", "5432")),
        db_name=os.getenv("AI_DB_NAME", "exceptiondesk"),
        db_user=os.getenv("AI_DB_USER", "exceptiondesk_ai_app"),
        db_password=os.getenv("AI_DB_PASSWORD", ""),
    )
