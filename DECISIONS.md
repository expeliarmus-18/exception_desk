# Decisions
- Java 21 and Spring Boot 3.5.16 retained from source POM; resolve dependencies locally before treating as verified. Maven wrapper distribution changed to 3.9.11.
- Python 3.11 isolated environment; Day 1 minimal dependencies, RAG dependencies added on Day 5.
- PostgreSQL JSONB normalized embeddings, exact cosine + BM25 + RRF. No pgvector installation requirement; separate DB roles/schemas planned.
- Groq Free, openai/gpt-oss-20b, mock default until explicitly configured. Published quota checked 2026-12-17: 10 RPM, 100 RPD, 8K TPM, 200K TPD. Account limits may differ. No paid upgrade. https://console.groq.com/docs/rate-limits
- Custom orchestrator, two planned LLM calls, no native tool calling in same strict structured-output request. Java validates tool requests.
- Seeded demo accounts with environment-supplied passwords; no public privileged registration.
- Markdown/plain text policy upload first; no PDF ingestion requirement in MVP.
- Day 1 health-only services; auth, DB and workflow deferred to subsequent scheduled phases.
