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
  - Blocks unsafe APIs (`Runtime`, `ProcessBuilder`, `java.io.File`, `java.nio.file`, `java.net`, `System.exit`, reflection).
  - Compiles and executes visible + hidden test cases in an isolated temporary directory and separate JVM (`-Xmx64m`, 4-second timeout).
- **Embedded HTTP Server & Web UI (`com.codebat.server.CodeBatServer`, `web/`)**:
  - Zero external dependencies — runs directly on JDK 25 (`com.sun.net.httpserver.HttpServer` + `java.net.http.HttpClient`).

## Quick Start (Windows)
```powershell
.\run.ps1
```
Then open **http://localhost:8080** in your browser.
