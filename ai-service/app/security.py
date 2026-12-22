import hmac
from typing import Annotated
from fastapi import Depends, Header, HTTPException

from app.config import Settings, get_settings


def require_internal_secret(
    settings: Annotated[Settings, Depends(get_settings)],
    secret: Annotated[str | None, Header(alias="X-Internal-Service-Secret")] = None,
) -> None:
    expected = settings.internal_secret
    if len(expected.encode("utf-8")) < 32:
        raise HTTPException(503, "Internal service authentication is not configured")
    if not hmac.compare_digest((secret or "").encode("utf-8"), expected.encode("utf-8")):
        raise HTTPException(401, "Invalid internal service credentials")
