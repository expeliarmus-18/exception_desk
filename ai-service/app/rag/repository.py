from dataclasses import dataclass
from uuid import UUID, uuid4, uuid5

from app.config import Settings
from app.db import connection
from app.errors import ServiceError
from app.rag.embeddings import MODEL_NAME
from app.rag.schemas import PolicyCategory, PolicyCreate, PolicySummary

MAX_CANDIDATES = 2000

SUMMARY_SQL = """
    SELECT d.id, d.code, d.version, d.title, d.category, d.content_sha256,
           d.embedding_model, d.created_at,
           (SELECT count(*) FROM ai.policy_chunks c WHERE c.policy_id=d.id) AS chunk_count
    FROM ai.policy_documents d
"""


@dataclass(frozen=True)
class Candidate:
    chunk_id: UUID
    policy_id: UUID
    policy_code: str
    policy_version: int
    title: str
    category: PolicyCategory
    chunk_index: int
    text: str
    embedding: list[float]


class PolicyRepository:
    def __init__(self, settings: Settings):
        self.settings = settings

    @staticmethod
    def _existing(conn, code: str, version: int) -> PolicySummary | None:
        row = conn.execute(SUMMARY_SQL + " WHERE d.code=%s AND d.version=%s",
                           (code, version)).fetchone()
        return PolicySummary.model_validate(row) if row else None

    def existing(self, code: str, version: int) -> PolicySummary | None:
        with connection(self.settings) as conn:
            return self._existing(conn, code, version)

    @staticmethod
    def check_same(existing: PolicySummary, request: PolicyCreate, digest: str) -> None:
        if (existing.content_sha256 != digest or existing.title != request.title
                or existing.category != request.category or existing.embedding_model != MODEL_NAME):
            raise ServiceError(409, "Policy code/version already exists with different content or metadata; create a new version")

    def insert(self, request: PolicyCreate, digest: str,
               chunks: list[str], embeddings: list[list[float]]) -> tuple[PolicySummary, bool]:
        from psycopg.types.json import Jsonb

        with connection(self.settings) as conn:
            doc_id = uuid4()
            row = conn.execute("""
                INSERT INTO ai.policy_documents(id, code, version, title, category, content, content_sha256, embedding_model)
                VALUES (%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT (code,version) DO NOTHING RETURNING id
                """, (doc_id, request.code, request.version, request.title, request.category.value,
                      request.content, digest, MODEL_NAME)).fetchone()
            if row is None:
                # Unique constraint resolves concurrent inserts; the other transaction
                # commits document and chunks together before this lookup.
                existing = self._existing(conn, request.code, request.version)
                if existing is None:
                    raise ServiceError(503, "Policy write conflict; retry")
                self.check_same(existing, request, digest)
                return existing, False

            with conn.cursor() as cur:
                cur.executemany("""
                    INSERT INTO ai.policy_chunks(id,policy_id,chunk_index,text,embedding)
                    VALUES (%s,%s,%s,%s,%s)
                    """, [(uuid5(doc_id, str(index)), doc_id, index, chunk, Jsonb(vector))
                          for index, (chunk, vector) in enumerate(zip(chunks, embeddings, strict=True))])
            result = self._existing(conn, request.code, request.version)
            if result is None:
                raise ServiceError(503, "Policy storage failed")
            return result, True

    def list_policies(self, page: int, size: int) -> list[PolicySummary]:
        with connection(self.settings) as conn:
            rows = conn.execute(SUMMARY_SQL + " ORDER BY d.code,d.version DESC LIMIT %s OFFSET %s",
                                (size, page * size)).fetchall()
            return [PolicySummary.model_validate(row) for row in rows]

    def candidates(self, category: PolicyCategory | None) -> list[Candidate]:
        # Identify latest versions FIRST. Never fall back to an older version if
        # the active version changed category or embedding model.
        sql = """
            WITH latest AS (
                SELECT DISTINCT ON (code) id,code,version,title,category,embedding_model
                FROM ai.policy_documents ORDER BY code,version DESC
            )
            SELECT c.id AS chunk_id, d.id AS policy_id,d.code AS policy_code,d.version AS policy_version,
                   d.title,d.category,c.chunk_index,c.text,c.embedding
            FROM latest d JOIN ai.policy_chunks c ON c.policy_id=d.id
            WHERE d.embedding_model=%s
        """
        params: list = [MODEL_NAME]
        if category is not None:
            sql += " AND d.category IN (%s,'GENERAL')"
            params.append(category.value)
        sql += " ORDER BY d.code,c.chunk_index LIMIT %s"
        params.append(MAX_CANDIDATES + 1)
        with connection(self.settings) as conn:
            rows = conn.execute(sql, params).fetchall()
        if len(rows) > MAX_CANDIDATES:
            raise ServiceError(503, "Policy corpus exceeds the exact-search MVP limit; narrow the scope or migrate to vector indexing")
        return [Candidate(**{**row, "category": PolicyCategory(row["category"])}) for row in rows]
