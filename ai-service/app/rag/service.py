import hashlib

from app.errors import ServiceError
from app.rag.chunking import split_text
from app.rag.embeddings import BgeEmbedder, normalize
from app.rag.repository import PolicyRepository
from app.rag.retrieval import hybrid_rank
from app.rag.schemas import PolicyCreate, PolicySummary, RetrieveRequest, RetrievalResponse


class PolicyService:
    def __init__(self, repository: PolicyRepository, embedder: BgeEmbedder):
        self.repository = repository
        self.embedder = embedder

    def ingest(self, request: PolicyCreate) -> tuple[PolicySummary, bool]:
        digest = hashlib.sha256(request.content.encode("utf-8")).hexdigest()
        existing = self.repository.existing(request.code, request.version)
        if existing:
            self.repository.check_same(existing, request, digest)
            return existing, False

        chunks = split_text(request.content)
        if not chunks:
            raise ServiceError(422, "Policy content has no usable text")
        vectors = self.embedder.encode(chunks)
        if len(vectors) != len(chunks):
            raise ServiceError(503, "Embedding model returned the wrong number of vectors")
        try:
            vectors = [normalize(v) for v in vectors]
        except ValueError as exc:
            raise ServiceError(503, "Embedding model returned an invalid vector") from exc

        # No DB transaction stays open during a model download or embedding.
        return self.repository.insert(request, digest, chunks, vectors)

    def retrieve(self, request: RetrieveRequest) -> RetrievalResponse:
        candidates = self.repository.candidates(request.category)
        if not candidates:
            return RetrievalResponse(query=request.query, candidate_count=0, results=[])
        vectors = self.embedder.encode([request.query], query=True)
        if len(vectors) != 1:
            raise ServiceError(503, "Embedding model returned an invalid query vector")
        try:
            results = hybrid_rank(request.query, vectors[0], candidates, request.top_k)
        except ValueError as exc:
            raise ServiceError(503, "Invalid or incompatible stored embedding; check the corpus") from exc
        return RetrievalResponse(query=request.query, candidate_count=len(candidates), results=results)
