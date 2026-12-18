const fs = require('fs');
const path = require('path');

const output = path.join(process.cwd(), 'output', 'pdf');
fs.mkdirSync(output, { recursive: true });

const projects = [
  {
    file: '01_AI_Job_Portal_and_Resume_Matcher.pdf',
    title: 'AI Job Portal and Resume Matcher',
    subtitle: 'Project Documentation and Implementation Blueprint',
    problem: 'Hiring teams spend substantial time screening resumes and comparing candidates against role requirements. Candidates also need clear feedback on fit and missing skills.',
    outcome: 'A secure recruitment platform that manages job postings and applications, then uses AI to extract candidate skills, calculate explainable match scores, and generate recruiter summaries.',
    users: 'Candidate, Recruiter, Hiring Manager, Platform Administrator',
    features: ['Candidate registration, profile management, resume upload, job search, saved jobs, and application tracking.', 'Recruiter job creation, applicant pipeline, shortlist/reject actions, notes, and interview scheduling.', 'AI resume parsing: extract skills, education, experience, certifications, and projects from PDF/DOCX resumes.', 'AI job-to-resume matching with a score breakdown: required skills, preferred skills, experience, and keywords.', 'Candidate skill-gap suggestions and recruiter-ready applicant summaries.', 'Audit logs, role-based access control, notifications, and reporting.'],
    ai: 'Use an LLM API to normalize extracted resume text into structured JSON and produce summaries. Use embeddings in a vector store for semantic matching between a job description and resume. Preserve an explainable score computed in Java from weighted criteria; do not rely only on an opaque AI score.',
    stack: 'Java 21, Spring Boot, Spring Security with JWT, PostgreSQL, React, Apache Tika/PDFBox, OpenAI or Gemini API, pgvector, Docker, GitHub Actions.',
    data: 'Users, Roles, Jobs, Applications, Resumes, ParsedProfiles, Skills, JobSkills, MatchResults, Interviews, Notifications, AuditLogs.',
    flow: 'Candidate uploads resume -> file validation and text extraction -> background AI parsing -> normalized profile and embeddings saved -> candidate applies -> matching service calculates score -> recruiter sees ranked and explainable results.',
    api: 'POST /api/resumes, POST /api/jobs, GET /api/jobs, POST /api/applications, GET /api/recruiter/jobs/{id}/matches, GET /api/applications/{id}/feedback.',
    plan: ['Build authentication, roles, job CRUD, and application workflow.', 'Add secure file storage and resume text extraction.', 'Integrate LLM parsing with schema validation and retry handling.', 'Implement weighted matching, embeddings, and recruiter dashboard.', 'Add tests, Docker deployment, monitoring, and sample data.'],
    risks: 'Encrypt stored documents, enforce file type/size limits, redact unnecessary personal data from AI prompts, and keep a human recruiter as the final decision maker.',
    resume: 'Built an AI-enabled recruitment platform using Java Spring Boot and PostgreSQL that parses resumes, ranks candidates using explainable skill-based matching, and provides recruiter workflow dashboards.'
  },
  {
    file: '02_Smart_Warehouse_and_Inventory_Management.pdf',
    title: 'Smart Warehouse and Inventory Management',
    subtitle: 'Project Documentation and Implementation Blueprint',
    problem: 'Manual inventory updates create stock inaccuracies, missed reorder points, and delayed fulfillment. Managers need a current view of inventory and early demand signals.',
    outcome: 'An enterprise inventory platform that records stock movement in real time, manages suppliers and purchase orders, and forecasts demand to recommend replenishment quantities.',
    users: 'Warehouse Operator, Inventory Manager, Procurement Officer, Administrator',
    features: ['Product catalog with SKUs, categories, barcodes, locations, batches, and minimum stock levels.', 'Inbound receiving, stock transfer, adjustments, picking, dispatch, and immutable inventory movement history.', 'Supplier management, purchase orders, goods receipt, and reorder approval workflow.', 'Low-stock, expiry, delayed-order, and anomaly alerts.', 'Live dashboards for stock value, aging inventory, order status, and fulfillment performance.', 'AI demand forecasts and recommended reorder quantities by SKU.'],
    ai: 'Forecast daily or weekly demand from historical sales/dispatch data, seasonality, lead time, and promotions. Start with a transparent moving-average or regression model; optionally use an LLM to summarize exceptions for managers. AI recommendations always require manager approval.',
    stack: 'Java 21, Spring Boot, Spring Data JPA, PostgreSQL, Redis, React, Barcode API or scanner integration, Python forecast microservice or model API, Docker, Prometheus/Grafana.',
    data: 'Products, Warehouses, Locations, InventoryBalances, StockMovements, Suppliers, PurchaseOrders, PurchaseOrderLines, SalesOrders, Forecasts, ReorderRecommendations, Alerts.',
    flow: 'Operator scans a barcode -> API validates product and location -> stock movement is recorded in one transaction -> balance updates -> event triggers alert/forecast refresh -> manager reviews reorder recommendation.',
    api: 'POST /api/stock-movements, GET /api/inventory?warehouseId=, POST /api/purchase-orders, GET /api/forecasts/{sku}, GET /api/reorder-recommendations.',
    plan: ['Create product, location, and transaction-ledger modules.', 'Implement barcode-based receiving and dispatch flows.', 'Build dashboards and alert rules.', 'Train/evaluate a forecast using sample historical data.', 'Add authorization, auditability, tests, Docker, and metrics.'],
    risks: 'Use transactional updates and optimistic locking to prevent negative stock. Retain a full movement ledger, restrict stock adjustments by role, and back up inventory data.',
    resume: 'Developed a Java Spring Boot warehouse platform with real-time stock ledgers, barcode workflows, supplier ordering, and demand-based replenishment recommendations.'
  },
  {
    file: '03_AI_Employee_Attendance_and_Workforce_Management.pdf',
    title: 'AI Employee Attendance and Workforce Management',
    subtitle: 'Project Documentation and Implementation Blueprint',
    problem: 'Organizations need reliable attendance, leave, shifts, and payroll-ready records without relying on spreadsheets or manual follow-up.',
    outcome: 'A workforce self-service portal for clock-in/out, leave management, shift planning, approvals, attendance corrections, and responsible AI insights for HR.',
    users: 'Employee, Reporting Manager, HR Administrator, Payroll Officer, System Administrator',
    features: ['Secure clock-in/out with QR, geofence, or approved device validation.', 'Shift rosters, holidays, leave balance, leave application, manager approval, and attendance correction requests.', 'Late arrival, overtime, absence, and missed-punch rules.', 'Employee and manager dashboards with real-time attendance status.', 'Exportable payroll attendance reports and HR compliance audit trail.', 'AI summaries of attendance trends and early, aggregate absence-risk signals.'],
    ai: 'Use AI to summarize team-level attendance patterns and flag unusual deviations from normal trends. Do not use AI for automatic disciplinary action. Expose the reason behind every alert and allow HR to override or dismiss it.',
    stack: 'Java 21, Spring Boot, Spring Security/JWT, PostgreSQL, React, WebSocket/STOMP, QR code library, OpenAI/Gemini API, Docker.',
    data: 'Employees, Departments, Shifts, ShiftAssignments, AttendanceRecords, LeaveTypes, LeaveRequests, Holidays, AttendanceCorrections, Alerts, AuditLogs.',
    flow: 'Employee scans QR or checks in -> validation service verifies user, schedule, and device/location policy -> attendance record saved -> WebSocket updates dashboard -> rule engine identifies late/missed events -> HR reviews reports.',
    api: 'POST /api/attendance/check-in, POST /api/attendance/check-out, POST /api/leave-requests, PATCH /api/leave-requests/{id}/approve, GET /api/reports/attendance, GET /api/insights/team/{id}.',
    plan: ['Implement users, roles, shifts, and basic attendance events.', 'Add leave workflow and business-rule engine.', 'Create real-time dashboards and exports.', 'Add aggregate AI insights with approval/override controls.', 'Test edge cases, secure personal data, containerize, and deploy.'],
    risks: 'Attendance data is sensitive. Minimize collection, encrypt data at rest/in transit, avoid storing biometric data in a student project, use retention policies, and restrict HR reports by role.',
    resume: 'Created an AI-assisted workforce management portal in Java Spring Boot with real-time attendance tracking, leave approvals, payroll-ready reports, and explainable HR trend insights.'
  },
  {
    file: '04_Smart_Clinic_Management_System.pdf',
    title: 'Smart Clinic Management System',
    subtitle: 'Project Documentation and Implementation Blueprint',
    problem: 'Small clinics often coordinate appointments, patient records, billing, and follow-ups through disconnected systems, causing long waits and incomplete records.',
    outcome: 'A clinic operations platform that manages patient intake, appointments, queue status, clinical notes, prescriptions, billing, and safe AI-assisted administrative triage.',
    users: 'Patient, Receptionist, Doctor, Pharmacist, Billing Staff, Clinic Administrator',
    features: ['Patient registration, consent capture, profile search, and visit history.', 'Online and desk appointment booking, provider schedule management, waitlist, and queue display.', 'Clinical visit notes, allergies, prescriptions, lab/referral tracking, and follow-up reminders.', 'Invoices, payments, receipts, and daily revenue reporting.', 'SMS/email appointment reminders and no-show tracking.', 'AI-assisted symptom intake summary and appointment-priority suggestion for staff review.'],
    ai: 'An LLM converts a patient-provided symptom form into a concise intake summary and suggested urgency category for a clinician or receptionist to review. It must display a clear notice that it is not diagnosis or emergency advice; emergency symptoms should show an immediate safety message.',
    stack: 'Java 21, Spring Boot, Spring Security, PostgreSQL, React, WebSocket, PDF prescription/receipt generator, Twilio/email provider, OpenAI/Gemini API, Docker.',
    data: 'Patients, ConsentRecords, Providers, Appointments, QueueEntries, Encounters, ClinicalNotes, Prescriptions, Invoices, Payments, Notifications, AuditLogs.',
    flow: 'Patient books or is registered -> appointment enters queue -> staff verifies details -> doctor records encounter and prescription -> billing closes visit -> reminder service schedules follow-up -> aggregate dashboard updates.',
    api: 'POST /api/patients, POST /api/appointments, PATCH /api/queue/{id}, POST /api/encounters, POST /api/invoices, POST /api/triage/intake-summary.',
    plan: ['Build patient, provider, appointment, and queue modules.', 'Add encounter documentation and billing workflows.', 'Implement reminders and role-specific dashboards.', 'Integrate bounded AI intake summaries and safety rules.', 'Add security logging, backups, tests, Docker, and demo data.'],
    risks: 'Use fictional/demo data only. Apply role-based access, audit logs, encryption, consent, session timeouts, and no diagnostic claims. Production healthcare deployments require local legal and privacy review.',
    resume: 'Built a Java Spring Boot clinic operations system with appointment scheduling, queue management, billing, role-based clinical workflows, and AI-assisted intake summarization with safety guardrails.'
  },
  {
    file: '05_Smart_Parking_and_Vehicle_Management.pdf',
    title: 'Smart Parking and Vehicle Management',
    subtitle: 'Project Documentation and Implementation Blueprint',
    problem: 'Drivers waste time looking for parking while facility operators lack reliable occupancy, reservation, and revenue visibility.',
    outcome: 'A real-time parking platform for slot discovery, reservation, entry/exit processing, payments, operations monitoring, and AI-powered demand forecasting.',
    users: 'Driver, Parking Attendant, Facility Manager, Administrator',
    features: ['Parking lot, floor, zone, and slot configuration with accessible/EV/reserved categories.', 'Live availability map, reservations, QR entry pass, check-in/out, and duration-based pricing.', 'Vehicle registration, parking sessions, payment records, and digital receipts.', 'Attendant dashboard for exceptions, overstays, and manual overrides.', 'WebSocket-powered live occupancy board and operational analytics.', 'AI forecast of peak periods and demand-based allocation suggestions.'],
    ai: 'Use time-series data from entry/exit events, day of week, holidays, and reservations to forecast occupancy by hour. Use the forecast to suggest staffing and display availability guidance; do not automatically change pricing without administrative approval.',
    stack: 'Java 21, Spring Boot, PostgreSQL, Redis, React, WebSocket/STOMP, QR code library, payment sandbox, forecast service/API, Docker.',
    data: 'ParkingLots, Floors, Zones, Slots, Vehicles, Reservations, ParkingSessions, EntryExitEvents, Payments, RatePlans, OccupancySnapshots, Forecasts, Alerts.',
    flow: 'Driver reserves slot -> QR pass created -> scan at entry starts session -> slot state broadcasts to live map -> scan at exit calculates charge -> payment completes -> slot becomes available and occupancy event feeds forecast.',
    api: 'GET /api/parking-lots/{id}/availability, POST /api/reservations, POST /api/sessions/entry, POST /api/sessions/exit, POST /api/payments, GET /api/forecasts/occupancy.',
    plan: ['Model lots, zones, slots, vehicles, and availability states.', 'Implement reservations, QR pass generation, and session lifecycle.', 'Add price calculation, payment sandbox, and real-time dashboard.', 'Train/evaluate occupancy forecasts using simulated sensor events.', 'Add role controls, test concurrency, containerize, and deploy.'],
    risks: 'Prevent double booking with transactional slot locking. Store only needed vehicle information, secure payment tokens through the provider, and allow attendants to resolve sensor/QR failures.',
    resume: 'Implemented a real-time Java parking platform with live slot availability, reservations, QR-based entry/exit, payment workflows, and occupancy forecasting.'
  }
];

function esc(s) { return s.replace(/[&<>]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;'}[c])); }
function list(items) { return `<ul>${items.map(x => `<li>${esc(x)}</li>`).join('')}</ul>`; }
function page(title, content, n) { return `<section class="page"><div class="top"><span>${esc(title)}</span><span>Project documentation</span></div>${content}<div class="foot">Resume-ready Java + AI project plan <span>${n}</span></div></section>`; }
function create(p) {
  const pages = [];
  pages.push(page(p.title, `<div class="cover"><div class="tag">JAVA + AI PORTFOLIO PROJECT</div><h1>${esc(p.title)}</h1><p class="sub">${esc(p.subtitle)}</p><div class="line"></div><h2>Project objective</h2><p>${esc(p.outcome)}</p><h2>Business problem</h2><p>${esc(p.problem)}</p><div class="meta"><div><b>Primary users</b><br>${esc(p.users)}</div><div><b>Suggested delivery</b><br>Full-stack web application with Docker deployment</div></div></div>`, 1));
  pages.push(page(p.title, `<h2>Core product scope</h2>${list(p.features)}<h2>AI integration approach</h2><p>${esc(p.ai)}</p><h2>Recommended technology stack</h2><p>${esc(p.stack)}</p>`, 2));
  pages.push(page(p.title, `<h2>System design</h2><h3>Key data entities</h3><p>${esc(p.data)}</p><h3>Primary workflow</h3><p>${esc(p.flow)}</p><div class="architecture"><div>Web client<br><small>React dashboard</small></div><b>→</b><div>Spring Boot API<br><small>Auth + business rules</small></div><b>→</b><div>PostgreSQL<br><small>Operational data</small></div><b>→</b><div>AI service<br><small>LLM / forecasting</small></div></div><h3>Sample REST endpoints</h3><p class="code">${esc(p.api)}</p>`, 3));
  pages.push(page(p.title, `<h2>Implementation roadmap</h2><ol>${p.plan.map(x => `<li>${esc(x)}</li>`).join('')}</ol><h2>Security, privacy, and reliability</h2><p>${esc(p.risks)}</p><h2>Resume statement</h2><blockquote>${esc(p.resume)}</blockquote><h2>Evaluation checklist</h2><p>Demonstrate a complete user workflow, role-based security, meaningful validation, tests for important services, responsive dashboards, documented APIs, and a Docker-based deployment.</p>`, 4));
  const html = `<!doctype html><html><head><meta charset="utf-8"><style>@page{size:A4;margin:0}*{box-sizing:border-box}body{margin:0;font-family:Arial,Helvetica,sans-serif;color:#15253b;background:#eaf0f7}.page{height:297mm;width:210mm;background:#fff;padding:18mm 18mm 15mm;position:relative;page-break-after:always}.top{border-bottom:1px solid #d6e1ed;padding-bottom:5mm;font-size:9pt;letter-spacing:.3px;color:#4b6480;display:flex;justify-content:space-between}.cover{padding-top:32mm}.tag{display:inline-block;background:#e7f1ff;color:#0c579c;border-radius:12px;padding:4px 9px;font-size:8pt;font-weight:bold;letter-spacing:.6px}h1{font-size:31pt;line-height:1.14;margin:16mm 0 5mm;color:#12345b}h2{font-size:16pt;color:#123f6d;margin:9mm 0 4mm}h3{font-size:11pt;margin:6mm 0 2mm;color:#234d76}.sub{font-size:15pt;line-height:1.4;color:#58708c}.line{height:3px;background:#1a75bb;width:48mm;margin:12mm 0}p,li{font-size:10.5pt;line-height:1.55;color:#2d3e52}ul,ol{padding-left:6mm;margin:0}li{margin:2.5mm 0}.meta{display:grid;grid-template-columns:1fr 1fr;gap:8mm;margin-top:16mm;border-top:1px solid #dbe5ef;padding-top:6mm;font-size:10pt;line-height:1.5}.architecture{display:flex;align-items:center;justify-content:space-between;background:#f3f8fc;border:1px solid #d3e4f3;padding:7mm 5mm;margin:7mm 0;text-align:center;color:#164d7d;font-size:10pt}.architecture div{width:33mm;font-weight:bold}.architecture small{font-weight:normal;color:#61758a;font-size:8pt}.code{font-family:'Courier New',monospace;font-size:8.6pt;background:#f2f5f8;border-left:3px solid #4595d2;padding:4mm;line-height:1.6}blockquote{margin:3mm 0;background:#edf6ff;border-left:4px solid #2c8ad0;padding:5mm 6mm;font-size:11pt;line-height:1.5;color:#173c62}.foot{position:absolute;bottom:7mm;left:18mm;right:18mm;border-top:1px solid #d6e1ed;padding-top:3mm;font-size:8pt;color:#6d8095;display:flex;justify-content:space-between}</style></head><body>${pages.join('')}</body></html>`;
  const htmlPath = path.join(output, p.file.replace('.pdf','.html'));
  fs.writeFileSync(htmlPath, html);
  console.log(htmlPath);
}
projects.forEach(create);
