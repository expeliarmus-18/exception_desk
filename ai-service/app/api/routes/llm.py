from typing import Annotated, Literal
from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict

from app.config import Settings, get_settings
from app.llm.groq import GroqProvider
from app.security import require_internal_secret

router = APIRouter(prefix="/internal/v1/llm", tags=["internal LLM"],
                   dependencies=[Depends(require_internal_secret)])


class CheckOutput(BaseModel):
    model_config = ConfigDict(extra="forbid")
    status: Literal["ok"]


@router.post("/check")
def check(settings: Annotated[Settings, Depends(get_settings)]):
    result = GroqProvider(settings).generate(
        "Return a JSON object conforming to the supplied schema. This is a connectivity check.",
        "Return the status ok.", CheckOutput)
    return {"provider": "groq", "model": settings.groq_model, "result": result.model_dump()}
