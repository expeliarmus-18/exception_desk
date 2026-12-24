import json
import unittest
from copy import deepcopy
from pathlib import Path
from uuid import uuid4

import httpx
from fastapi.testclient import TestClient
from pydantic import ValidationError

from app.agents.orchestrator import InvestigationOrchestrator
from app.agents.schemas import Action, CaseCategory, InvestigationRequest, ToolName
from app.api.routes.investigations import get_orchestrator
from app.config import Settings, get_settings
from app.errors import ServiceError
from app.llm.groq import GroqProvider
from app.main import app
from app.rag.schemas import PolicyCategory, RetrievalHit, RetrievalResponse

FIXTURE = Path(__file__).resolve().parents[1] / "examples" / "day06_delayed_shipment.json"
ACTIONS = {
    "DELAYED_SHIPMENT": "CHECK_CARRIER_STATUS",
    "DELIVERED_NOT_RECEIVED": "REQUEST_CARRIER_INVESTIGATION",
    "INCORRECT_OR_DAMAGED_PRODUCT": "REQUEST_PRODUCT_EVIDENCE",
}


def make_request(category="DELAYED_SHIPMENT"):
    payload = json.loads(FIXTURE.read_text())
    payload["category"] = category
    if category != "DELAYED_SHIPMENT":
        payload["description"] = ("Customer reports a delivered shipment was not received."
                                  if category == "DELIVERED_NOT_RECEIVED"
                                  else "Customer reports receiving a damaged item.")
        payload["snapshot"]["order"]["status"] = "DELIVERED"
        shipment = payload["snapshot"]["shipments"][0]
        shipment["status"] = "DELIVERED"
        shipment["deliveredAt"] = "2026-12-15T15:00:00Z"
        shipment["deliveryEvidence"] = "Synthetic carrier proof: left at reception."
        shipment["events"][0]["eventType"] = "DELIVERED"
        shipment["events"][0]["occurredAt"] = "2026-12-15T15:00:00Z"
    return payload


def make_hit(category):
    return RetrievalHit(chunk_id=uuid4(), policy_id=uuid4(), policy_code="TEST_POLICY",
                        policy_version=1, title="Synthetic policy", category=category,
                        chunk_index=0, text="Verify supporting evidence before recommending manual follow-up.",
                        cosine_score=0.9, bm25_score=2.0, rrf_score=0.02, dense_rank=1, lexical_rank=1)


class FakePolicyService:
    """Only a test double; production uses PolicyService and PostgreSQL."""
    def __init__(self, hits):
        self.hits = hits
        self.queries = []

    def retrieve(self, request):
        self.queries.append(request)
        return RetrievalResponse(query=request.query, candidate_count=len(self.hits), results=self.hits)


class AgentsTests(unittest.TestCase):
    def orchestrator(self, category="DELAYED_SHIPMENT", *, classify_as=None, selected_tools=None,
                     hits=None, modify_draft=None, rate_limited=False, fail_resolution=False):
        self.calls = []
        if selected_tools is None:
            selected_tools = ["order"]
        policy_service = FakePolicyService(hits if hits is not None else [make_hit(PolicyCategory(category))])

        def handler(request):
            body = json.loads(request.content)
            schema = body["response_format"]["json_schema"]["schema"]
            self.assertTrue(body["response_format"]["json_schema"]["strict"])
            self.assertEqual(set(schema["required"]), set(schema["properties"]))
            self.assertFalse(schema["additionalProperties"])
            name = body["response_format"]["json_schema"]["name"]
            inputs = json.loads(body["messages"][1]["content"])
            self.calls.append((name, inputs))
            if rate_limited or (fail_resolution and name == "ResolutionDraft"):
                return httpx.Response(429)
            if name == "ClassificationDraft":
                result = {"category": classify_as or category, "summary": "Synthetic classification",
                          "selected_tools": selected_tools}
            else:
                result = {
                    "action": ACTIONS[category], "summary": "Request verification",
                    "rationale": "The supplied shipment or item records and retrieved policy justify follow-up.",
                    "evidence_ids": [f["id"] for f in inputs["evidence"]],
                    "policy_chunk_ids": [p["chunk_id"] for p in inputs["policies"]],
                    "missing_information": ["Independent confirmation still required."],
                }
                if modify_draft:
                    modify_draft(result)
            return httpx.Response(200, json={"choices": [{"finish_reason": "stop",
                "message": {"content": json.dumps(result)}}]})

        provider = GroqProvider(Settings(groq_api_key="test-key"), httpx.MockTransport(handler))
        return InvestigationOrchestrator(provider, policy_service), policy_service

    def test_delayed_happy_path_two_calls_four_stages(self):
        orchestrator, policies = self.orchestrator()
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.CHECK_CARRIER_STATUS)
        self.assertEqual(result.llm_calls, 2)
        self.assertEqual([s.agent for s in result.trace],
                         ["classification", "order_investigation", "policy_retrieval", "resolution"])
        self.assertEqual(result.evidence.snapshot_source, "SUPPLIED_SNAPSHOT")
        self.assertTrue(result.requires_human_approval)
        self.assertEqual(result.guardrail_reasons, [])
        self.assertIn(ToolName.SHIPMENT_EVENTS, result.evidence.executed_tools)
        self.assertIn("past the expected", policies.queries[0].query)
        self.assertEqual(policies.queries[0].category, PolicyCategory.DELAYED_SHIPMENT)
        self.assertTrue(result.recommendation.policy_chunk_ids)
        self.assertNotIn("SYNTHETIC-CUSTOMER", json.dumps(self.calls))
        self.assertNotIn("SYNTHETIC-TRACK", json.dumps(self.calls))

    def test_model_unverified_prose_not_published(self):
        orchestrator, _ = self.orchestrator(modify_draft=lambda draft:
            draft.update(summary="Refund executed", rationale="December 14 is after December 15",
                         missing_information=["Invented carrier detail"]))
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.CHECK_CARRIER_STATUS)
        self.assertNotIn("Refund executed", result.recommendation.summary)
        self.assertNotIn("December 14", result.recommendation.rationale)
        self.assertIn("As of", result.recommendation.rationale)
        self.assertNotIn("Invented carrier detail", result.recommendation.missing_information)

    def test_other_two_categories_normal_result(self):
        for category in ["DELIVERED_NOT_RECEIVED", "INCORRECT_OR_DAMAGED_PRODUCT"]:
            with self.subTest(category=category):
                orchestrator, _ = self.orchestrator(category)
                result = orchestrator.run(InvestigationRequest.model_validate(make_request(category)))
                self.assertEqual(result.recommendation.action.value, ACTIONS[category])
                self.assertEqual(result.llm_calls, 2)
                self.assertIn(ToolName.DELIVERY_EVIDENCE if category == "DELIVERED_NOT_RECEIVED"
                              else ToolName.ITEMS, result.evidence.executed_tools)

    def test_optional_tool_selected_and_mandatory_tools_preserved(self):
        orchestrator, _ = self.orchestrator(selected_tools=["items"])
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertIn(ToolName.ITEMS, result.evidence.executed_tools)
        self.assertIn(ToolName.ORDER, result.evidence.executed_tools)
        self.assertIn(ToolName.SHIPMENT_EVENTS, result.evidence.executed_tools)

    def test_category_disagreement_abstains_without_resolution_call(self):
        orchestrator, _ = self.orchestrator(classify_as="DELIVERED_NOT_RECEIVED")
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertEqual(result.category, CaseCategory.DELAYED_SHIPMENT)
        self.assertEqual(result.llm_calls, 1)
        self.assertEqual(result.recommendation.source, "GUARDRAIL")

    def test_missing_shipment_events_abstains(self):
        payload = make_request()
        payload["snapshot"]["shipments"][0]["events"] = []
        orchestrator, _ = self.orchestrator()
        result = orchestrator.run(InvestigationRequest.model_validate(payload))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertEqual(result.llm_calls, 1)
        self.assertTrue(any("Tracking history" in b for b in result.guardrail_reasons))

    def test_disputed_delivery_missing_proof_abstains(self):
        category = "DELIVERED_NOT_RECEIVED"
        payload = make_request(category)
        payload["snapshot"]["shipments"][0]["deliveryEvidence"] = None
        orchestrator, _ = self.orchestrator(category)
        result = orchestrator.run(InvestigationRequest.model_validate(payload))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertEqual(result.llm_calls, 1)

    def test_no_category_specific_policy_abstains(self):
        orchestrator, _ = self.orchestrator(hits=[make_hit(PolicyCategory.GENERAL),
                                                 make_hit(PolicyCategory.DELIVERED_NOT_RECEIVED)])
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.llm_calls, 1)
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertEqual([p.category for p in result.policies], [PolicyCategory.GENERAL])

    def test_fabricated_policy_reference_falls_back(self):
        orchestrator, _ = self.orchestrator(modify_draft=lambda r: r.update(policy_chunk_ids=[str(uuid4())]))
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertEqual(result.llm_calls, 2)
        self.assertIn("Model cited an unknown policy chunk identifier.", result.guardrail_reasons)
        self.assertTrue(set(result.recommendation.policy_chunk_ids).issubset(
            {str(p.chunk_id) for p in result.policies}))

    def test_fabricated_evidence_reference_falls_back(self):
        orchestrator, _ = self.orchestrator(modify_draft=lambda r: r.update(evidence_ids=["E999"]))
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertTrue(any("unknown evidence" in x for x in result.guardrail_reasons))

    def test_wrong_allowed_action_for_category_falls_back(self):
        orchestrator, _ = self.orchestrator(modify_draft=lambda r: r.update(action="REQUEST_PRODUCT_EVIDENCE"))
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertTrue(any("allowlist" in x for x in result.guardrail_reasons))

    def test_missing_required_citation_abstains(self):
        orchestrator, _ = self.orchestrator(modify_draft=lambda r: r.update(evidence_ids=["E1"]))
        result = orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(result.recommendation.action, Action.MANUAL_REVIEW)
        self.assertTrue(any("required evidence" in x for x in result.guardrail_reasons))

    def test_invalid_tool_output_is_provider_error_not_executed(self):
        orchestrator, policies = self.orchestrator(selected_tools=["delete_order"])
        with self.assertRaises(ServiceError) as caught:
            orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(caught.exception.status_code, 502)
        self.assertEqual(len(self.calls), 1)
        self.assertEqual(policies.queries, [])

    def test_provider_failure_propagates_no_mock(self):
        orchestrator, policies = self.orchestrator(rate_limited=True)
        with self.assertRaises(ServiceError) as caught:
            orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(caught.exception.status_code, 429)
        self.assertEqual(policies.queries, [])
        orchestrator, _ = self.orchestrator(fail_resolution=True)
        with self.assertRaises(ServiceError) as caught:
            orchestrator.run(InvestigationRequest.model_validate(make_request()))
        self.assertEqual(caught.exception.status_code, 429)
        self.assertEqual(len(self.calls), 2)

    def test_snapshot_scope_and_duplicate_ids(self):
        payload = make_request()
        payload["order_id"] = str(uuid4())
        with self.assertRaises(ValidationError):
            InvestigationRequest.model_validate(payload)
        payload = make_request()
        payload["snapshot"]["items"].append(deepcopy(payload["snapshot"]["items"][0]))
        with self.assertRaises(ValidationError):
            InvestigationRequest.model_validate(payload)

    def test_investigation_endpoint_authorization_validation_and_success(self):
        orchestrator, _ = self.orchestrator()
        app.dependency_overrides[get_settings] = lambda: Settings(internal_secret="z"*40)
        app.dependency_overrides[get_orchestrator] = lambda: orchestrator
        client = TestClient(app)
        path = "/internal/v1/investigations"
        try:
            self.assertEqual(client.post(path, json=make_request()).status_code, 401)
            self.assertEqual(len(self.calls), 0)
            headers = {"X-Internal-Service-Secret": "z"*40}
            payload = make_request()
            payload["order_id"] = str(uuid4())
            self.assertEqual(client.post(path, json=payload, headers=headers).status_code, 422)
            self.assertEqual(len(self.calls), 0)
            response = client.post(path, json=make_request(), headers=headers)
            self.assertEqual(response.status_code, 200, response.text)
            self.assertEqual(response.json()["llm_calls"], 2)
            self.assertEqual(response.json()["recommendation"]["action"], "CHECK_CARRIER_STATUS")
        finally:
            app.dependency_overrides.clear()
