# ExceptionDesk
Agentic AI business exception management. Day 1 scaffold, not a complete application.

## Windows setup (PowerShell, separate terminals)
- Backend: `cd backend; .\mvnw.cmd test; .\mvnw.cmd spring-boot:run`
- AI: `cd ai-service; py -3.11 -m venv .venv; .\.venv\Scripts\python.exe -m pip install -r requirements.txt; .\.venv\Scripts\python.exe -m pytest; .\.venv\Scripts\python.exe -m uvicorn app.main:app --port 8000`
- Frontend: `cd frontend; npm install; npm run build; npm run dev`

Health: http://localhost:8080/api/health and http://localhost:8000/health. Frontend: http://localhost:5173. PostgreSQL is deliberately not required until Day 2. Use Node 22.12+ or a compatible Node 20.19+ release. Commit the generated package-lock.json.
