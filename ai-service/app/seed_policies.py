"""Explicit demo seed command; repeated execution preserves versions and chunks."""
from pathlib import Path
from app.config import get_settings
from app.rag.embeddings import get_embedder
from app.rag.repository import PolicyRepository
from app.rag.schemas import PolicyCategory, PolicyCreate
from app.rag.service import PolicyService
from app.errors import ServiceError


def seed():
    service = PolicyService(PolicyRepository(get_settings()), get_embedder())
    directory = Path(__file__).resolve().parents[1] / "policies"
    for category in PolicyCategory:
        content = (directory / f"{category.value}.md").read_text(encoding="utf-8")
        summary, created = service.ingest(PolicyCreate(
            code=f"DEMO_{category.value}", version=1, title=category.value.replace("_", " ").title(),
            category=category, content=content))
        print(f"{summary.code} v{summary.version}: {'created' if created else 'unchanged'}, {summary.chunk_count} chunks")


if __name__ == "__main__":
    try:
        seed()
    except ServiceError as exc:
        raise SystemExit(exc.detail)
