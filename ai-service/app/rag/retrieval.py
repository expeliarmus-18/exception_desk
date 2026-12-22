from collections import Counter
import math
import re

from app.rag.embeddings import normalize
from app.rag.repository import Candidate
from app.rag.schemas import RetrievalHit


def tokenize(text: str) -> list[str]:
    return re.findall(r"\b\w+\b", text.casefold())


def bm25_scores(query: str, documents: list[str], k1: float = 1.5, b: float = 0.75) -> list[float]:
    """Standard positive-IDF BM25, small corpus implementation."""
    if not documents:
        return []
    counts = [Counter(tokenize(text)) for text in documents]
    lengths = [sum(c.values()) for c in counts]
    avg = sum(lengths) / len(lengths) or 1.0
    terms = set(tokenize(query))
    scores = [0.0] * len(counts)
    for term in terms:
        df = sum(term in c for c in counts)
        if not df:
            continue
        idf = math.log(1 + (len(counts) - df + 0.5) / (df + 0.5))
        for index, counter in enumerate(counts):
            tf = counter[term]
            if tf:
                scores[index] += idf * tf * (k1 + 1) / (tf + k1 * (1 - b + b * lengths[index] / avg))
    return scores


def hybrid_rank(query: str, query_vector: list[float], candidates: list[Candidate], top_k: int) -> list[RetrievalHit]:
    if not candidates:
        return []
    q = normalize(query_vector)
    cosine = [sum(a * b for a, b in zip(q, normalize(c.embedding), strict=True)) for c in candidates]
    lexical = bm25_scores(query, [c.text for c in candidates])
    depth = max(20, top_k * 4)

    def ranks(scores: list[float]) -> dict[int, int]:
        # Stable UUID tie-breaker keeps repeated ranking deterministic.
        ordered = sorted((i for i, score in enumerate(scores) if score > 0),
                         key=lambda i: (-scores[i], str(candidates[i].chunk_id)))[:depth]
        return {i: rank for rank, i in enumerate(ordered, start=1)}

    dense_ranks, lexical_ranks = ranks(cosine), ranks(lexical)
    fused = {
        i: (1 / (60 + dense_ranks[i]) if i in dense_ranks else 0.0)
        + (1 / (60 + lexical_ranks[i]) if i in lexical_ranks else 0.0)
        for i in dense_ranks.keys() | lexical_ranks.keys()
    }
    order = sorted(fused, key=lambda i: (-fused[i], -cosine[i], str(candidates[i].chunk_id)))[:top_k]
    return [
        RetrievalHit(chunk_id=candidates[i].chunk_id, policy_id=candidates[i].policy_id,
                     policy_code=candidates[i].policy_code, policy_version=candidates[i].policy_version,
                     title=candidates[i].title, category=candidates[i].category,
                     chunk_index=candidates[i].chunk_index, text=candidates[i].text,
                     cosine_score=round(max(-1.0, min(1.0, cosine[i])), 6), bm25_score=round(lexical[i], 6),
                     rrf_score=round(fused[i], 8), dense_rank=dense_ranks.get(i),
                     lexical_rank=lexical_ranks.get(i))
        for i in order
    ]
