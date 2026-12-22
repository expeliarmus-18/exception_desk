from app.agents.schemas import EvidenceReport, InvestigationRequest
from app.rag.schemas import PolicyCategory, RetrieveRequest, RetrievalResponse
from app.rag.service import PolicyService


class PolicyRetrievalAgent:
    def __init__(self, service: PolicyService):
        self.service = service

    def run(self, request: InvestigationRequest, evidence: EvidenceReport) -> RetrievalResponse:
        # Retrieval is driven by observed findings, not just by the category.
        # Prioritize findings first and cap the customer text before constructing the query.
        query = " ".join([
            request.category.value.replace("_", " "),
            *evidence.findings, *evidence.blockers, *evidence.missing_information,
            "Reported issue:", request.description[:500],
        ])[:2000]
        return self.service.retrieve(RetrieveRequest(query=query,
                                      category=PolicyCategory(request.category.value), top_k=4))
