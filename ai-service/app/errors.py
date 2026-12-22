class ServiceError(Exception):
    """Safe error detail. Never put provider responses, credentials or SQL in it."""

    def __init__(self, status_code: int, detail: str):
        super().__init__(detail)
        self.status_code = status_code
        self.detail = detail
