import json
import unittest
from typing import Literal
import httpx
from pydantic import BaseModel, ConfigDict
from app.config import Settings
from app.errors import ServiceError
from app.llm.groq import GroqProvider


class Example(BaseModel):
    model_config = ConfigDict(extra="forbid")
    status: Literal["ok"]


class ProviderTests(unittest.TestCase):
    def provider(self, handler):
        return GroqProvider(Settings(groq_api_key="synthetic-test-key"),
                            transport=httpx.MockTransport(handler))

    def test_structured_response(self):
        def handler(request):
            self.assertEqual(request.headers["authorization"], "Bearer synthetic-test-key")
            self.assertEqual(request.url.host, "api.groq.com")
            body = json.loads(request.content)
            self.assertTrue(body["response_format"]["json_schema"]["strict"])
            self.assertEqual(body["model"], "openai/gpt-oss-20b")
            return httpx.Response(200, json={"choices": [{"finish_reason": "stop", "message": {"content": '{"status":"ok"}'}}]})
        self.assertEqual(self.provider(handler).generate("System", "Test", Example).status, "ok")

    def test_missing_key(self):
        with self.assertRaises(ServiceError) as caught:
            GroqProvider(Settings()).generate("System", "Test", Example)
        self.assertEqual(caught.exception.status_code, 503)

    def test_rate_limit(self):
        with self.assertRaises(ServiceError) as caught:
            self.provider(lambda _: httpx.Response(429, text="private provider body")).generate("System", "Test", Example)
        self.assertEqual(caught.exception.status_code, 429)
        self.assertNotIn("private provider body", str(caught.exception))

    def test_invalid_provider_credentials(self):
        with self.assertRaises(ServiceError) as caught:
            self.provider(lambda _: httpx.Response(401)).generate("System", "Test", Example)
        self.assertEqual(caught.exception.status_code, 502)

    def test_timeout(self):
        def fail(_):
            raise httpx.ReadTimeout("test timeout")
        with self.assertRaises(ServiceError) as caught:
            self.provider(fail).generate("System", "Test", Example)
        self.assertEqual(caught.exception.status_code, 504)

    def test_invalid_json_schema_and_truncated_generation(self):
        for finish, content in [("stop", '{"status":"bad"}'), ("stop", "not-json"), ("length", '{"status":"ok"}')]:
            with self.subTest(finish=finish, content=content):
                with self.assertRaises(ServiceError) as caught:
                    self.provider(lambda _: httpx.Response(200, json={"choices": [
                        {"finish_reason": finish, "message": {"content": content}}]})).generate("System", "Test", Example)
                self.assertEqual(caught.exception.status_code, 502)
