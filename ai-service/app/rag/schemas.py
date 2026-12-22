from datetime import datetime
from enum import StrEnum
from uuid import UUID
from pydantic import BaseModel, ConfigDict, Field, field_validator


class PolicyCategory(StrEnum):
    GENERAL = "GENERAL"
    DELAYED_SHIPMENT = "DELAYED_SHIPMENT"
    DELIVERED_NOT_RECEIVED = "DELIVERED_NOT_RECEIVED"
    INCORRECT_OR_DAMAGED_PRODUCT = "INCORRECT_OR_DAMAGED_PRODUCT"


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class PolicyCreate(StrictModel):
    code: str = Field(min_length=1, max_length=64, pattern=r"^[A-Z][A-Z0-9_-]*$")
    version: int = Field(ge=1, le=1_000_000, strict=True)
    title: str = Field(min_length=1, max_length=200)
    category: PolicyCategory
    content: str = Field(min_length=1, max_length=50_000)

    @field_validator("content")
    @classmethod
    def normalize_content(cls, value: str) -> str:
        return value.replace("\r\n", "\n").replace("\r", "\n")


class PolicySummary(StrictModel):
    id: UUID
    code: str
    version: int
    title: str
    category: PolicyCategory
    content_sha256: str
    chunk_count: int
    embedding_model: str
    created_at: datetime


class RetrieveRequest(StrictModel):
    query: str = Field(min_length=1, max_length=2000)
    category: PolicyCategory | None = None
    top_k: int = Field(default=5, ge=1, le=10, strict=True)


class RetrievalHit(StrictModel):
    chunk_id: UUID
    policy_id: UUID
    policy_code: str
    policy_version: int
    title: str
    category: PolicyCategory
    chunk_index: int
    text: str
    cosine_score: float
    bm25_score: float
    rrf_score: float
    dense_rank: int | None
    lexical_rank: int | None


class RetrievalResponse(StrictModel):
    query: str
    candidate_count: int
    results: list[RetrievalHit]
