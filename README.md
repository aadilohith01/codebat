# CodeBat — Java AI Agent & Coding Practice Chatbot

**Live Demo:** https://codebat-java-ai.onrender.com  
*(Hosted on Render's free tier — initial request may take ~30–50 seconds if the container is waking from sleep. Health check: `https://codebat-java-ai.onrender.com/api/health`.)*

CodeBat is a full-stack **Java 25 + Browser Web App** combining a multi-agent ReAct AI chatbot with an isolated Java coding sandbox, progressive hints, code complexity review, learner mastery analytics, and an Instructor Authoring Studio.

---

## Key Features
- **Interactive Coding Workspace**: 8 curated Java problems across Arrays, Strings, HashMap, Stack, Dynamic Programming, Searching, and Fundamentals, with a line-numbered code editor, draft autosave, and bookmarking.
- **Isolated Java Sandbox Judge**: Compiles and runs learner submissions in temporary directories inside separate `-Xmx64m` JVM processes with a 4-second timeout and static security checks (blocking `Runtime`, `ProcessBuilder`, `java.io.File`, `java.nio.file`, `java.net.*`, reflection, and `System.exit`).
- **Multi-Agent ReAct AI Chatbot**:
  - `TutorChatAgent`: Conversational Java mentor with progressive Level 1–3 hints and an **Assessment Guardrail** toggle that prevents full-solution spoilers.
  - `CodeReviewerAgent`: Analyzes submissions for Big-O time/space complexity, null/empty-input guards, and compiler errors.
  - `StudyCoachAgent`: Tracks topic mastery and recommends the next problem.
  - `InstructorAuthorAgent`: Drafts problem statements, starter code, and test cases for human-in-the-loop review.
  - **Inspectable Agent Trace**: Expand any chatbot reply to view the exact `Thought -> Tool Call -> Observation` steps (`get_problem_context`, `inspect_learner_code`, `run_java_sandbox`, `get_progressive_hint`, `recommend_next_problem`, `draft_problem_blueprint`).
- **Flexible LLM Providers**: Works **100% offline** out of the box (`LOCAL` mode), or connects to **Google Gemini**, **OpenAI-compatible**, or **local Ollama** via environment variables or the in-browser AI Settings modal.
- **Instructor Studio & Audit Trail**: AI-assisted problem drafting, manual review & publish workflow, cohort pass-rate stats, and security audit logs.

---

## Demo Accounts (No Password Required)
Use the top-right user switcher in the web UI:
- **Alex Rivera (`alex`, `LEARNER`)** — Solve problems, run visible/hidden tests, use the AI Tutor Chatbot, and track topic mastery.
- **Prof. Maya Lin (`prof_maya`, `INSTRUCTOR`)** — Open **Instructor Studio** to draft/publish new problems and inspect cohort analytics & audit logs.

---

## Project Structure
```text
src/
  main/java/com/codebat/
    Main.java                   # Entrypoint (port, host, service wiring)
    agent/                      # LlmClient, ToolRegistry, AgentOrchestrator
    judge/JavaSandboxJudge.java # Static security checks + isolated JVM runner
    model/Models.java           # Domain records
    server/CodeBatServer.java   # Embedded JDK HttpServer & REST API
    store/DataStore.java        # Thread-safe JSON persistence (data/codebat-db.json)
    util/JsonUtil.java          # Zero-dependency JSON parser & serializer
  test/java/com/codebat/
    CodeBatSelfTest.java        # Unit & integration test suite
web/                            # Browser SPA (index.html, styles.css, app.js)
Dockerfile                      # JDK 25 non-root container build
docker-compose.yml              # Local container setup with /app/data volume
render.yaml                     # Render Blueprint deployment config
run.ps1 / run.bat               # Windows local launcher
```

---

## REST API Overview
- `GET /api/health` — Server status, Java version, active LLM config, and registered tools
- `GET /api/problems?topic=&difficulty=&search=` — Filterable problem catalog
- `GET /api/problems/{id}` — Problem details and visible sample test cases
- `POST /api/submissions` — Compile & run Java code (`runHidden: false` for samples, `true` for full grading)
- `POST /api/submissions/{id}/feedback` — Generate structured `CodeReviewerAgent` feedback
- `POST /api/chat` — Send a message to the Multi-Agent Chatbot and receive reply + ReAct trace
- `POST /api/instructor/draft-ai` & `POST /api/instructor/problems` — AI problem drafting & publishing
- `GET /api/analytics/progress` & `GET /api/instructor/analytics` — Learner mastery & cohort stats

---

## Run Locally (Windows, Zero External Dependencies)
Requires **JDK 25**:
```powershell
.\run.ps1
```
Then open **http://localhost:8080** in your browser.

### Run Self-Tests
```powershell
mkdir -p out/main, out/test
javac -encoding UTF-8 -d out/main (Get-ChildItem src\main\java -Recurse -Filter *.java | ForEach-Object FullName)
javac -encoding UTF-8 -cp out/main -d out/test (Get-ChildItem src\test\java -Recurse -Filter *.java | ForEach-Object FullName)
java -cp "out/main;out/test" com.codebat.CodeBatSelfTest
```

---

## Deploy

### 1. Deploy to Render (Blueprint via `render.yaml`)
1. Push this project to a GitHub repository.
2. In Render, choose **New + -> Blueprint** and select your repository ([render.yaml](render.yaml) + [Dockerfile](Dockerfile) are pre-configured).
3. Optionally set `GEMINI_API_KEY` or `OPENAI_API_KEY` in the Render service environment settings (or leave blank to use `LOCAL` AI mode).

### 2. Deploy with Docker Compose
```bash
docker compose up -d --build
```
Open `http://localhost:8080`. Data persists in the `codebat_data` volume (`/app/data`).

### 3. Deploy to Railway or Fly.io
- Both platforms auto-detect [Dockerfile](Dockerfile), inject `PORT`, and `Main.java` automatically binds `0.0.0.0:$PORT`.
- Mount a persistent volume at `/app/data` if you want `data/codebat-db.json` preserved across redeploys.

### 4. Deploy on an Ubuntu VPS (JDK 25 + Nginx)
```bash
mkdir -p out/main
javac -encoding UTF-8 -d out/main $(find src/main/java -name "*.java")
CODEBAT_HOST=127.0.0.1 CODEBAT_PORT=8080 java -cp out/main com.codebat.Main
```
Reverse-proxy `https://yourdomain.com` -> `http://127.0.0.1:8080` using Nginx or Caddy.
