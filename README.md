# CodeBat — Java AI Agent & Coding Practice Chatbot

CodeBat is a full-stack **Java 25 + Browser Web App** combining a multi-agent ReAct AI chatbot with an isolated Java coding sandbox, progressive hints, code complexity review, learner mastery analytics, and an Instructor Authoring Studio.

## Architecture
- **Multi-Agent AI Engine (`com.codebat.agent`)**:
  - `TutorChatAgent`: Conversational Java tutor with progressive Level 1/2/3 hints and **Assessment Guardrail** (blocks full-solution spoilers).
  - `CodeReviewerAgent`: Analyzes submissions for Big-O time/space complexity, null/empty-input guards, and compiler errors.
  - `StudyCoachAgent`: Tracks topic mastery and recommends the next problem.
  - `InstructorAuthorAgent`: Drafts problem statements, starter code, and test cases for human-in-the-loop review.
  - `ToolRegistry`: ReAct tools (`get_problem_context`, `inspect_learner_code`, `run_java_sandbox`, `get_progressive_hint`, `recommend_next_problem`, `draft_problem_blueprint`) with inspectable execution traces in the browser UI.
  - `LlmClient`: Works **100% offline** out of the box (`LOCAL`), or connects to **Google Gemini**, **OpenAI-compatible**, or **local Ollama** via environment variables or the in-browser Settings modal.
- **Sandboxed Java Judge (`com.codebat.judge.JavaSandboxJudge`)**:
  - Blocks unsafe APIs (`Runtime`, `ProcessBuilder`, `java.io.File`, `java.nio.file`, `java.net.*`, `System.exit`, reflection).
  - Compiles and executes visible + hidden test cases in an isolated temporary directory and separate JVM (`-Xmx64m`, 4-second timeout).
- **Embedded HTTP Server & Web UI (`com.codebat.server.CodeBatServer`, `web/`)**:
  - Zero external dependencies — runs directly on JDK 25 (`com.sun.net.httpserver.HttpServer` + `java.net.http.HttpClient`).

---

## Run Locally (Windows)
```powershell
.\run.ps1
```
Then open **http://localhost:8080** in your browser.

---

## Deploy

### 1. Deploy with Docker Compose
```bash
docker compose up -d --build
```
Open `http://localhost:8080`. Data persists in the `codebat_data` volume (`/app/data`).

### 2. Deploy to Render (1-Click Blueprint via `render.yaml`)
1. Push this folder to a GitHub repository.
2. In Render, choose **New + -> Blueprint** and select your repository (`render.yaml` is already configured).
3. Optionally set `GEMINI_API_KEY` or `OPENAI_API_KEY` in the Render service environment settings (or leave blank to use `LOCAL` AI mode).

### 3. Deploy to Railway or Fly.io
- Both platforms auto-detect the included `Dockerfile`, inject `PORT`, and `Main.java` automatically binds `0.0.0.0:$PORT`.
- Mount a persistent volume at `/app/data` if you want `data/codebat-db.json` preserved across redeploys.

### 4. Deploy on an Ubuntu VPS (with JDK 25 + Nginx)
```bash
mkdir -p out/main
javac -encoding UTF-8 -d out/main $(find src/main/java -name "*.java")
CODEBAT_HOST=127.0.0.1 CODEBAT_PORT=8080 java -cp out/main com.codebat.Main
```
Reverse-proxy `https://yourdomain.com` -> `http://127.0.0.1:8080` using Nginx or Caddy.
