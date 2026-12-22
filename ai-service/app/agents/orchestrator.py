from time import perf_counter
from app.agents.classification import ClassificationAgent
from app.agents.investigation import OrderInvestigationAgent
from app.agents.policy import PolicyRetrievalAgent
from app.agents.resolution import ResolutionAgent
from app.agents.schemas import InvestigationRequest, InvestigationResult, StageTrace
from app.llm.groq import GroqProvider
from app.rag.service import PolicyService


class InvestigationOrchestrator:
    """Bounded four-stage flow. No model-controlled loops, no cross-case tools, no writes."""

    def __init__(self, provider: GroqProvider, policy_service: PolicyService):
        self.provider = provider
        self.classifier = ClassificationAgent(provider)
        self.investigator = OrderInvestigationAgent()
        self.policy_agent = PolicyRetrievalAgent(policy_service)
        self.resolver = ResolutionAgent(provider)

    def run(self, request: InvestigationRequest) -> InvestigationResult:
        trace = []

        start = perf_counter()
        classification = self.classifier.run(request)
        trace.append(self._trace("classification", start, 1))

        start = perf_counter()
        evidence = self.investigator.run(request, classification)
        trace.append(self._trace("order_investigation", start, 0))

        start = perf_counter()
        retrieval = self.policy_agent.run(request, evidence)
        # Defensive scope filter and deduplication: only current category/general
        # policy results, never accept model-generated policy documents.
        policies = []
        seen = set()
        for hit in retrieval.results:
            if hit.category.value not in ("GENERAL", request.category.value) or hit.chunk_id in seen:
                continue
            policies.append(hit)
            seen.add(hit.chunk_id)
            if len(policies) == 4:
                break
        trace.append(self._trace("policy_retrieval", start, 0))

        start = perf_counter()
        recommendation, reasons, calls = self.resolver.run(request, evidence, policies)
        trace.append(self._trace("resolution", start, calls, guardrail=bool(reasons)))

        return InvestigationResult(
            investigation_id=request.investigation_id, case_id=request.case_id, order_id=request.order_id,
            category=request.category, provider="groq", model=self.provider.settings.groq_model,
            classification=classification, evidence=evidence, policies=policies, recommendation=recommendation,
            guardrail_reasons=reasons, trace=trace, llm_calls=sum(stage.llm_calls for stage in trace),
        )

    @staticmethod
    def _trace(agent, start, calls, guardrail=False):
        return StageTrace(agent=agent, status="GUARDRAIL" if guardrail else "COMPLETED",
                          duration_ms=round((perf_counter() - start) * 1000), llm_calls=calls)
