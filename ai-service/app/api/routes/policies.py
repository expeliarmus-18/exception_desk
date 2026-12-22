from typing import Annotated
from fastapi import APIRouter, Depends, Query, Response

from app.config import Settings, get_settings
from app.rag.embeddings import BgeEmbedder, get_embedder
from app.rag.repository import PolicyRepository
from app.rag.schemas import PolicyCreate, PolicySummary, RetrievalResponse, RetrieveRequest
from app.rag.service import PolicyService
from app.security import require_internal_secret

router = APIRouter(prefix="/internal/v1/policies", tags=["internal policies"],
                   dependencies=[Depends(require_internal_secret)])


def get_policy_service(settings: Annotated[Settings, Depends(get_settings)],
                       embedder: Annotated[BgeEmbedder, Depends(get_embedder)]) -> PolicyService:
    return PolicyService(PolicyRepository(settings), embedder)


@router.post("", response_model=PolicySummary, status_code=201)
def ingest(request: PolicyCreate, response: Response,
           service: Annotated[PolicyService, Depends(get_policy_service)]):
    result, created = service.ingest(request)
    if not created:
        response.status_code = 200
    return result


@router.get("", response_model=list[PolicySummary])
def list_policies(service: Annotated[PolicyService, Depends(get_policy_service)],
                  page: Annotated[int, Query(ge=0)] = 0,
                  size: Annotated[int, Query(ge=1, le=100)] = 20):
    return service.repository.list_policies(page, size)


@router.post("/retrieve", response_model=RetrievalResponse)
def retrieve(request: RetrieveRequest, service: Annotated[PolicyService, Depends(get_policy_service)]):
    return service.retrieve(request)
