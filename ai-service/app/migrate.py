"""Run once (and after future migrations): python -m app.migrate"""
import hashlib
from pathlib import Path
from app.config import get_settings
from app.db import connection
from app.errors import ServiceError


def migrate():
    migrations = Path(__file__).resolve().parents[1] / "sql"
    with connection(get_settings()) as conn:
        # Prevent two deploy processes executing DDL at the same time.
        conn.execute("SELECT pg_advisory_xact_lock(19370521)")
        conn.execute("""
            CREATE TABLE IF NOT EXISTS ai.schema_migrations (
                name text PRIMARY KEY, checksum char(64) NOT NULL, applied_at timestamptz NOT NULL DEFAULT now()
            )
        """)
        for path in sorted(migrations.glob("*.sql")):
            raw = path.read_bytes()
            # Git can convert CRLF on Windows; canonicalize line endings for
            # stable checksums between Windows, Linux and the eventual Docker image.
            sql = raw.decode("utf-8").replace("\r\n", "\n")
            checksum = hashlib.sha256(sql.encode("utf-8")).hexdigest()
            stored = conn.execute("SELECT checksum FROM ai.schema_migrations WHERE name=%s", (path.name,)).fetchone()
            if stored:
                if stored["checksum"] != checksum:
                    raise RuntimeError(f"Applied migration changed: {path.name}")
                continue
            conn.execute(sql)
            conn.execute("INSERT INTO ai.schema_migrations(name, checksum) VALUES (%s,%s)", (path.name, checksum))
            print(f"Applied {path.name}")
    print("AI schema migrations complete")


if __name__ == "__main__":
    try:
        migrate()
    except ServiceError as exc:
        raise SystemExit(exc.detail)
