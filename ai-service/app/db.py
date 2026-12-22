from contextlib import contextmanager
from app.config import Settings
from app.errors import ServiceError


@contextmanager
def connection(settings: Settings):
    import psycopg
    from psycopg.rows import dict_row

    if not settings.db_password:
        raise ServiceError(503, "AI database credentials are not configured")
    try:
        with psycopg.connect(
            host=settings.db_host, port=settings.db_port, dbname=settings.db_name,
            user=settings.db_user, password=settings.db_password, connect_timeout=5,
            options="-c statement_timeout=15000", row_factory=dict_row,
        ) as conn:
            yield conn
    except psycopg.Error as exc:
        raise ServiceError(503, "AI database unavailable; check credentials and migrations") from exc
