import unittest
from fastapi.testclient import TestClient
from app.config import Settings, get_settings
from app.main import app


class InternalApiTests(unittest.TestCase):
    def setUp(self):
        app.dependency_overrides[get_settings] = lambda: Settings(internal_secret="t" * 40)
        self.client = TestClient(app)

    def tearDown(self):
        app.dependency_overrides.clear()

    def test_health_is_public(self):
        self.assertEqual(self.client.get("/health").status_code, 200)

    def test_all_internal_endpoints_reject_missing_or_wrong_secret(self):
        for method, path in [("GET", "/internal/v1/policies"), ("POST", "/internal/v1/policies"),
                             ("POST", "/internal/v1/policies/retrieve"), ("POST", "/internal/v1/llm/check")]:
            with self.subTest(method=method, path=path):
                self.assertEqual(self.client.request(method, path, json={}).status_code, 401)
                self.assertEqual(self.client.request(method, path, json={}, headers={
                    "X-Internal-Service-Secret": "wrong"}).status_code, 401)

    def test_valid_secret_but_missing_key(self):
        response = self.client.post("/internal/v1/llm/check", headers={"X-Internal-Service-Secret": "t" * 40})
        self.assertEqual(response.status_code, 503)

    def test_missing_configuration_fails_closed(self):
        app.dependency_overrides[get_settings] = lambda: Settings()
        self.assertEqual(self.client.get("/internal/v1/policies").status_code, 503)

    def test_invalid_body_validated_after_auth(self):
        response = self.client.post("/internal/v1/policies/retrieve",
                                    json={"query": " ", "top_k": 99},
                                    headers={"X-Internal-Service-Secret": "t" * 40})
        self.assertEqual(response.status_code, 422)
