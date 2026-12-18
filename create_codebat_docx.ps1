Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$out = Join-Path $PSScriptRoot 'output\codebat\CodeBat_Project_Documentation.docx'
if (Test-Path $out) { Remove-Item -LiteralPath $out -Force }

function Xml([string]$text) { [System.Security.SecurityElement]::Escape($text) }
$body = New-Object System.Text.StringBuilder
function P([string]$text, [string]$style = 'Normal') {
  $safe = Xml $text
  [void]$body.Append("<w:p><w:pPr><w:pStyle w:val='$style'/></w:pPr><w:r><w:t xml:space='preserve'>$safe</w:t></w:r></w:p>")
}
function B([string]$text) {
  $safe = Xml $text
  [void]$body.Append("<w:p><w:pPr><w:pStyle w:val='Normal'/><w:numPr><w:ilvl w:val='0'/><w:numId w:val='1'/></w:numPr></w:pPr><w:r><w:t xml:space='preserve'>$safe</w:t></w:r></w:p>")
}
function BreakPage { [void]$body.Append("<w:p><w:r><w:br w:type='page'/></w:r></w:p>") }

P 'CodeBat: AI-Powered Coding Practice Platform' 'Title'
P 'Project Documentation and Implementation Blueprint' 'Subtitle'
P 'JAVA + AI PORTFOLIO PROJECT' 'Tag'
P 'Project objective' 'Heading1'
P 'Build an interactive programming-practice platform where learners solve Java problems in a browser, receive secure automated test results, and obtain AI-assisted hints and explanations without simply being given the answer.'
P 'Business problem' 'Heading1'
P 'Students and early-career developers need immediate, useful feedback while practicing code. Instructors need a reliable way to create assessments, review progress, and identify concepts that require additional teaching.'
P 'Primary users' 'Heading2'
P 'Learner, Instructor, Evaluator, and Administrator.'
P 'Suggested delivery' 'Heading2'
P 'Full-stack application deployed with Docker.'
BreakPage
P 'Core product scope' 'Heading1'
@('Learner registration, authentication, profiles, topic-based problem browsing, filters, and saved problems.','Problem workspace with Java code editor, starter code, visible sample cases, timer, and draft autosave.','Secure submission processing with compilation, hidden test cases, execution limits, and detailed pass/fail results.','Difficulty levels, topic tags, progress tracking, streaks, achievements, and personalized study recommendations.','Instructor dashboard to create problems, manage public/private test cases, publish assignments, and monitor cohort performance.','AI hints, error explanations, complexity feedback, code-quality suggestions, and concept summaries.','Administrative controls, audit logs, moderation workflow, and analytics for problem quality and platform engagement.') | ForEach-Object { B $_ }
P 'Success measures' 'Heading1'
P 'Track successful submissions, time-to-solve, retry rate, learner retention, test-run latency, AI feedback usefulness rating, and instructor adoption.'
BreakPage
P 'AI integration and responsible use' 'Heading1'
P 'AI capabilities' 'Heading2'
@('Explain compiler errors and failed test cases in plain language.','Generate progressive hints: concept clue, approach clue, then pseudocode guidance.','Review submitted code for readability, edge cases, time complexity, and likely bugs.','Recommend the next problem using topics, difficulty, completion history, and confidence signals.','Help instructors draft a problem statement, test cases, and rubric for manual review.') | ForEach-Object { B $_ }
P 'Guardrails' 'Heading2'
P 'AI feedback must be opt-in and should avoid returning a complete final solution for active assessments. Send only the relevant code and problem context, redact account data, label output as AI-generated, rate-limit requests, and require an instructor to approve generated assessment content.'
P 'Suggested AI design' 'Heading2'
P 'Spring Boot calls an LLM API through a dedicated AI service. Validate structured responses against a JSON schema containing feedback category, confidence, hint level, explanation, and next action. Store feedback with the submission so learners and instructors can review it later.'
BreakPage
P 'Architecture and data model' 'Heading1'
P 'Architecture: React web client -> Spring Boot API -> PostgreSQL -> sandboxed judge worker -> AI service.'
P 'Key entities' 'Heading2'
P 'Users, Roles, Problems, ProblemTags, TestCases, Assignments, Submissions, SubmissionResults, AIFeedback, Courses, Enrollments, Achievements, Notifications, and AuditLogs.'
P 'Submission workflow' 'Heading2'
P 'Learner writes code -> client sends submission -> API validates ownership and input size -> queue sends work to isolated judge -> judge compiles and runs visible/hidden tests with CPU and memory limits -> result returns to learner -> optional AI feedback is generated from errors and result metadata.'
P 'Recommended stack' 'Heading2'
P 'Java 21, Spring Boot, Spring Security with JWT, PostgreSQL, React, Monaco Editor, Docker, Redis or RabbitMQ, isolated Java execution containers, OpenAI or Gemini API, and GitHub Actions.'
P 'Sample REST endpoints' 'Heading2'
P 'GET /api/problems?topic=&difficulty=; GET /api/problems/{id}; POST /api/submissions; GET /api/submissions/{id}; POST /api/submissions/{id}/feedback; POST /api/instructor/problems; POST /api/assignments; GET /api/analytics/progress.'
BreakPage
P 'Implementation roadmap' 'Heading1'
@('Implement authentication, user roles, problem catalog, and a basic browser editor.','Build submission persistence and a local judge runner with strict timeout and memory limits.','Move execution into isolated worker containers and add hidden test cases.','Add learner progress, instructor authoring, assignments, and analytics.','Integrate guarded AI hints and feedback; add tests, monitoring, Docker Compose, and CI/CD.') | ForEach-Object { B $_ }
P 'Security and reliability' 'Heading1'
P 'Never execute untrusted code in the Spring Boot process. Run each submission in a disposable sandbox with a read-only filesystem, no network access, resource limits, output limits, and queue-based throttling. Store passwords using BCrypt or Argon2, enforce role checks, log instructor changes, and validate all request input.'
P 'Demo scenario' 'Heading1'
P 'A learner selects a medium Java arrays problem, writes a solution in the editor, and submits it. The judge reports that 7 of 9 tests pass and highlights an empty-array failure. The learner requests a level-1 hint; AI explains the relevant edge case without returning code. After a corrected submission passes all tests, the dashboard updates topic mastery and recommends a similar problem.'
BreakPage
P 'Resume statement' 'Heading1'
P 'Built CodeBat, an AI-assisted coding practice platform using Java Spring Boot, PostgreSQL, Docker, and an LLM API; implemented secure sandboxed code evaluation, hidden test cases, personalized hints, and instructor analytics.' 'Quote'
P 'Presentation checklist' 'Heading1'
@('Show learner registration, problem discovery, code submission, test output, and progressive AI feedback.','Show the instructor flow for creating a problem and viewing assignment performance.','Explain the sandbox architecture and why untrusted code never runs inside the main application.','Include a README with setup steps, API documentation, screenshots, test coverage, and a live demo link if available.') | ForEach-Object { B $_ }
P 'Recommended repository structure' 'Heading1'
P 'codebat-web/, codebat-api/, code-judge-worker/, docker-compose.yml, docs/, and README.md.'

$doc = "<?xml version='1.0' encoding='UTF-8' standalone='yes'?><w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body>$($body.ToString())<w:sectPr><w:pgSz w:w='11906' w:h='16838'/><w:pgMar w:top='1440' w:right='1440' w:bottom='1440' w:left='1440'/></w:sectPr></w:body></w:document>"
$styles = @"
<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Aptos" w:hAnsi="Aptos"/><w:sz w:val="22"/></w:rPr></w:rPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/><w:pPr><w:spacing w:after="140" w:line="276" w:lineRule="auto"/></w:pPr></w:style><w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:qFormat/><w:rPr><w:color w:val="12345B"/><w:sz w:val="42"/><w:b/></w:rPr><w:pPr><w:spacing w:after="240"/></w:pPr></w:style><w:style w:type="paragraph" w:styleId="Subtitle"><w:name w:val="Subtitle"/><w:rPr><w:color w:val="58708C"/><w:sz w:val="28"/></w:rPr><w:pPr><w:spacing w:after="260"/></w:pPr></w:style><w:style w:type="paragraph" w:styleId="Tag"><w:name w:val="Tag"/><w:rPr><w:color w:val="0C579C"/><w:sz w:val="18"/><w:b/></w:rPr><w:pPr><w:spacing w:after="320"/></w:pPr></w:style><w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:qFormat/><w:rPr><w:color w:val="123F6D"/><w:sz w:val="32"/><w:b/></w:rPr><w:pPr><w:spacing w:before="260" w:after="120"/><w:outlineLvl w:val="0"/></w:pPr></w:style><w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:qFormat/><w:rPr><w:color w:val="234D76"/><w:sz w:val="24"/><w:b/></w:rPr><w:pPr><w:spacing w:before="180" w:after="80"/><w:outlineLvl w:val="1"/></w:pPr></w:style><w:style w:type="paragraph" w:styleId="Quote"><w:name w:val="Quote"/><w:basedOn w:val="Normal"/><w:rPr><w:color w:val="173C62"/><w:i/></w:rPr><w:pPr><w:ind w:left="480"/><w:spacing w:before="120" w:after="180"/></w:pPr></w:style></w:styles>
"@
$numbering = "<?xml version='1.0' encoding='UTF-8' standalone='yes'?><w:numbering xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:abstractNum w:abstractNumId='0'><w:lvl w:ilvl='0'><w:start w:val='1'/><w:numFmt w:val='bullet'/><w:lvlText w:val='•'/><w:lvlJc w:val='left'/><w:pPr><w:tabs><w:tab w:val='num' w:pos='720'/></w:tabs><w:ind w:left='720' w:hanging='360'/></w:pPr></w:lvl></w:abstractNum><w:num w:numId='1'><w:abstractNumId w:val='0'/></w:num></w:numbering>"
$contentTypes = "<?xml version='1.0' encoding='UTF-8' standalone='yes'?><Types xmlns='http://schemas.openxmlformats.org/package/2006/content-types'><Default Extension='rels' ContentType='application/vnd.openxmlformats-package.relationships+xml'/><Default Extension='xml' ContentType='application/xml'/><Override PartName='/word/document.xml' ContentType='application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml'/><Override PartName='/word/styles.xml' ContentType='application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml'/><Override PartName='/word/numbering.xml' ContentType='application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml'/></Types>"
$rootRels = "<?xml version='1.0' encoding='UTF-8' standalone='yes'?><Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'><Relationship Id='rId1' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument' Target='word/document.xml'/></Relationships>"
$docRels = "<?xml version='1.0' encoding='UTF-8' standalone='yes'?><Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'><Relationship Id='rId1' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles' Target='styles.xml'/><Relationship Id='rId2' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering' Target='numbering.xml'/></Relationships>"
$zip = [System.IO.Compression.ZipFile]::Open($out, [System.IO.Compression.ZipArchiveMode]::Create)
function Entry([string]$name, [string]$value) { $e=$zip.CreateEntry($name); $w=New-Object IO.StreamWriter($e.Open()); $w.Write($value); $w.Dispose() }
Entry '[Content_Types].xml' $contentTypes; Entry '_rels/.rels' $rootRels; Entry 'word/document.xml' $doc; Entry 'word/styles.xml' $styles; Entry 'word/numbering.xml' $numbering; Entry 'word/_rels/document.xml.rels' $docRels
$zip.Dispose()
Write-Output $out
