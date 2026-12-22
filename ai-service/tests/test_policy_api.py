import unittest
from fastapi.testclient import TestClient

from app.api.routes.policies import get_policy_service
from app.config import Settings, get_settings
from app.main import app
from app.rag.service import PolicyService
from test_rag import FakeRepository, FakeEmbedder


class PolicyApiTests(unittest.TestCase):
    def setUp(self):
        self.service = PolicyService(FakeRepository(), FakeEmbedder())
        app.dependency_overrides[get_settings] = lambda: Settings(internal_secret="x" * 40)
        app.dependency_overrides[get_policy_service] = lambda: self.service
        self.client = TestClient(app)
        self.headers = {"X-Internal-Service-Secret": "x" * 40}

    def tearDown(self):
        app.dependency_overrides.clear()

    def test_ingest_replay_conflict_and_retrieve(self):
        payload = {"code": "TEST_SHIP", "version": 1, "title": "Shipping",
                   "category": "DELAYED_SHIPMENT", "content": "Check delayed shipment tracking."}
        first = self.client.post("/internal/v1/policies", json=payload, headers=self.headers)
        self.assertEqual(first.status_code, 201, first.text)
        again = self.client.post("/internal/v1/policies", json=payload, headers=self.headers)
        self.assertEqual(again.status_code, 200, again.text)
        self.assertEqual(first.json()["id"], again.json()["id"])
        changed = self.client.post("/internal/v1/policies", json={**payload, "content": "Changed"},
                                   headers=self.headers)
        self.assertEqual(changed.status_code, 409)
        hits = self.client.post("/internal/v1/policies/retrieve",
                                json={"query": "delayed shipment", "category": "DELAYED_SHIPMENT", "top_k": 2},
                                headers=self.headers)
        self.assertEqual(hits.status_code, 200, hits.text)
        self.assertEqual(hits.json()["results"][0]["policy_code"], "TEST_SHIP")
        self.assertEqual(hits.json()["results"][0]["policy_version"], 1)
