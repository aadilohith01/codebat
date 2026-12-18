const state = {
  users: [],
  activeUser: null,
  problems: [],
  selectedProblem: null,
  latestSubmission: null,
  sessionId: 'cb-session-' + Math.random().toString(36).slice(2, 9),
  tools: []
};

const $ = id => document.getElementById(id);

async function api(url, opts = {}) {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json' },
    ...opts
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data.error || 'Request failed');
  return data;
}

function escapeHtml(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

function renderMarkdownLite(text) {
  let html = escapeHtml(text);
  html = html.replace(/```[a-zA-Z]*\n([\s\S]*?)```/g, '<pre><code>$1</code></pre>');
  html = html.replace(/`([^`]+)`/g, '<code>$1</code>');
  html = html.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
  html = html.replace(/^&gt;\s?(.*)$/gm, '<blockquote>$1</blockquote>');
  html = html.replace(/^- (.*)$/gm, '• $1<br>');
  html = html.replace(/\n/g, '<br>');
  return html;
}

function updateLineNumbers() {
  const lines = $('codeEditor').value.split('\n').length;
  $('lineNumbers').textContent = Array.from({ length: lines }, (_, i) => i + 1).join('\n');
}

function draftKey(problemId) {
  const uid = state.activeUser ? state.activeUser.id : 'anon';
  return `codebat_draft_${uid}_${problemId}`;
}

async function init() {
  await loadHealth();
  await loadUsers();
  await loadProblems();
  await loadChatHistory();
  bindEvents();
}

async function loadHealth() {
  const data = await api('/api/health');
  state.tools = data.tools || [];
  updateAiPill(data.llm);
  renderToolsList();
}

function updateAiPill(cfg) {
  if (!cfg) return;
  $('aiProviderLabel').textContent = `${cfg.provider} • ${cfg.model}`;
  $('cfgProvider').value = cfg.provider;
  $('cfgModel').value = cfg.model || '';
  $('cfgBaseUrl').value = cfg.baseUrl || '';
}

function renderToolsList() {
  $('toolsList').innerHTML = state.tools.map(t => `
    <div class="tool-item">
      <strong><code>${escapeHtml(t.name)}</code></strong>
      <div class="muted-small">${escapeHtml(t.description)}</div>
    </div>
  `).join('');
}

async function loadUsers() {
  const data = await api('/api/auth/users');
  state.users = data.users;
  const savedUserId = localStorage.getItem('codebat_user_id');
  state.activeUser = state.users.find(u => u.id === savedUserId) || state.users[0];
  $('userSelect').innerHTML = state.users.map(u =>
    `<option value="${u.id}">${escapeHtml(u.displayName)} [${u.role}]</option>`
  ).join('');
  if (state.activeUser) {
    $('userSelect').value = state.activeUser.id;
  }
}

async function loadProblems() {
  const uid = state.activeUser ? state.activeUser.id : 'u-learner';
  const topic = $('topicFilter').value;
  const diff = $('difficultyFilter').value;
  const search = $('searchInput').value.trim();
  const q = new URLSearchParams({ userId: uid, topic, difficulty: diff, search });
  const data = await api('/api/problems?' + q.toString());
  state.problems = data.problems;
  $('problemCountBadge').textContent = state.problems.length;
  renderProblemList();

  if (!state.selectedProblem && state.problems.length > 0) {
    await selectProblem(state.problems[0].id);
  } else if (state.selectedProblem) {
    const stillExists = state.problems.find(p => p.id === state.selectedProblem.id);
    if (stillExists) await selectProblem(stillExists.id, false);
  }
}

function renderProblemList() {
  $('problemList').innerHTML = state.problems.map(p => {
    const active = state.selectedProblem && state.selectedProblem.id === p.id ? 'active' : '';
    return `
      <div class="prob-item ${active}" data-pid="${p.id}">
        <div class="prob-item-top">
          <span class="diff-badge ${p.difficulty}">${p.difficulty}</span>
          <span>${p.solved ? '✅' : ''} ${p.saved ? '★' : ''}</span>
        </div>
        <div class="prob-item-title">${escapeHtml(p.title)}</div>
        <div class="prob-item-sub">
          <span>${escapeHtml(p.topic)}</span>
          <span>${p.visibleTests}+${p.hiddenTests} tests</span>
        </div>
      </div>
    `;
  }).join('');
}

async function selectProblem(problemId, resetResults = true) {
  const uid = state.activeUser ? state.activeUser.id : 'u-learner';
  const data = await api(`/api/problems/${problemId}?userId=${encodeURIComponent(uid)}`);
  state.selectedProblem = data.problem;
  renderProblemList();

  const p = state.selectedProblem;
  $('probTitle').textContent = p.title;
  $('probDifficulty').textContent = p.difficulty;
  $('probDifficulty').className = `diff-badge ${p.difficulty}`;
  $('probTopic').textContent = p.topic;
  $('probStatusPill').textContent = p.solved ? '✓ Solved' : 'Unsolved';
  $('probStatusPill').className = `status-pill ${p.solved ? 'solved' : ''}`;
  $('saveProbBtn').textContent = p.saved ? '★ Saved' : '☆ Save';
  $('probDescription').innerHTML = renderMarkdownLite(p.description);

  const visibleSamples = (p.testCases || []).filter(t => !t.hidden);
  $('probSamples').innerHTML = visibleSamples.map(t => `
    <div class="sample-card">
      <div class="sample-label">${escapeHtml(t.label)}</div>
      <div>${escapeHtml(t.inputDisplay)}</div>
      <div><strong>Expected:</strong> ${escapeHtml(t.expectedOutput)}</div>
    </div>
  `).join('');

  const savedDraft = localStorage.getItem(draftKey(p.id));
  $('codeEditor').value = savedDraft !== null ? savedDraft : p.starterCode;
  $('draftStatus').textContent = savedDraft !== null ? 'Loaded draft' : 'Starter code';
  updateLineNumbers();

  if (resetResults) {
    state.latestSubmission = null;
    $('aiFeedbackBtn').disabled = true;
    $('execMeta').textContent = 'Ready';
    $('resultsBody').innerHTML = '<p class="empty-hint">Click <strong>Run Sample Tests</strong> or <strong>Submit</strong> to evaluate your solution in the Java sandbox.</p>';
  }
}

async function runEvaluation(runHidden) {
  if (!state.selectedProblem) return;
  setResultsCollapsed(false);
  const code = $('codeEditor').value;
  $('execMeta').textContent = runHidden ? 'Compiling & judging all tests...' : 'Running visible sample tests...';
  $('runSamplesBtn').disabled = true;
  $('submitBtn').disabled = true;

  try {
    const data = await api('/api/submissions', {
      method: 'POST',
      body: JSON.stringify({
        userId: state.activeUser.id,
        problemId: state.selectedProblem.id,
        code,
        runHidden
      })
    });
    const sub = data.submission;
    state.latestSubmission = sub;
    $('aiFeedbackBtn').disabled = !runHidden;
    $('execMeta').textContent = `${sub.executionMs} ms`;
    renderSubmissionResults(sub);

    if (runHidden && sub.status === 'PASSED') {
      await loadUsers();
      await loadProblems();
    }
  } catch (err) {
    $('resultsBody').innerHTML = `<div class="status-banner FAILED">${escapeHtml(err.message)}</div>`;
  } finally {
    $('runSamplesBtn').disabled = false;
    $('submitBtn').disabled = false;
  }
}

function renderSubmissionResults(sub) {
  const bannerText = sub.status === 'PASSED'
    ? `PASSED — ${sub.passedCount}/${sub.totalCount} tests passed!`
    : `${sub.status} — ${sub.passedCount}/${sub.totalCount} tests passed`;

  let html = `<div class="status-banner ${sub.status}"><span>${escapeHtml(bannerText)}</span><span>${sub.executionMs} ms</span></div>`;

  if (sub.compilerOutput) {
    html += `<div class="compiler-pre">${escapeHtml(sub.compilerOutput)}</div>`;
  }
  if (sub.results && sub.results.length > 0) {
    html += `<div class="test-grid">` + sub.results.map(r => `
      <div class="test-card ${r.passed ? 'pass' : 'fail'}">
        <div><strong>${r.passed ? '✓' : '✗'} ${escapeHtml(r.label)}</strong> ${r.hidden ? '<span class="badge">Hidden</span>' : ''}</div>
        <div class="muted-small">Expected: <code>${escapeHtml(r.expected)}</code></div>
        <div class="muted-small">Actual: <code>${escapeHtml(r.actual)}</code></div>
      </div>
    `).join('') + `</div>`;
  }
  if (sub.aiFeedback) {
    const f = sub.aiFeedback;
    html += `
      <div class="ai-feedback-card">
        <h4>✦ AI CodeReviewerAgent (${escapeHtml(f.category)} • ${escapeHtml(f.provider)} • Confidence ${Math.round(f.confidence * 100)}%)</h4>
        <p>${renderMarkdownLite(f.explanation)}</p>
        <div class="muted-small"><strong>Estimated Complexity:</strong> Time <code>${escapeHtml(f.timeComplexity)}</code> | Space <code>${escapeHtml(f.spaceComplexity)}</code></div>
        <ul>${(f.suggestions || []).map(s => `<li>${renderMarkdownLite(s)}</li>`).join('')}</ul>
        <div class="muted-small"><strong>Next Action:</strong> ${escapeHtml(f.nextAction)}</div>
      </div>
    `;
  }
  $('resultsBody').innerHTML = html;
}

async function requestAiReview() {
  if (!state.latestSubmission) return;
  $('aiFeedbackBtn').disabled = true;
  $('aiFeedbackBtn').textContent = 'Reviewing...';
  try {
    const data = await api(`/api/submissions/${state.latestSubmission.id}/feedback`, {
      method: 'POST',
      body: JSON.stringify({ assessmentGuardrail: $('guardrailToggle').checked })
    });
    state.latestSubmission = data.submission;
    renderSubmissionResults(data.submission);
  } catch (err) {
    alert(err.message);
  } finally {
    $('aiFeedbackBtn').disabled = false;
    $('aiFeedbackBtn').textContent = '✦ AI Review Submission';
  }
}

async function loadChatHistory() {
  const data = await api(`/api/chat/history?sessionId=${encodeURIComponent(state.sessionId)}`);
  if (data.messages.length === 0) {
    $('chatMessages').innerHTML = `
      <div class="msg assistant">
        ${renderMarkdownLite("**[AI TutorChatAgent]**\n\nWelcome to CodeBat! I am a multi-agent Java assistant backed by ReAct tools (`get_problem_context`, `inspect_learner_code`, `run_java_sandbox`, `get_progressive_hint`, `recommend_next_problem`).\n\nUse the quick-action chips above or ask any question!")}
      </div>
    `;
    return;
  }
  $('chatMessages').innerHTML = data.messages.map(renderChatMessage).join('');
  $('chatMessages').scrollTop = $('chatMessages').scrollHeight;
}

function renderChatMessage(m) {
  const traceHtml = (m.trace && m.trace.length > 0) ? `
    <details class="trace-details">
      <summary>Agent Trace (${m.trace.length} ReAct tool step${m.trace.length > 1 ? 's' : ''})</summary>
      ${m.trace.map(t => `
        <div class="trace-step">
          <div><strong>Step ${t.step} • ${escapeHtml(t.agentName)}</strong> → <code>${escapeHtml(t.toolName)}</code></div>
          <div><em>Thought:</em> ${escapeHtml(t.thought)}</div>
          <div><em>Observation:</em> <code>${escapeHtml(t.observation)}</code></div>
        </div>
      `).join('')}
    </details>
  ` : '';
  return `<div class="msg ${m.role}">${renderMarkdownLite(m.content)}${traceHtml}</div>`;
}

async function sendChat(text) {
  const msg = text.trim();
  if (!msg) return;
  $('chatInput').value = '';
  $('sendChatBtn').disabled = true;

  // Optimistic user bubble
  const box = $('chatMessages');
  box.insertAdjacentHTML('beforeend', `<div class="msg user">${renderMarkdownLite(msg)}</div>`);
  box.scrollTop = box.scrollHeight;

  try {
    const data = await api('/api/chat', {
      method: 'POST',
      body: JSON.stringify({
        sessionId: state.sessionId,
        userId: state.activeUser.id,
        problemId: state.selectedProblem ? state.selectedProblem.id : '',
        agentMode: $('agentModeSelect').value,
        message: msg,
        editorCode: $('codeEditor').value,
        assessmentGuardrail: $('guardrailToggle').checked
      })
    });
    box.insertAdjacentHTML('beforeend', renderChatMessage(data.message));
    box.scrollTop = box.scrollHeight;

    if (data.draftProblem) {
      populateInstructorDraft(data.draftProblem);
    }
  } catch (err) {
    box.insertAdjacentHTML('beforeend', `<div class="msg assistant">Error: ${escapeHtml(err.message)}</div>`);
  } finally {
    $('sendChatBtn').disabled = false;
  }
}

async function loadAnalytics() {
  const data = await api(`/api/analytics/progress?userId=${encodeURIComponent(state.activeUser.id)}`);
  const u = data.user;
  const masteryBars = (data.topicMastery || []).map(t => `
    <div style="margin-bottom: 10px;">
      <div style="display:flex;justify-content:space-between;font-size:12px;">
        <span>${escapeHtml(t.topic)}</span>
        <span>${t.solved}/${t.total} (${t.percent}%)</span>
      </div>
      <div class="progress-bar-bg"><div class="progress-bar-fill" style="width:${t.percent}%"></div></div>
    </div>
  `).join('');

  $('analyticsContent').innerHTML = `
    <div class="stat-card">
      <div class="muted-small">Solved Problems</div>
      <div class="stat-val">${data.solvedCount} / ${data.totalProblems}</div>
      <div class="muted-small">${escapeHtml(u.displayName)}</div>
    </div>
    <div class="stat-card">
      <div class="muted-small">Current Streak</div>
      <div class="stat-val">${u.streakDays} days</div>
      <div class="muted-small">Keep solving daily!</div>
    </div>
    <div class="stat-card">
      <div class="muted-small">Submission Pass Rate</div>
      <div class="stat-val">${data.passRate}%</div>
      <div class="muted-small">${data.passedSubmissions} passed of ${data.totalSubmissions} submissions</div>
    </div>
    <div class="stat-card">
      <div class="muted-small">Achievements</div>
      <div style="display:flex;flex-wrap:wrap;gap:6px;margin-top:8px;">
        ${(u.achievements || []).map(a => `<span class="tag-pill">🏆 ${escapeHtml(a)}</span>`).join('')}
      </div>
    </div>
    <div class="stat-card" style="grid-column: 1 / -1;">
      <h3 style="margin-top:0;">Topic Mastery</h3>
      ${masteryBars}
    </div>
  `;
}

async function loadInstructorAnalytics() {
  const data = await api('/api/instructor/analytics');
  const rows = (data.problemStats || []).map(p => `
    <div class="audit-item">
      <strong>${escapeHtml(p.title)}</strong> <span class="diff-badge ${p.difficulty}">${p.difficulty}</span>
      <div class="muted-small">${p.topic} • ${p.passed}/${p.submissions} passed (${p.passRate}%)</div>
    </div>
  `).join('');
  const logs = (data.recentAuditLogs || []).map(l => `
    <div class="audit-item">
      <code>${escapeHtml(l.action)}</code> by <strong>${escapeHtml(l.actor)}</strong> → ${escapeHtml(l.target)}
      <div class="muted-small">${escapeHtml(l.timestamp)}</div>
    </div>
  `).join('');
  $('instructorAnalyticsBody').innerHTML = `
    <div style="padding:12px;">
      <div class="muted-small">Total Learners: <strong>${data.totalLearners}</strong> • Total Submissions: <strong>${data.totalSubmissions}</strong></div>
      <h3>Problem Performance</h3>
      ${rows}
      <h3>Recent Audit Trail</h3>
      ${logs}
    </div>
  `;
}

function populateInstructorDraft(d) {
  $('instTitle').value = d.title || '';
  $('instTopic').value = d.topic || 'Arrays';
  $('instDiff').value = d.difficulty || 'EASY';
  $('instSig').value = d.methodSignature || '';
  $('instDesc').value = d.description || '';
  $('instStarter').value = d.starterCode || '';
  $('instTests').value = JSON.stringify(d.testCases || [], null, 2);
}

function setProblemsHidden(hidden) {
  $('view-workspace').classList.toggle('hide-problems', hidden);
  $('toggleProblemsBtn').textContent = hidden ? '▶ Problems' : '◀ Problems';
  $('toggleProblemsBtn').classList.toggle('active-toggle', hidden);
}

function setChatHidden(hidden) {
  $('view-workspace').classList.toggle('hide-chat', hidden);
  $('toggleChatBtn').textContent = hidden ? '◀ AI Chat' : 'AI Chat ▶';
  $('toggleChatBtn').classList.toggle('active-toggle', hidden);
}

function setDescCollapsed(collapsed) {
  $('problemDetailPanel').classList.toggle('collapsed', collapsed);
  document.querySelector('.center-column').classList.toggle('collapse-desc', collapsed);
  $('toggleDescBtn').textContent = collapsed ? '▸ Show' : '▾ Hide';
}

function setResultsCollapsed(collapsed) {
  $('resultsPanel').classList.toggle('collapsed', collapsed);
  document.querySelector('.center-column').classList.toggle('collapse-results', collapsed);
  $('toggleResultsBtn').textContent = collapsed ? '▸ Show' : '▾ Hide';
}

function syncExpandButton() {
  const ws = $('view-workspace');
  const cc = document.querySelector('.center-column');
  const expanded = ws.classList.contains('hide-problems')
    && ws.classList.contains('hide-chat')
    && cc.classList.contains('collapse-desc')
    && cc.classList.contains('collapse-results');
  $('expandEditorBtn').textContent = expanded ? '✕ Exit Expand' : '⛶ Expand Editor';
  $('expandEditorBtn').classList.toggle('active-toggle', expanded);
}

function bindEvents() {
  $('toggleProblemsBtn').addEventListener('click', () => {
    setProblemsHidden(!$('view-workspace').classList.contains('hide-problems'));
    syncExpandButton();
  });
  $('toggleChatBtn').addEventListener('click', () => {
    setChatHidden(!$('view-workspace').classList.contains('hide-chat'));
    syncExpandButton();
  });
  $('toggleDescBtn').addEventListener('click', () => {
    setDescCollapsed(!$('problemDetailPanel').classList.contains('collapsed'));
    syncExpandButton();
  });
  $('toggleResultsBtn').addEventListener('click', () => {
    setResultsCollapsed(!$('resultsPanel').classList.contains('collapsed'));
    syncExpandButton();
  });
  $('expandEditorBtn').addEventListener('click', () => {
    const ws = $('view-workspace');
    const cc = document.querySelector('.center-column');
    const isExpanded = ws.classList.contains('hide-problems')
      && ws.classList.contains('hide-chat')
      && cc.classList.contains('collapse-desc')
      && cc.classList.contains('collapse-results');
    const target = !isExpanded;
    setProblemsHidden(target);
    setChatHidden(target);
    setDescCollapsed(target);
    setResultsCollapsed(target);
    syncExpandButton();
    $('codeEditor').focus();
  });

  document.querySelectorAll('.nav-tab').forEach(btn => {
    btn.addEventListener('click', async () => {
      document.querySelectorAll('.nav-tab').forEach(b => b.classList.remove('active'));
      document.querySelectorAll('.view').forEach(v => v.classList.remove('active'));
      btn.classList.add('active');
      const view = btn.dataset.view;
      $(`view-${view}`).classList.add('active');
      if (view === 'analytics') await loadAnalytics();
      if (view === 'instructor') await loadInstructorAnalytics();
    });
  });

  $('userSelect').addEventListener('change', async () => {
    const uid = $('userSelect').value;
    state.activeUser = state.users.find(u => u.id === uid);
    localStorage.setItem('codebat_user_id', uid);
    await loadProblems();
  });

  $('problemList').addEventListener('click', async e => {
    const item = e.target.closest('.prob-item');
    if (item) await selectProblem(item.dataset.pid);
  });

  $('searchInput').addEventListener('input', loadProblems);
  $('topicFilter').addEventListener('change', loadProblems);
  $('difficultyFilter').addEventListener('change', loadProblems);

  $('saveProbBtn').addEventListener('click', async () => {
    if (!state.selectedProblem) return;
    await api(`/api/problems/${state.selectedProblem.id}/save`, {
      method: 'POST',
      body: JSON.stringify({ userId: state.activeUser.id })
    });
    await loadUsers();
    await loadProblems();
  });

  const editor = $('codeEditor');
  editor.addEventListener('input', () => {
    updateLineNumbers();
    if (state.selectedProblem) {
      localStorage.setItem(draftKey(state.selectedProblem.id), editor.value);
      $('draftStatus').textContent = 'Autosaved';
    }
  });
  editor.addEventListener('scroll', () => {
    $('lineNumbers').scrollTop = editor.scrollTop;
  });
  editor.addEventListener('keydown', e => {
    if (e.key === 'Tab') {
      e.preventDefault();
      const s = editor.selectionStart;
      const end = editor.selectionEnd;
      editor.value = editor.value.substring(0, s) + '    ' + editor.value.substring(end);
      editor.selectionStart = editor.selectionEnd = s + 4;
      updateLineNumbers();
    } else if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
      e.preventDefault();
      runEvaluation(true);
    }
  });

  $('resetCodeBtn').addEventListener('click', () => {
    if (!state.selectedProblem) return;
    localStorage.removeItem(draftKey(state.selectedProblem.id));
    $('codeEditor').value = state.selectedProblem.starterCode;
    $('draftStatus').textContent = 'Starter code';
    updateLineNumbers();
  });

  $('runSamplesBtn').addEventListener('click', () => runEvaluation(false));
  $('submitBtn').addEventListener('click', () => runEvaluation(true));
  $('aiFeedbackBtn').addEventListener('click', requestAiReview);

  document.querySelectorAll('.chip').forEach(chip => {
    chip.addEventListener('click', () => sendChat(chip.dataset.prompt));
  });

  $('chatForm').addEventListener('submit', e => {
    e.preventDefault();
    sendChat($('chatInput').value);
  });
  $('chatInput').addEventListener('keydown', e => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      sendChat($('chatInput').value);
    }
  });
  $('clearChatBtn').addEventListener('click', async () => {
    await api('/api/chat/clear', { method: 'POST', body: JSON.stringify({ sessionId: state.sessionId }) });
    await loadChatHistory();
  });

  $('refreshAnalyticsBtn').addEventListener('click', loadAnalytics);

  $('aiDraftBtn').addEventListener('click', async () => {
    const data = await api('/api/instructor/draft-ai', {
      method: 'POST',
      body: JSON.stringify({
        topic: $('instTopic').value || 'Arrays',
        difficulty: $('instDiff').value || 'EASY',
        prompt: $('instTitle').value || 'array practice problem'
      })
    });
    populateInstructorDraft(data.draft);
    $('instMsg').textContent = 'AI drafted blueprint — review and approve to publish.';
  });

  $('instructorForm').addEventListener('submit', async e => {
    e.preventDefault();
    try {
      const testCases = JSON.parse($('instTests').value);
      await api('/api/instructor/problems', {
        method: 'POST',
        body: JSON.stringify({
          userId: state.activeUser.id,
          title: $('instTitle').value,
          topic: $('instTopic').value,
          difficulty: $('instDiff').value,
          methodSignature: $('instSig').value,
          description: $('instDesc').value,
          starterCode: $('instStarter').value,
          testCases
        })
      });
      $('instMsg').textContent = 'Problem published to catalog!';
      await loadProblems();
      await loadInstructorAnalytics();
    } catch (err) {
      $('instMsg').textContent = 'Error: ' + err.message;
    }
  });

  // Modals
  $('aiConfigBtn').addEventListener('click', () => $('aiModal').classList.remove('hidden'));
  $('closeAiModal').addEventListener('click', () => $('aiModal').classList.add('hidden'));
  $('aiConfigForm').addEventListener('submit', async e => {
    e.preventDefault();
    const data = await api('/api/agent/config', {
      method: 'POST',
      body: JSON.stringify({
        provider: $('cfgProvider').value,
        model: $('cfgModel').value,
        baseUrl: $('cfgBaseUrl').value,
        apiKey: $('cfgApiKey').value
      })
    });
    updateAiPill(data.config);
    $('cfgStatus').textContent = 'Saved!';
    $('cfgApiKey').value = '';
  });

  $('registerBtn').addEventListener('click', () => $('regModal').classList.remove('hidden'));
  $('closeRegModal').addEventListener('click', () => $('regModal').classList.add('hidden'));
  $('regForm').addEventListener('submit', async e => {
    e.preventDefault();
    const data = await api('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify({
        username: $('regUsername').value,
        displayName: $('regDisplay').value,
        role: $('regRole').value
      })
    });
    localStorage.setItem('codebat_user_id', data.user.id);
    $('regModal').classList.add('hidden');
    await loadUsers();
    await loadProblems();
  });
}

init();
