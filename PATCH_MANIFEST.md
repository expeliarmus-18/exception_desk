# Day 1 initial scaffold
Extract into a new empty ExceptionDesk root, not the VersionWise repository. All files are new. No deletions or renames required. Do not overwrite existing files without review.
- backend/: Maven scripts, minimal POM, application/health endpoint, configuration, one MVC test.
- ai-service/: minimal FastAPI health endpoint, requirements, pytest configuration and test.
- frontend/: Vite/React shell, plain CSS, package manifest.
- root: .gitignore, .env.example, README and five project tracking documents.
No secrets, generated files, database migrations, real LLM calls or business features. Java/Node builds unverified in authoring environment. Run README commands locally. Commit with `git add .` and `git commit -m "chore: initialize ExceptionDesk foundation"` after successful smoke tests.
