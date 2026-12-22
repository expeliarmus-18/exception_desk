import math
from functools import lru_cache
from threading import Lock

from app.errors import ServiceError

MODEL_NAME = "BAAI/bge-small-en-v1.5"
DIMENSION = 384
QUERY_PREFIX = "Represent this sentence for searching relevant passages: "


def normalize(vector: list[float], dimension: int = DIMENSION) -> list[float]:
    if len(vector) != dimension or not all(math.isfinite(v) for v in vector):
        raise ValueError("Invalid embedding dimension or value")
    norm = math.sqrt(sum(v * v for v in vector))
    if not math.isfinite(norm) or norm <= 0:
        raise ValueError("Invalid embedding norm")
    return [float(v / norm) for v in vector]


class BgeEmbedder:
    model_name = MODEL_NAME

    def __init__(self):
        self._model = None
        self._lock = Lock()

    def encode(self, texts: list[str], *, query: bool = False) -> list[list[float]]:
        if not texts:
            return []
        try:
            # Lazy import/load keeps liveness independent of model downloads.
            from sentence_transformers import SentenceTransformer

            with self._lock:
                if self._model is None:
                    self._model = SentenceTransformer(MODEL_NAME, device="cpu")
                inputs = [QUERY_PREFIX + text for text in texts] if query else texts
                values = self._model.encode(inputs, batch_size=16, show_progress_bar=False,
                                            normalize_embeddings=True, convert_to_numpy=True)
                return [normalize(row.tolist()) for row in values]
        except Exception as exc:
            raise ServiceError(503, "Embedding model unavailable; check the local model cache and dependencies") from exc


@lru_cache
def get_embedder() -> BgeEmbedder:
    return BgeEmbedder()
