# ExceptionDesk
Agentic AI business exception management. Day 8 adds a React operations workspace to the Day 7 real FastAPI four-agent service, durable attempts, and human approval.

For frontend and combined live verification, see [Day 8 setup](DAY08_SETUP.md). For full integration and package reorganization, see [Day 7 setup](DAY07_SETUP.md). For agent setup, see [Day 6 setup](DAY06_SETUP.md). For AI setup, see [Day 5 setup](DAY05_SETUP.md). For workflow (including required idempotency headers), see [Day 4 setup](DAY04_SETUP.md). For historical setup of the business domain and synthetic fixtures, see [Day 3 setup](DAY03_SETUP.md).

## Windows setup (PowerShell, separate terminals)
- Backend: follow [Day 2 setup](DAY02_SETUP.md) for PostgreSQL roles/schema, environment configuration, migration, authentication and tests. Start with `. .\scripts\day02-env.ps1` from root, then `cd backend; .\mvnw.cmd spring-boot:run`.
- AI: `cd ai-service; py -3.12 -m venv .desk; .\.desk\Scripts\python.exe -m pip install -r requirements.txt; .\.desk\Scripts\python.exe -m pytest; .\.desk\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000`
- Frontend: `cd frontend; npm ci; npm test; npm run build; npm run dev`

Health: http://localhost:8080/api/health and http://localhost:8000/health. Swagger: http://localhost:8080/swagger-ui/index.html. Frontend: http://localhost:5173. Use Node 22.12+ or compatible Node 20.19+. Commit the generated package-lock.json. Never commit .env or real secrets.

See [API contract](API_CONTRACT.md), [architecture](ARCHITECTURE.md), [project state](PROJECT_STATE.md), [decisions](DECISIONS.md) and [handoff](HANDOFF.md).
