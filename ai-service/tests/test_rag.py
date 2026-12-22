import hashlib
import unittest
from datetime import datetime, timezone
from uuid import uuid4
from pydantic import ValidationError
from app.errors import ServiceError
from app.rag.chunking import split_text
from app.rag.embeddings import DIMENSION, MODEL_NAME, normalize
from app.rag.repository import Candidate, PolicyRepository
from app.rag.retrieval import bm25_scores, hybrid_rank
from app.rag.schemas import PolicyCategory, PolicyCreate, PolicySummary, RetrieveRequest
from app.rag.service import PolicyService


def vector(index: int = 0):
    return [float(i == index) for i in range(DIMENSION)]


def candidate(text, index):
    return Candidate(uuid4(), uuid4(), "TEST", 1, "Synthetic test", PolicyCategory.GENERAL,
                     0, text, vector(index))


class FakeEmbedder:
    """Dependency test double only. Never selected by the application."""
    def __init__(self):
        self.calls = []

    def encode(self, texts, *, query=False):
        self.calls.append((texts, query))
        return [vector() for _ in texts]


class FakeRepository:
    """In-memory repository test double, not a runtime storage option."""
    check_same = staticmethod(PolicyRepository.check_same)

    def __init__(self):
        self.docs = {}
        self.chunks = []
        self.last_category = None

    def existing(self, code, version):
        return self.docs.get((code, version))

    def insert(self, request, digest, chunks, embeddings):
        summary = PolicySummary(id=uuid4(), code=request.code, version=request.version, title=request.title,
                                category=request.category, content_sha256=digest, chunk_count=len(chunks),
                                embedding_model=MODEL_NAME, created_at=datetime.now(timezone.utc))
        self.docs[(request.code, request.version)] = summary
        self.chunks = [Candidate(uuid4(), summary.id, summary.code, summary.version, summary.title,
                                 summary.category, i, text, embedding)
                       for i, (text, embedding) in enumerate(zip(chunks, embeddings))]
        return summary, True

    def candidates(self, category):
        self.last_category = category
        return self.chunks


class RagTests(unittest.TestCase):
    def test_chunking_short_and_blank(self):
        self.assertEqual(split_text("abc"), ["abc"])
        self.assertEqual(split_text("  "), [])

    def test_chunking_long_text_has_bounded_windows_and_overlap(self):
        text = " ".join(f"word{i}" for i in range(400))
        chunks = split_text(text, size=120, overlap=25)
        self.assertGreater(len(chunks), 1)
        self.assertTrue(all(0 < len(c) <= 120 for c in chunks))
        self.assertEqual(set(text.split()), set(" ".join(chunks).split()))
        self.assertTrue(set(chunks[0].split()) & set(chunks[1].split()))

    def test_chunking_no_spaces_terminates(self):
        self.assertTrue(all(len(c) <= 1000 for c in split_text("x" * 5000)))

    def test_normalization_and_invalid_vectors(self):
        self.assertEqual(normalize([3, 4], dimension=2), [0.6, 0.8])
        for invalid in ([0, 0], [float("nan"), 1], [1]):
            with self.assertRaises(ValueError):
                normalize(invalid, dimension=2)

    def test_keyword_ranking(self):
        scores = bm25_scores("delayed shipment", ["delayed shipment delayed", "damaged product"])
        self.assertGreater(scores[0], 0)
        self.assertEqual(scores[1], 0)

    def test_hybrid_fusion_and_citations(self):
        first = candidate("delayed shipment carrier", 0)
        second = candidate("shipment carrier", 1)
        unrelated = candidate("damaged item", 2)
        hits = hybrid_rank("delayed shipment", vector(), [unrelated, second, first], 3)
        self.assertEqual(hits[0].chunk_id, first.chunk_id)
        self.assertEqual(hits[0].policy_version, first.policy_version)
        self.assertIsNotNone(hits[0].dense_rank)
        self.assertIsNotNone(hits[0].lexical_rank)
        self.assertNotIn(unrelated.chunk_id, [h.chunk_id for h in hits])

    def test_empty_retrieval(self):
        service = PolicyService(FakeRepository(), FakeEmbedder())
        result = service.retrieve(RetrieveRequest(query="delay"))
        self.assertEqual(result.results, [])
        self.assertEqual(service.embedder.calls, [])

    def test_ingestion_duplicate_and_conflict(self):
        repo = FakeRepository()
        embedder = FakeEmbedder()
        service = PolicyService(repo, embedder)
        request = PolicyCreate(code="SHIP", version=1, title="Shipping", category="DELAYED_SHIPMENT",
                               content="Delayed shipment: review carrier events.")
        summary, created = service.ingest(request)
        self.assertTrue(created)
        self.assertEqual(summary.content_sha256, hashlib.sha256(request.content.encode()).hexdigest())
        duplicate, created = service.ingest(request)
        self.assertFalse(created)
        self.assertEqual(duplicate.id, summary.id)
        self.assertEqual(len(embedder.calls), 1)
        with self.assertRaises(ServiceError) as caught:
            service.ingest(request.model_copy(update={"content": "Changed policy"}))
        self.assertEqual(caught.exception.status_code, 409)
        newer, created = service.ingest(request.model_copy(update={"version": 2}))
        self.assertTrue(created)
        self.assertNotEqual(newer.id, summary.id)

    def test_service_applies_category_and_query_embedding(self):
        repo = FakeRepository()
        embedder = FakeEmbedder()
        service = PolicyService(repo, embedder)
        service.ingest(PolicyCreate(code="SHIP", version=1, title="Shipping", category="DELAYED_SHIPMENT",
                                    content="Delayed shipment: review carrier events."))
        result = service.retrieve(RetrieveRequest(query="shipment delay", category="DELAYED_SHIPMENT", top_k=1))
        self.assertEqual(repo.last_category, PolicyCategory.DELAYED_SHIPMENT)
        self.assertTrue(embedder.calls[-1][1])
        self.assertEqual(result.candidate_count, 1)
        self.assertEqual(len(result.results), 1)

    def test_validation(self):
        for content in ["", "  "]:
            with self.assertRaises(ValidationError):
                PolicyCreate(code="X", version=1, title="T", category="GENERAL", content=content)
        with self.assertRaises(ValidationError):
            RetrieveRequest(query="a", top_k=11)
