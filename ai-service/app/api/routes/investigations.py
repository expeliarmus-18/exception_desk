from typing import Annotated
from fastapi import APIRouter, Depends

from app.agents.orchestrator import InvestigationOrchestrator
from app.agents.schemas import InvestigationRequest, InvestigationResult
from app.api.routes.policies import get_policy_service
from app.config import Settings, get_settings
from app.llm.groq import GroqProvider
from app.rag.service import PolicyService
from app.security import require_internal_secret

router = APIRouter(prefix="/internal/v1/investigations", tags=["internal investigations"],
                   dependencies=[Depends(require_internal_secret)])


def get_orchestrator(settings: Annotated[Settings, Depends(get_settings)],
                     policies: Annotated[PolicyService, Depends(get_policy_service)]) -> InvestigationOrchestrator:
    return InvestigationOrchestrator(GroqProvider(settings), policies)


@router.post("", response_model=InvestigationResult)
def investigate(request: InvestigationRequest,
                orchestrator: Annotated[InvestigationOrchestrator, Depends(get_orchestrator)]):
    return orchestrator.run(request)
