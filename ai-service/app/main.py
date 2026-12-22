from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from app.api.routes.health import router as health_router
from app.api.routes.policies import router as policy_router
from app.api.routes.llm import router as llm_router
from app.api.routes.investigations import router as investigation_router
from app.errors import ServiceError

app = FastAPI(title="ExceptionDesk AI Service", version="0.6.0")
app.include_router(health_router)
app.include_router(policy_router)
app.include_router(llm_router)
app.include_router(investigation_router)


@app.exception_handler(ServiceError)
def service_error(request: Request, exc: ServiceError):
    return JSONResponse(status_code=exc.status_code, content={"detail": exc.detail})
