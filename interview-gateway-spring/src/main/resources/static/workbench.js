(() => {
  const STAGES = [
    { id: 'REQUIREMENTS', label: '요구사항' },
    { id: 'API_CONTRACT', label: 'API 계약' },
    { id: 'HIGH_LEVEL_DESIGN', label: 'HLD' },
    { id: 'DEEP_DIVE', label: 'Deep Dive' }
  ];

  const STAGE_HINTS = {
    REQUIREMENTS: {
      tip: '피크 RPS, 목표 지연, 정합성과 가용성의 우선순위를 먼저 정해 보세요. 화이트보드는 아직 그리지 않아도 됩니다.',
      drafts: [
        { label: '수치·우선순위 초안', text: '피크 트래픽과 목표 p99 레이턴시를 먼저 고정하고, 정합성이 절대 깨지면 안 되는 경로와 장애 시 폴백 가능한 화면을 분리하겠습니다.' },
        { label: '도메인 경계 되묻기', text: '전시 배너와 핵심 도메인 서비스가 현재 같은 BFF 뒤에 있는지, 별도 서비스로 분리된 상태인지 전제를 확인하고 싶습니다.' }
      ]
    },
    API_CONTRACT: {
      tip: '중복 요청을 막는 방법과 실패·품절 시 응답 상태 코드를 정리해 보세요.',
      drafts: [
        { label: '멱등성·응답 코드 초안', text: '클라이언트 Idempotency-Key 헤더와 유니크 제약으로 중복 요청을 제어하고, 품절·제한 시 409/429 및 폴백 응답 계약을 정의합니다.' }
      ]
    },
    HIGH_LEVEL_DESIGN: {
      tip: '노드 가장자리의 점을 드래그해 연결하고, 연결선을 선택해 Timeout과 Circuit Breaker를 표시해 보세요.',
      drafts: [
        { label: '화이트보드 설명 초안', text: '화이트보드에 Redis 캐시 계층과 Kafka 비동기 큐 -> DB 원장 경로를 배치했고, 외부 동기 호출에 Timeout과 Circuit Breaker를 적용했습니다.' }
      ]
    },
    DEEP_DIVE: {
      tip: '핫키, 프로세스 크래시, 부분 실패 뒤의 복구 절차를 순서대로 설명해 보세요.',
      drafts: [
        { label: '장애 복구·대사 초안', text: '캐시-DB 불일치는 Outbox/DLT와 주기적 정산 대사(Reconciliation) 배치로 복구하고, 핫키 병목은 키 샤딩과 세마포어/백프레셔로 격리합니다.' }
      ]
    }
  };

  // Teaching mode opens with an MVP question, so the peak-traffic hint would mislead there.
  const TEACHING_MVP_HINT = {
    tip: '서버 한 대와 DB 하나만 떠올려 보세요. 요청을 받아 무엇을 확인하고, 어떤 데이터를 저장하고, 무엇을 응답하나요?',
    drafts: [
      { label: 'MVP 동작 순서 초안', text: '단일 서버가 요청을 받으면 DB 테이블에서 현재 상태를 조회해 처리 가능 여부를 확인하고, 한 트랜잭션으로 변경 내용을 저장한 뒤 결과를 응답합니다.' }
    ]
  };

  const ABSTAIN_REASONS = {
    INSUFFICIENT_SIGNAL: '답변에 판단할 근거가 부족해 이번 답변은 평가하지 않았습니다.'
  };

  const NODE_W = 168;
  const NODE_H = 72;
  const NODE_MIN_W = 132;
  const NODE_MIN_H = 56;
  const NODE_MAX_W = 360;
  const NODE_MAX_H = 180;
  const TEXT_PX = 16;
  const TEXT_H = 28;
  const TEXT_PAD = 6;
  const STICKY_W = 156;
  const STICKY_H = 86;
  const NODE_PAD = 20; // text inset, clears the accent stripe
  const NODE_RADIUS = 10;
  const VIEW_W = 1100;
  const VIEW_H = 620;
  const THEME_KEY = 'archprobe.theme';
  const DEV_KEY = 'archprobe.dev';
  const GRID_SNAP = 24;
  const MAX_PDF_BYTES = 10 * 1024 * 1024;
  const NEW_NODE_LABELS = { SERVICE: 'Service', CACHE: 'Redis', QUEUE: 'Kafka', DATABASE: 'DB', EXTERNAL_API: 'External API', GATEWAY: 'Gateway', CLIENT: 'Client' };
  const SAMPLE_PROJECTS = [
    {
      title: 'Redis 기반 멀티 Pod 트래픽 Replay 엔진',
      summary: '운영 로그 3,400만 건을 재생하는 부하 검증 플랫폼. 운영 트래픽 1만 RPS를 최대 5만 RPS까지 증폭했습니다.',
      detectedSignals: ['Redis', 'MySQL', 'Cache', 'Batch'],
      rawExcerpt: `대형 행사 전 병목을 찾기 위해 운영 로그 3,400만 건을 재생하는 부하 검증 플랫폼을 설계하고 개발했습니다.
- Redis 작업 큐로 로그 샤드를 여러 Pod에 분배해 운영 트래픽 1만 RPS를 최대 5만 RPS까지 증폭했습니다.
- 외부 API 응답이 느려지면 워커가 함께 멈추는 문제를 호스트별 타임아웃과 동시 요청 상한으로 격리했습니다.
- 실행 결과는 MySQL에 저장하고, 1분 단위 배치로 집계해 DB 쓰기 부하를 70% 줄였습니다.
- 사전 검증에서 발견한 조회 병목을 캐시로 개선해 p99 응답 시간을 850ms에서 180ms로 낮췄습니다.`
    },
    {
      title: '결제 승인 플랫폼 개편',
      summary: '피크 3,000 TPS 결제 승인 서버. Outbox로 원장 이벤트를 발행하고 외부 PG 장애를 격리했습니다.',
      detectedSignals: ['Kafka', 'MySQL', 'Circuit Breaker', 'Outbox'],
      rawExcerpt: `주문 결제 서버를 담당하며 피크 3,000 TPS 트래픽을 처리했습니다.
- Kafka와 Outbox 패턴으로 MySQL 원장 이벤트를 발행했습니다.
- 외부 PG API 장애 전파를 막기 위해 서킷브레이커를 적용해 오류율을 85% 낮췄습니다.
- 승인 응답 p99를 800ms에서 120ms로 줄였습니다.`
    }
  ];
  const svgNs = 'http://www.w3.org/2000/svg';
  const langfuseMeta = document.querySelector('meta[name="langfuse-base-url"]');
  const LANGFUSE_BASE_URL = (langfuseMeta && langfuseMeta.content) || 'http://localhost:3000';

  let scenarios = [];
  let selectedScenarioId = null;
  let resumeProjects = [];
  let selectedProject = null;
  let parseSeq = 0; // ignores results of an upload the user already replaced or left
  let isStarting = false;
  let session = null;
  let stagePrompts = {}; // stage id -> prompt, collected as the interview advances
  let elapsedMs = 0;
  let timerStartedAt = null;
  let timerInterval = null;

  // Whiteboard state + Undo/Redo stacks (Google Meet / FigJam style)
  let board = { scenarioId: '', nodes: [], edges: [] };
  let stickies = []; // { id, x, y, text }
  let freehandPaths = []; // { color, points: [{x,y}] }
  let textLabels = []; // { id, x, y, text }
  let nodeSizes = {}; // node.id -> { w, h }; client-only, never sent with the board
  let undoStack = [];
  let redoStack = [];
  let findings = [];
  let auditSeq = 0;

  // Canvas viewport transform (Zoom & Pan)
  let view = { x: 0, y: 0, scale: 1 };
  let mode = 'select'; // select | pan | arrow | text | pen | eraser
  let penColor = 'ink'; // theme-aware pen token: ink | blue | amber | red
  let spaceDown = false;
  const selectedNodeIds = new Set();
  const selectedStickyIds = new Set();
  const selectedTextIds = new Set();
  const selectionSets = { node: selectedNodeIds, sticky: selectedStickyIds, text: selectedTextIds };
  let selectedEdgeIdx = null; // edges are selected one at a time, never with a group
  let pulseTarget = null;

  // The one pointer gesture in progress: { type: pan | pen | erase | connect | resize | drag | marquee, ... }
  let gesture = null;
  let closeInlineEditor = null; // (save) => void while the inline editor is open

  let turnRatings = {};
  let isSubmitting = false;
  let savedCalibration = null;

  // DOM refs
  const byId = (id) => document.getElementById(id);
  const screens = {
    home: byId('screen-home'),
    scenarios: byId('screen-scenarios'),
    resume: byId('screen-resume-pdf'),
    room: byId('screen-room'),
    report: byId('screen-report')
  };
  const svg = byId('arch-svg');
  const viewportGroup = byId('viewport-group');
  const stickyLayer = byId('sticky-layer');
  const penLayer = byId('pen-layer');
  const edgeLayer = byId('edge-layer');
  const tempEdgeLayer = byId('temp-edge-layer');
  const nodeLayer = byId('node-layer');
  const textLayer = byId('text-layer');
  const marqueeLayer = byId('marquee-layer');
  const floatingInspector = byId('floating-inspector');
  const inlineEditor = byId('inline-editor');
  const findingsAnchor = byId('findings-anchor');
  const findingsPill = byId('findings-pill');
  const findingsPopover = byId('findings-popover');
  const chatScroll = byId('chat-scroll');
  const answerInput = byId('answer-input');
  const statusMsg = byId('status-msg');
  const submitTurnBtn = byId('submit-turn-btn');
  const hintBtn = byId('hint-btn');
  const hintPanel = byId('hint-panel');
  const zoomLabel = byId('zoom-label');
  const penColorsBar = byId('pen-colors');
  const reportContent = byId('report-content');
  const resumeFile = byId('resume-file');
  const resumeDropzone = byId('resume-dropzone');
  const resumeError = byId('resume-error');
  const startResumeBtn = byId('start-resume-btn');
  const startInterviewBtn = byId('start-interview-btn');
  const scenarioError = byId('scenario-error');
  const leaveDialog = byId('leave-dialog');
  const shortcutsDialog = byId('shortcuts-dialog');
  const dotGrid = byId('dot-grid');

  function escapeHtml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }

  function svgEl(tag, className, attrs = {}) {
    const node = document.createElementNS(svgNs, tag);
    if (className) node.setAttribute('class', className);
    Object.entries(attrs).forEach(([k, v]) => node.setAttribute(k, v));
    return node;
  }

  // Truncate by rendered width: Hangul glyphs are about twice as wide as Latin ones.
  const measureCtx = document.createElement('canvas').getContext('2d');
  function textWidth(text, fontPx) {
    measureCtx.font = `700 ${fontPx}px ${getComputedStyle(document.body).fontFamily}`;
    return measureCtx.measureText(text).width;
  }

  function fitText(text, fontPx, maxWidth) {
    if (textWidth(text, fontPx) <= maxWidth) return text;
    const chars = Array.from(text);
    while (chars.length > 0 && measureCtx.measureText(chars.join('') + '…').width > maxWidth) chars.pop();
    return chars.join('') + '…';
  }

  // The API numbers each step ("1. ..."); the <ol> supplies its own markers.
  function renderFlows(listId, flows) {
    byId(listId).replaceChildren(...(flows || []).map(flow => el('li', '', flow.replace(/^\d+\.\s*/, ''))));
  }

  function setBusy(btn, busyText, idleText) {
    btn.disabled = Boolean(busyText);
    btn.textContent = busyText || idleText;
    if (busyText) btn.prepend(el('span', 'spinner'));
  }

  function stageLabel(stageId) {
    const stage = STAGES.find(s => s.id === stageId);
    return stage ? stage.label : '완료';
  }

  // Judge text carries machine tags such as "[ANCHOR]" or "[2단계: API 계약]"; an interviewer would not say them.
  function humanize(text) {
    return String(text ?? '')
      .replace(/^\s*\[[^\]]{1,40}\]\s*/, '')
      .replace(/\[\d단계[^\]]*\]\s*/g, '')
      .replace(/REQUIREMENTS|API_CONTRACT|HIGH_LEVEL_DESIGN|DEEP_DIVE/g, stageLabel)
      .trim();
  }

  /* ==================== THEME & DEVELOPER MODE ==================== */
  function renderThemeToggle() {
    const isLight = document.documentElement.dataset.theme === 'light';
    document.querySelectorAll('.theme-toggle').forEach(btn => {
      btn.textContent = isLight ? '🌙' : '☀️';
      btn.title = isLight ? '다크 테마로 전환' : '라이트 테마로 전환';
      btn.setAttribute('aria-label', btn.title);
    });
  }

  function toggleTheme() {
    const next = document.documentElement.dataset.theme === 'light' ? 'dark' : 'light';
    // Swap every surface in one frame instead of letting only the buttons fade.
    document.documentElement.classList.add('theme-switching');
    document.documentElement.dataset.theme = next;
    requestAnimationFrame(() => requestAnimationFrame(() => document.documentElement.classList.remove('theme-switching')));
    try { localStorage.setItem(THEME_KEY, next); } catch (_) {}
    renderThemeToggle();
  }

  function setDevMode(on) {
    document.documentElement.dataset.dev = on ? 'on' : 'off';
    byId('dev-toggle').checked = on;
    try { localStorage.setItem(DEV_KEY, on ? 'on' : 'off'); } catch (_) {}
  }

  function traceLink(traceId) {
    const a = el('a', 'trace-link', `${traceId.slice(0, 8)} ↗`);
    a.href = `${LANGFUSE_BASE_URL.replace(/\/$/, '')}/trace/${encodeURIComponent(traceId)}`;
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    return a;
  }

  function renderDevInfo() {
    const last = session && session.turns[session.turns.length - 1];
    byId('dev-route').textContent = !last ? '대기' : last.judgeRoute === 'FRONTIER_API_FALLBACK' ? 'FALLBACK' : 'LOCAL vLLM';
    byId('dev-trace').replaceChildren(last && last.traceId ? traceLink(last.traceId) : '-');
  }

  /* ==================== POPOVERS ==================== */
  function closePopovers(exceptId) {
    document.querySelectorAll('[data-popover]').forEach(btn => {
      if (btn.dataset.popover === exceptId) return;
      byId(btn.dataset.popover).hidden = true;
      btn.setAttribute('aria-expanded', 'false');
    });
  }

  function togglePopover(btn) {
    const panel = byId(btn.dataset.popover);
    closePopovers(btn.dataset.popover);
    panel.hidden = !panel.hidden;
    btn.setAttribute('aria-expanded', String(!panel.hidden));
  }

  // Capture phase: whiteboard nodes stop propagation of their own pointerdown.
  document.addEventListener('pointerdown', (e) => {
    if (!e.target.closest('.popover, [data-popover]')) closePopovers();
  }, true);

  function snap(v) { return Math.round(v / GRID_SNAP) * GRID_SNAP; }

  function newId(prefix) { return `${prefix}-${Math.random().toString(36).slice(2, 7)}`; }

  /* ---------- Item geometry & selection ---------- */
  function nodeRect(node) {
    return { x: node.x, y: node.y, w: NODE_W, h: NODE_H, ...nodeSizes[node.id] };
  }
  function stickyRect(st) { return { x: st.x, y: st.y, w: STICKY_W, h: STICKY_H }; }
  function textRect(label) {
    return { x: label.x, y: label.y, w: Math.max(24, textWidth(label.text, TEXT_PX) + TEXT_PAD * 2), h: TEXT_H };
  }
  function contains(r, pt, pad = 0) {
    return pt.x >= r.x - pad && pt.x <= r.x + r.w + pad && pt.y >= r.y - pad && pt.y <= r.y + r.h + pad;
  }
  // Later nodes paint on top. An exact hit wins over a neighbour's padding.
  function nodeAt(pt, pad = 0) {
    const topFirst = [...board.nodes].reverse();
    return topFirst.find(n => contains(nodeRect(n), pt)) || topFirst.find(n => contains(nodeRect(n), pt, pad));
  }

  function selectionSize() { return selectedNodeIds.size + selectedStickyIds.size + selectedTextIds.size; }
  function clearSelection() {
    Object.values(selectionSets).forEach(set => set.clear());
    selectedEdgeIdx = null;
  }
  function selectOnly(type, id) {
    clearSelection();
    selectionSets[type].add(id);
  }

  function snapshot() { return JSON.stringify({ board, stickies, freehandPaths, textLabels, nodeSizes }); }

  function pushUndo() {
    undoStack.push(snapshot());
    if (undoStack.length > 40) undoStack.shift();
    redoStack = [];
  }

  function restoreSnapshot(from, to) {
    if (from.length === 0) return;
    gesture = null;
    to.push(snapshot());
    ({ board, stickies, freehandPaths, textLabels, nodeSizes } = JSON.parse(from.pop()));
    clearSelection();
    auditBoardLive();
  }

  function doUndo() { restoreSnapshot(undoStack, redoStack); }
  function doRedo() { restoreSnapshot(redoStack, undoStack); }

  function switchScreen(name) {
    closePopovers();
    if (name !== 'room') {
      gesture = null;
      spaceDown = false;
      if (closeInlineEditor) closeInlineEditor(false);
      refreshCursor();
    }
    Object.entries(screens).forEach(([k, node]) => node.classList.toggle('active', k === name));
    if (name === 'room') resumeTimer(); else pauseTimer();
    if (name === 'report') renderReport();
  }

  function goHome() {
    parseSeq++;
    session = null;
    showUpload();
    switchScreen('home');
  }

  function leaveInterview() {
    const hasWork = session && (session.turns.length > 0 || undoStack.length > 0 || answerInput.value.trim());
    if (hasWork) {
      leaveDialog.returnValue = '';
      leaveDialog.showModal();
    } else {
      goHome();
    }
  }

  function clientToWorld(evt) {
    // The CTM accounts for viewBox letterboxing, so drags track the cursor at any pane size.
    const ctm = svg.getScreenCTM();
    if (!ctm) return { x: 0, y: 0, vbX: 0, vbY: 0 };
    const { x: vbX, y: vbY } = new DOMPoint(evt.clientX, evt.clientY).matrixTransform(ctm.inverse());
    return {
      x: (vbX - view.x) / view.scale,
      y: (vbY - view.y) / view.scale,
      vbX,
      vbY
    };
  }

  function applyViewport() {
    const transform = `translate(${view.x.toFixed(1)}, ${view.y.toFixed(1)}) scale(${view.scale.toFixed(3)})`;
    viewportGroup.setAttribute('transform', transform);
    dotGrid.setAttribute('patternTransform', transform);
    zoomLabel.textContent = `${Math.round(view.scale * 100)}%`;
  }

  function zoomAt(vbX, vbY, factor) {
    const nextScale = Math.max(0.45, Math.min(2.2, view.scale * factor));
    view.x = vbX - ((vbX - view.x) / view.scale) * nextScale;
    view.y = vbY - ((vbY - view.y) / view.scale) * nextScale;
    view.scale = nextScale;
    applyViewport();
  }

  // Cursors live in the stylesheet, keyed by the tool that would act right now.
  function refreshCursor() {
    svg.dataset.mode = gesture && gesture.type === 'pan' ? 'panning' : spaceDown ? 'pan' : mode;
  }

  function setMode(nextMode) {
    mode = nextMode;
    gesture = null;
    document.querySelectorAll('.dock-btn[data-mode]').forEach(b => {
      b.classList.toggle('active', b.dataset.mode === mode);
      b.setAttribute('aria-pressed', String(b.dataset.mode === mode));
    });
    penColorsBar.hidden = mode !== 'pen';
    refreshCursor();
    if (mode !== 'select') clearSelection();
    renderInspector();
    renderBoard();
  }

  /* ==================== STEP 2-A: SCENARIO PICKER ==================== */
  function domainTag(sc) {
    return (sc.domainBoundary && sc.domainBoundary.domainTag) || '';
  }

  function renderScenarioList() {
    const list = byId('scenario-list');
    const q = byId('scenario-search').value.trim().toLowerCase();
    const matches = scenarios.filter(sc => `${sc.title} ${sc.problemBrief} ${domainTag(sc)}`.toLowerCase().includes(q));
    list.replaceChildren(...matches.map(sc => {
      const row = el('button', 'scenario-row');
      row.type = 'button';
      row.title = sc.title;
      row.dataset.id = sc.scenarioId;
      row.append(el('span', 'scenario-title', sc.title), el('span', 'scenario-tag', domainTag(sc)));
      row.addEventListener('click', () => selectScenario(sc.scenarioId));
      return row;
    }));
    if (matches.length === 0) list.append(el('p', 'empty-note', '검색 결과가 없습니다.'));
    markSelectedScenario();
  }

  function markSelectedScenario() {
    document.querySelectorAll('.scenario-row').forEach(row =>
      row.setAttribute('aria-pressed', String(row.dataset.id === selectedScenarioId)));
  }

  function selectScenario(scenarioId) {
    const sc = scenarios.find(s => s.scenarioId === scenarioId);
    if (!sc) return;
    selectedScenarioId = scenarioId;
    const db = sc.domainBoundary || {};
    byId('preview-title').textContent = sc.title;
    byId('preview-peak').textContent = db.peakMetric || '-';
    byId('preview-latency').textContent = db.latencyTarget || '-';
    byId('preview-boundary').textContent = db.serviceBoundary || '-';
    renderFlows('preview-flows', db.userFlows);
    byId('scenario-detail').hidden = false;
    scenarioError.textContent = '';
    markSelectedScenario();
  }

  /* ==================== STEP 2-B: RESUME PDF ==================== */
  function showResumeView(viewName) {
    byId('resume-upload').hidden = viewName !== 'upload';
    byId('resume-parsing').hidden = viewName !== 'parsing';
    byId('resume-results').hidden = viewName !== 'results';
  }

  function showUpload(errorText = '') {
    resumeProjects = [];
    selectedProject = null;
    resumeFile.value = ''; // lets the same file be chosen again
    resumeError.textContent = errorText;
    showResumeView('upload');
  }

  function showProjects(projects, heading) {
    resumeProjects = projects;
    selectedProject = null;
    resumeError.textContent = '';
    startResumeBtn.disabled = true;
    const title = byId('resume-results-title');
    title.textContent = heading;
    byId('project-list').replaceChildren(...projects.map(project => {
      const card = el('button', 'project-card');
      card.type = 'button';
      card.setAttribute('aria-pressed', 'false');
      const tags = el('span', 'tag-row');
      (project.detectedSignals || []).forEach(s => tags.append(el('span', 'tag', s)));
      card.append(el('strong', '', project.title), tags, el('span', 'project-summary', project.summary));
      card.addEventListener('click', () => {
        selectedProject = project;
        startResumeBtn.disabled = isStarting;
        document.querySelectorAll('.project-card').forEach(c => c.setAttribute('aria-pressed', String(c === card)));
      });
      return card;
    }));
    showResumeView('results');
    title.focus();
  }

  async function uploadResume(file) {
    if (!file) return;
    if (file.type !== 'application/pdf' && !/\.pdf$/i.test(file.name)) return showUpload('PDF 파일만 업로드할 수 있습니다.');
    if (file.size > MAX_PDF_BYTES) return showUpload('PDF는 최대 10MB까지 업로드할 수 있습니다.');

    const seq = ++parseSeq;
    resumeError.textContent = '';
    showResumeView('parsing');
    try {
      const form = new FormData();
      form.append('file', file);
      const res = await fetch('/api/v1/resume/parse-pdf', { method: 'POST', body: form });
      const data = res.ok ? await res.json() : null;
      if (seq !== parseSeq) return;
      if (data && data.projects.length > 0) {
        showProjects(data.projects, `프로젝트 ${data.projects.length}개를 찾았습니다`);
      } else if (res.status === 413) {
        showUpload('PDF는 최대 10MB까지 업로드할 수 있습니다.');
      } else if (res.ok || res.status === 400) {
        showUpload('PDF 내용을 읽지 못했습니다. 암호가 없고 텍스트를 선택할 수 있는 PDF인지 확인해 주세요.');
      } else {
        showUpload('PDF를 분석하지 못했습니다. 잠시 후 다시 시도해 주세요.');
      }
    } catch (_) {
      if (seq === parseSeq) showUpload('서버에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.');
    }
  }

  /* ==================== SESSION START ==================== */
  async function startSession(url, payload, btn, errorEl) {
    if (isStarting) return;
    isStarting = true;
    const idleText = btn.textContent;
    const origin = Object.keys(screens).find(k => screens[k].classList.contains('active'));
    errorEl.textContent = '';
    setBusy(btn, '면접 준비 중...');
    try {
      const res = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const created = await res.json();
      if (screens[origin].classList.contains('active')) openSession(created); // else the user went back meanwhile
    } catch (_) {
      errorEl.textContent = '면접을 시작하지 못했습니다. 잠시 후 다시 시도해 주세요.';
    } finally {
      isStarting = false;
      setBusy(btn, '', idleText);
      startResumeBtn.disabled = !selectedProject;
    }
  }

  function openSession(newSession) {
    session = newSession;
    stagePrompts = { [session.currentStage]: session.currentPrompt };
    board = JSON.parse(JSON.stringify(session.whiteboard));
    stickies = [];
    freehandPaths = [];
    textLabels = [];
    nodeSizes = {};
    undoStack = [];
    redoStack = [];
    view = { x: 0, y: 0, scale: 1 };
    findings = session.latestFindings || [];
    auditSeq++;
    clearSelection();
    turnRatings = {};
    savedCalibration = null;
    elapsedMs = 0;
    answerInput.value = '';
    statusMsg.textContent = '';
    setMode('select');

    byId('room-scenario-title').textContent = session.scenarioTitle;
    byId('room-scenario-title').title = session.scenarioTitle;
    const db = session.domainBoundary || {};
    byId('brief-text').textContent = session.problemBrief;
    renderFlows('brief-flows', db.userFlows);
    byId('brief-peak').textContent = db.peakMetric || '-';
    byId('brief-latency').textContent = db.latencyTarget || '-';
    byId('brief-invariant').textContent = db.coreInvariant || '-';
    byId('brief-boundary').textContent = db.serviceBoundary || '-';
    byId('brief-out').textContent = db.outOfScope || '-';

    switchScreen('room');
    renderProgress();
    renderInspector();
    renderFindings();
    renderBoard();
    renderChat();
  }

  /* ==================== STEP 3: INTERVIEW ROOM ==================== */
  function renderTimer() {
    const running = timerStartedAt === null ? 0 : Date.now() - timerStartedAt;
    const sec = Math.floor((elapsedMs + running) / 1000);
    byId('session-timer').textContent = `⏱ ${String(Math.floor(sec / 60)).padStart(2, '0')}:${String(sec % 60).padStart(2, '0')}`;
  }

  function resumeTimer() {
    pauseTimer();
    if (session && session.currentStage !== 'COMPLETED') {
      timerStartedAt = Date.now();
      timerInterval = setInterval(renderTimer, 1000);
    }
    renderTimer();
  }

  function pauseTimer() {
    clearInterval(timerInterval);
    if (timerStartedAt !== null) elapsedMs += Date.now() - timerStartedAt;
    timerStartedAt = null;
  }

  function renderProgress() {
    const idx = STAGES.findIndex(s => s.id === session.currentStage);
    const completed = idx < 0;
    const dots = byId('stage-dots');
    const label = completed ? '완료' : `${idx + 1}/${STAGES.length} ${STAGES[idx].label}`;
    dots.replaceChildren(
      ...STAGES.map((s, i) => {
        const dot = el('span', 'dot' + (completed || i < idx ? ' done' : i === idx ? ' current' : ''));
        dot.title = s.label;
        return dot;
      }),
      el('span', 'stage-label', label)
    );
    dots.setAttribute('aria-label', `진행 단계 ${label}`);

    const deferred = session.deferredDeepDiveTopics || [];
    byId('brief-deferred-row').hidden = deferred.length === 0;
    byId('brief-deferred').textContent = deferred.join(' / ');

    byId('composer').classList.toggle('completed', completed);
    submitTurnBtn.textContent = completed ? '리포트 보기' : '보내기';
    setHintOpen(false);
    renderDevInfo();
  }

  function setHintOpen(open) {
    hintPanel.hidden = !open;
    hintBtn.setAttribute('aria-expanded', String(open));
    const isMvpStep = session && session.sessionMode === 'TEACHING_SCALE_UP' && session.currentStage === 'REQUIREMENTS';
    const hint = open && session && (isMvpStep ? TEACHING_MVP_HINT : STAGE_HINTS[session.currentStage]);
    if (!hint) { hintPanel.hidden = true; return; }
    hintPanel.replaceChildren(el('p', '', hint.tip), ...hint.drafts.map(draft => {
      const btn = el('button', 'btn-link', `${draft.label} 넣기`);
      btn.type = 'button';
      btn.addEventListener('click', () => {
        const current = answerInput.value.trimEnd();
        answerInput.value = current ? `${current}\n${draft.text}` : draft.text;
        setHintOpen(false);
        answerInput.focus();
      });
      return btn;
    }));
  }

  /* Contextual Floating Inspector */
  function renderInspector() {
    floatingInspector.innerHTML = '';
    floatingInspector.classList.remove('danger');

    if (selectedNodeIds.size === 1 && selectionSize() === 1) {
      const node = board.nodes.find(n => selectedNodeIds.has(n.id));
      if (!node) { floatingInspector.hidden = true; return; }
      floatingInspector.hidden = false;

      const head = document.createElement('div');
      head.className = 'inspector-head';
      head.innerHTML = `<span class="mono">${escapeHtml(node.kind)}</span>`;
      const closeBtn = document.createElement('button');
      closeBtn.type = 'button';
      closeBtn.className = 'btn-xs';
      closeBtn.textContent = '✕';
      closeBtn.setAttribute('aria-label', '편집 패널 닫기');
      closeBtn.addEventListener('click', () => { clearSelection(); renderInspector(); renderBoard(); });
      head.appendChild(closeBtn);

      const input = document.createElement('input');
      input.type = 'text';
      input.value = node.label;
      input.addEventListener('focus', () => { input.dataset.dirty = ''; });
      input.addEventListener('beforeinput', () => {
        if (!input.dataset.dirty) { pushUndo(); input.dataset.dirty = 'yes'; } // one undo step per editing session
      });
      input.addEventListener('input', () => { node.label = input.value; renderBoard(); });

      const haLabel = document.createElement('label');
      haLabel.className = 'check-row';
      const haCheck = document.createElement('input');
      haCheck.type = 'checkbox';
      haCheck.checked = Boolean(node.redundant);
      haCheck.addEventListener('change', () => { pushUndo(); node.redundant = haCheck.checked; auditBoardLive(); });
      haLabel.append(haCheck, document.createTextNode('다중화/클러스터 (HA)'));

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'btn-danger';
      delBtn.textContent = '노드 삭제 (Del)';
      delBtn.addEventListener('click', () => deleteSelected());

      floatingInspector.append(head, input, haLabel, delBtn);
      return;
    }

    if (selectedEdgeIdx !== null && board.edges[selectedEdgeIdx]) {
      const edge = board.edges[selectedEdgeIdx];
      floatingInspector.hidden = false;
      const isDanger = findings.some(f => f.blocksHldGate && f.targetEdgeFrom === edge.from && f.targetEdgeTo === edge.to);
      if (isDanger) floatingInspector.classList.add('danger');

      const head = document.createElement('div');
      head.className = 'inspector-head';
      head.innerHTML = `<span class="mono">${isDanger ? 'BLOCKER 연결' : '연결선 편집'}</span>`;
      const closeBtn = document.createElement('button');
      closeBtn.type = 'button';
      closeBtn.className = 'btn-xs';
      closeBtn.textContent = '✕';
      closeBtn.setAttribute('aria-label', '편집 패널 닫기');
      closeBtn.addEventListener('click', () => { selectedEdgeIdx = null; renderInspector(); renderBoard(); });
      head.appendChild(closeBtn);

      const modeSel = document.createElement('select');
      ['SYNC', 'ASYNC', 'REPLICATION'].forEach(m => {
        const opt = document.createElement('option');
        opt.value = m;
        opt.textContent = m === 'SYNC' ? 'SYNC (동기 호출)' : m === 'ASYNC' ? 'ASYNC (비동기 이벤트)' : 'REPLICATION (복제/대사)';
        if (edge.callMode === m) opt.selected = true;
        modeSel.appendChild(opt);
      });
      modeSel.addEventListener('change', () => { pushUndo(); edge.callMode = modeSel.value; auditBoardLive(); });

      const cbLabel = document.createElement('label');
      cbLabel.className = 'check-row';
      const cbCheck = document.createElement('input');
      cbCheck.type = 'checkbox';
      cbCheck.checked = Boolean(edge.hasTimeoutOrCb);
      cbCheck.addEventListener('change', () => { pushUndo(); edge.hasTimeoutOrCb = cbCheck.checked; auditBoardLive(); });
      cbLabel.append(cbCheck, document.createTextNode('Timeout + Circuit Breaker'));

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'btn-danger';
      delBtn.textContent = '연결선 삭제 (Del)';
      delBtn.addEventListener('click', () => deleteSelected());

      floatingInspector.append(head, modeSel, cbLabel, delBtn);
      return;
    }

    floatingInspector.hidden = true;
  }

  function deleteSelected() {
    if (selectionSize() > 0) {
      pushUndo();
      const hadNodes = selectedNodeIds.size > 0;
      Object.entries(selectionSets).forEach(([type, set]) => set.forEach(id => removeItem(type, id)));
      clearSelection();
      if (hadNodes) { auditBoardLive(); return; }
      renderInspector();
      renderBoard();
    } else if (selectedEdgeIdx !== null && board.edges[selectedEdgeIdx]) {
      pushUndo();
      removeItem('edge', selectedEdgeIdx);
      selectedEdgeIdx = null;
      auditBoardLive();
    }
  }

  function openInlineEditor(worldX, worldY, initialText, onCommit) {
    if (closeInlineEditor) closeInlineEditor(true);
    const rect = svg.getBoundingClientRect();
    const pt = new DOMPoint(worldX, worldY).matrixTransform(viewportGroup.getScreenCTM());
    const screenX = pt.x - rect.left;
    const screenY = pt.y - rect.top;
    inlineEditor.style.left = `${Math.max(8, Math.min(Math.max(8, rect.width - 180), screenX))}px`;
    inlineEditor.style.top = `${Math.max(8, Math.min(Math.max(8, rect.height - 44), screenY))}px`;
    inlineEditor.value = initialText;
    inlineEditor.hidden = false;
    inlineEditor.focus();
    inlineEditor.select();

    const finish = (save) => {
      closeInlineEditor = null;
      inlineEditor.onblur = null;
      inlineEditor.onkeydown = null;
      inlineEditor.hidden = true;
      if (save && inlineEditor.value.trim()) {
        onCommit(inlineEditor.value.trim());
      }
    };
    closeInlineEditor = finish;
    inlineEditor.onblur = () => finish(true);
    inlineEditor.onkeydown = (e) => {
      if (e.key === 'Enter') { e.preventDefault(); finish(true); }
      if (e.key === 'Escape') { e.preventDefault(); finish(false); }
    };
  }

  function centerOn(worldX, worldY) {
    view.x = VIEW_W / 2 - worldX * view.scale;
    view.y = VIEW_H / 2 - worldY * view.scale;
  }

  function focusFinding(f) {
    closePopovers();
    const nodeOf = (id) => board.nodes.find(n => n.id === id);
    const edgeIdx = board.edges.findIndex(e => e.from === f.targetEdgeFrom && e.to === f.targetEdgeTo);
    const from = edgeIdx >= 0 && nodeOf(f.targetEdgeFrom);
    const to = edgeIdx >= 0 && nodeOf(f.targetEdgeTo);
    const node = nodeOf(f.targetNodeId);
    setMode('select');
    clearSelection();
    if (from && to) {
      selectedEdgeIdx = edgeIdx;
      pulseTarget = { type: 'edge', key: `${f.targetEdgeFrom}->${f.targetEdgeTo}` };
      const a = nodeRect(from);
      const b = nodeRect(to);
      centerOn((a.x + a.w / 2 + b.x + b.w / 2) / 2, (a.y + a.h / 2 + b.y + b.h / 2) / 2);
    } else if (node) {
      selectOnly('node', node.id);
      pulseTarget = { type: 'node', key: node.id };
      const r = nodeRect(node);
      centerOn(r.x + r.w / 2, r.y + r.h / 2);
    } else {
      // Nothing on the canvas to point at: the data layer is missing, so offer the palette.
      togglePopover(document.querySelector('[data-popover="palette-popover"]'));
    }
    renderInspector();
    renderBoard();
  }

  function renderFindings() {
    const sorted = [...findings].sort((a, b) => Number(Boolean(b.blocksHldGate)) - Number(Boolean(a.blocksHldGate)));
    findingsAnchor.hidden = sorted.length === 0;
    if (sorted.length === 0) closePopovers();
    findingsPill.textContent = `⚠️ 이슈 ${sorted.length}건`;
    findingsPill.classList.toggle('danger', sorted.some(f => f.blocksHldGate));
    findingsPopover.replaceChildren(...sorted.map(f => {
      const row = el('button', 'finding-row' + (f.blocksHldGate ? ' danger' : ''));
      row.type = 'button';
      row.append(el('strong', '', f.blocksHldGate ? '블로커' : '경고'), el('span', '', f.description));
      row.addEventListener('click', () => focusFinding(f));
      return row;
    }));
  }

  /* Curved Cubic Bezier path between the facing sides of two rects (a zero-size rect is the cursor) */
  function bezierBetween(src, dst) {
    const sx = src.x + src.w / 2;
    const sy = src.y + src.h / 2;
    const dx = dst.x + dst.w / 2;
    const dy = dst.y + dst.h / 2;
    const minBend = dst.w > 0 ? 40 : 0;
    const horizontal = Math.abs(dx - sx) >= Math.abs(dy - sy);

    let x1, y1, x2, y2, cx1, cy1, cx2, cy2;
    if (horizontal) {
      const dir = dx >= sx ? 1 : -1;
      x1 = sx + dir * (src.w / 2);
      y1 = sy;
      x2 = dx - dir * (dst.w / 2 + 4);
      y2 = dy;
      const offset = Math.max(minBend, Math.abs(x2 - x1) * 0.45);
      cx1 = x1 + dir * offset;
      cy1 = y1;
      cx2 = x2 - dir * offset;
      cy2 = y2;
    } else {
      const dir = dy >= sy ? 1 : -1;
      x1 = sx;
      y1 = sy + dir * (src.h / 2);
      x2 = dx;
      y2 = dy - dir * (dst.h / 2 + 4);
      const offset = Math.max(minBend, Math.abs(y2 - y1) * 0.45);
      cx1 = x1;
      cy1 = y1 + dir * offset;
      cx2 = x2;
      cy2 = y2 - dir * offset;
    }
    // Between tightly packed nodes the label would hide under the cards, so drop it below them.
    const tight = horizontal && Math.abs(x2 - x1) < 100;
    return {
      d: `M ${x1} ${y1} C ${cx1} ${cy1}, ${cx2} ${cy2}, ${x2} ${y2}`,
      midX: (x1 + x2) / 2,
      midY: tight ? Math.max(src.y + src.h, dst.y + dst.h) + 16 : (y1 + y2) / 2
    };
  }

  function connectionPreview() {
    const src = board.nodes.find(n => n.id === gesture.fromId);
    if (!src) return null;
    const target = nodeAt(gesture.cur, 10);
    if (target && target.id === src.id) return null; // still inside the source node
    const end = target ? nodeRect(target) : { x: gesture.cur.x, y: gesture.cur.y, w: 0, h: 0 };
    return { d: bezierBetween(nodeRect(src), end).d, targetId: target ? target.id : null };
  }

  function strokePath(points) {
    const f = (n) => n.toFixed(1);
    if (points.length < 3) return points.map((p, i) => `${i ? 'L' : 'M'} ${f(p.x)} ${f(p.y)}`).join(' ') + (points.length === 1 ? ' h 0' : '');
    // Quadratic segments through midpoints smooth out the sampled pointer positions.
    let d = `M ${f(points[0].x)} ${f(points[0].y)}`;
    for (let i = 1; i < points.length - 1; i++) {
      const p = points[i];
      const next = points[i + 1];
      d += ` Q ${f(p.x)} ${f(p.y)} ${f((p.x + next.x) / 2)} ${f((p.y + next.y) / 2)}`;
    }
    const last = points[points.length - 1];
    return `${d} L ${f(last.x)} ${f(last.y)}`;
  }

  /* One silhouette per kind. Returns the parts plus the box the text may use. */
  function nodeShape(kind, w, h) {
    if (kind === 'DATABASE') {
      const ry = Math.min(16, h * 0.15);
      const rx = w / 2;
      return {
        parts: [
          svgEl('path', 'node-card', { d: `M 0 ${ry} A ${rx} ${ry} 0 0 1 ${w} ${ry} V ${h - ry} A ${rx} ${ry} 0 0 1 0 ${h - ry} Z` }),
          svgEl('ellipse', 'node-cap', { cx: rx, cy: ry, rx, ry })
        ],
        textX: NODE_PAD, textRight: w - 14, midY: (ry * 2 + h) / 2 - 1
      };
    }
    if (kind === 'QUEUE') {
      const rx = 12;
      const ry = h / 2;
      return {
        parts: [
          svgEl('path', 'node-card', { d: `M ${rx} 0 H ${w - rx} A ${rx} ${ry} 0 0 1 ${w - rx} ${h} H ${rx} A ${rx} ${ry} 0 0 1 ${rx} 0 Z` }),
          svgEl('ellipse', 'node-cap', { cx: w - rx, cy: ry, rx, ry })
        ],
        textX: NODE_PAD, textRight: w - rx * 2 - 6, midY: ry
      };
    }
    const card = svgEl('rect', 'node-card', { width: w, height: h, rx: NODE_RADIUS });
    if (kind === 'EXTERNAL_API') {
      card.classList.add('external');
      const badgeText = svgEl('text', 'node-badge-text', { x: 34, y: 3.5 });
      badgeText.textContent = 'EXT ↗';
      return {
        parts: [card, svgEl('rect', 'node-badge', { x: 13, y: -8, width: 42, height: 16, rx: 8 }), badgeText],
        textX: NODE_PAD, textRight: w - 10, midY: h / 2 + 1
      };
    }
    // Left accent stripe follows the card's rounded corners.
    const r = NODE_RADIUS;
    const stripe = svgEl('path', 'node-stripe', {
      d: `M ${r} 0 H 6 V ${h} H ${r} A ${r} ${r} 0 0 1 0 ${h - r} V ${r} A ${r} ${r} 0 0 1 ${r} 0 Z`
    });
    return { parts: [card, stripe], textX: NODE_PAD, textRight: w - 12, midY: h / 2 };
  }

  // Pointer moves can outpace the display, so gestures paint at most once per frame.
  let renderFrame = 0;
  function requestRender() {
    if (!renderFrame) renderFrame = requestAnimationFrame(renderBoard);
  }

  // Every interactive group carries data-item/data-id; the pointer handlers below resolve hits from those.
  function renderBoard() {
    cancelAnimationFrame(renderFrame);
    renderFrame = 0;
    [stickyLayer, penLayer, edgeLayer, tempEdgeLayer, nodeLayer, textLayer, marqueeLayer].forEach(layer => layer.replaceChildren());

    const blockerNodeIds = new Set(findings.filter(f => f.blocksHldGate && f.targetNodeId).map(f => f.targetNodeId));
    const warnNodeIds = new Set(findings.filter(f => !f.blocksHldGate && f.targetNodeId).map(f => f.targetNodeId));
    const blockerEdges = new Set(findings.filter(f => f.blocksHldGate && f.targetEdgeFrom && f.targetEdgeTo).map(f => `${f.targetEdgeFrom}->${f.targetEdgeTo}`));
    const isSole = selectionSize() === 1;

    // 1. Sticky Notes
    stickies.forEach(st => {
      const isSelected = selectedStickyIds.has(st.id);
      const g = svgEl('g', 'sticky' + (isSelected ? ' selected' : ''), { transform: `translate(${st.x}, ${st.y})`, 'data-item': 'sticky', 'data-id': st.id });
      const rect = svgEl('rect', 'sticky-card', { width: STICKY_W, height: STICKY_H, rx: 4 });
      const txt = svgEl('text', 'sticky-text', { x: 12, y: 26 });
      txt.textContent = fitText(st.text, 12.5, 132);
      g.append(rect, txt);
      if (isSelected && isSole) {
        const hint = svgEl('text', 'sticky-hint', { x: 12, y: 74 });
        hint.textContent = '더블클릭 편집 · Del 삭제';
        g.append(hint);
      }
      stickyLayer.appendChild(g);
    });

    // 2. Freehand Pen Strokes
    freehandPaths.forEach((stroke, idx) => {
      const d = strokePath(stroke.points);
      const g = svgEl('g', '', { 'data-item': 'stroke', 'data-id': idx });
      g.append(svgEl('path', `pen-stroke pen-${stroke.color}`, { d }), svgEl('path', 'edge-hit', { d }));
      penLayer.appendChild(g);
    });

    // 3. Curved Bezier Edges
    const nodeMap = new Map(board.nodes.map(n => [n.id, n]));
    board.edges.forEach((edge, idx) => {
      const src = nodeMap.get(edge.from);
      const dst = nodeMap.get(edge.to);
      if (!src || !dst) return;
      const { d, midX, midY } = bezierBetween(nodeRect(src), nodeRect(dst));
      const edgeKey = `${edge.from}->${edge.to}`;
      const isDanger = blockerEdges.has(edgeKey);
      const isSelected = selectedEdgeIdx === idx;
      const isPulsed = pulseTarget && pulseTarget.type === 'edge' && pulseTarget.key === edgeKey;

      const g = svgEl('g', `edge ${edge.callMode}${isDanger ? ' danger' : ''}${isSelected ? ' selected' : ''}`, { 'data-item': 'edge', 'data-id': idx });
      const markerEnd = isDanger ? 'url(#arrow-danger)' : edge.callMode === 'ASYNC' ? 'url(#arrow-async)' : edge.callMode === 'REPLICATION' ? 'url(#arrow-rep)' : 'url(#arrow-normal)';

      const path = svgEl('path', 'edge-line' + (isPulsed ? ' svg-focus-pulse' : ''), { d, 'marker-end': markerEnd });
      const hit = svgEl('path', 'edge-hit', { d });

      const cbMark = edge.callMode === 'SYNC' ? (edge.hasTimeoutOrCb ? ' [CB]' : ' [No-CB!]') : '';
      const labelStr = `${edge.callMode}${cbMark}`;
      const pillW = Math.max(66, labelStr.length * 7.2 + 12);
      const pillBg = svgEl('rect', 'edge-pill', { x: midX - pillW / 2, y: midY - 11, width: pillW, height: 18, rx: 5 });
      const txt = svgEl('text', 'edge-text', { x: midX, y: midY + 2 });
      txt.textContent = labelStr;

      g.append(path, hit, pillBg, txt);
      edgeLayer.appendChild(g);
    });

    // 4. Live connection preview; it snaps to the node it would attach to
    const isConnecting = gesture && gesture.type === 'connect';
    const preview = isConnecting ? connectionPreview() : null;
    if (preview) tempEdgeLayer.appendChild(svgEl('path', 'edge-line preview', { d: preview.d, 'marker-end': 'url(#arrow-normal)' }));

    // 5. Nodes + 4 Hover Connection Ports + Resize Handle
    board.nodes.forEach(node => {
      const { w, h } = nodeRect(node);
      const isBlocker = blockerNodeIds.has(node.id);
      const isWarn = warnNodeIds.has(node.id);
      const isSelected = selectedNodeIds.has(node.id);
      const isTarget = isConnecting && (gesture.fromId === node.id || (preview && preview.targetId === node.id));
      const isPulsed = pulseTarget && pulseTarget.type === 'node' && pulseTarget.key === node.id;

      const g = svgEl('g', ['node-group', `kind-${node.kind}`, isConnecting && 'connecting', isSelected && 'selected', isBlocker ? 'blocker' : isWarn && 'warn'].filter(Boolean).join(' '), {
        transform: `translate(${node.x}, ${node.y})`, 'data-item': 'node', 'data-id': node.id
      });

      if (isSelected || isTarget) {
        g.appendChild(svgEl('rect', 'node-ring' + (isPulsed ? ' svg-focus-pulse' : ''), {
          x: -4, y: -4, width: w + 8, height: h + 8, rx: NODE_RADIUS + 4
        }));
      }

      const shape = nodeShape(node.kind, w, h);
      const textW = shape.textRight - shape.textX;
      const kindText = svgEl('text', 'node-kind', { x: shape.textX, y: shape.midY - 10 });
      const kindLabel = `${node.kind} · ${node.redundant ? 'HA' : 'Single'}`;
      const kindChars = Math.floor(textW / 6.1); // 10px monospace advance
      kindText.textContent = kindLabel.length > kindChars ? node.kind : kindLabel;
      const titleText = svgEl('text', 'node-title', { x: shape.textX, y: shape.midY + 14 });
      titleText.textContent = fitText(node.label, 14, textW);
      g.append(...shape.parts, kindText, titleText);

      if (isBlocker || isWarn) {
        const alertText = svgEl('text', 'node-alert', { x: w - 4, y: -8 });
        alertText.textContent = isBlocker ? 'BLOCKER' : 'SPOF';
        g.appendChild(alertText);
      }

      [[w / 2, 0], [w, h / 2], [w / 2, h], [0, h / 2]].forEach(([cx, cy]) => {
        g.appendChild(svgEl('circle', 'port-dot', { cx, cy, r: 6 }));
      });

      if (isSelected && isSole) {
        g.appendChild(svgEl('rect', 'resize-handle', { x: w - 3, y: h - 3, width: 12, height: 12, rx: 3 }));
      }
      nodeLayer.appendChild(g);
    });

    // 6. Free Text Labels
    textLabels.forEach(label => {
      const { w, h } = textRect(label);
      const g = svgEl('g', 'text-label' + (selectedTextIds.has(label.id) ? ' selected' : ''), {
        transform: `translate(${label.x}, ${label.y})`, 'data-item': 'text', 'data-id': label.id
      });
      const txt = svgEl('text', 'text-label-text', { x: TEXT_PAD, y: 19 });
      txt.textContent = label.text;
      g.append(svgEl('rect', 'text-label-box', { width: w, height: h, rx: 5 }), txt);
      textLayer.appendChild(g);
    });

    // 7. Marquee
    if (gesture && gesture.type === 'marquee' && gesture.moved) {
      const { x, y, w, h } = marqueeRect(gesture);
      marqueeLayer.appendChild(svgEl('rect', 'marquee-box', { x, y, width: w, height: h }));
    }

    pulseTarget = null;
    applyViewport();
  }

  /* ---------- Canvas gestures ---------- */
  const DRAG_SLOP = 3; // screen px before a press counts as a drag

  function marqueeRect(g) {
    return { x: Math.min(g.start.x, g.cur.x), y: Math.min(g.start.y, g.cur.y), w: Math.abs(g.cur.x - g.start.x), h: Math.abs(g.cur.y - g.start.y) };
  }

  function updateMarqueeSelection() {
    const m = marqueeRect(gesture);
    const hits = (r) => r.x <= m.x + m.w && r.x + r.w >= m.x && r.y <= m.y + m.h && r.y + r.h >= m.y;
    const apply = (set, base, items, rectOf) => {
      set.clear();
      base.forEach(id => set.add(id));
      items.forEach(item => { if (hits(rectOf(item))) set.add(item.id); });
    };
    apply(selectedNodeIds, gesture.base.node, board.nodes, nodeRect);
    apply(selectedStickyIds, gesture.base.sticky, stickies, stickyRect);
    apply(selectedTextIds, gesture.base.text, textLabels, textRect);
  }

  function itemAtTarget(target) {
    const g = target instanceof Element && svg.contains(target) ? target.closest('[data-item]') : null;
    return g && { type: g.dataset.item, id: g.dataset.id };
  }

  function removeItem(type, id) {
    if (type === 'node') {
      board.nodes = board.nodes.filter(n => n.id !== id);
      board.edges = board.edges.filter(e => e.from !== id && e.to !== id);
      delete nodeSizes[id];
    } else if (type === 'edge') {
      board.edges.splice(Number(id), 1);
    } else if (type === 'sticky') {
      stickies = stickies.filter(s => s.id !== id);
    } else if (type === 'text') {
      textLabels = textLabels.filter(t => t.id !== id);
    } else if (type === 'stroke') {
      freehandPaths.splice(Number(id), 1);
    }
  }

  function eraseAt(clientX, clientY) {
    const item = itemAtTarget(document.elementFromPoint(clientX, clientY));
    if (!item) return;
    if (!gesture.moved) { pushUndo(); gesture.moved = true; }
    removeItem(item.type, item.id);
    if (item.type === 'node' || item.type === 'edge') gesture.boardChanged = true;
    renderBoard(); // synchronous: the next sample hit-tests the updated DOM
  }

  function eraseAlong(e) {
    const { lastX, lastY } = gesture;
    const steps = Math.floor(Math.hypot(e.clientX - lastX, e.clientY - lastY) / 4);
    if (steps === 0) return;
    for (let i = 1; i <= steps; i++) {
      eraseAt(lastX + ((e.clientX - lastX) * i) / steps, lastY + ((e.clientY - lastY) * i) / steps);
    }
    gesture.lastX = e.clientX;
    gesture.lastY = e.clientY;
  }

  function connectNodes(fromId, target) {
    if (board.edges.some(edge => edge.from === fromId && edge.to === target.id)) return false;
    pushUndo();
    board.edges.push({
      from: fromId,
      to: target.id,
      callMode: target.kind === 'QUEUE' ? 'ASYNC' : 'SYNC',
      hasTimeoutOrCb: target.kind !== 'EXTERNAL_API'
    });
    return true;
  }

  // Ends whatever is in progress and repaints. Edits made so far stay (and stay undoable).
  function endGesture() {
    const ended = gesture;
    gesture = null;
    refreshCursor();
    if (ended && ended.boardChanged) {
      auditBoardLive();
    } else {
      renderInspector();
      renderBoard();
    }
  }

  function placeText(pt) {
    const x = snap(pt.x);
    const y = snap(pt.y - TEXT_H / 2);
    openInlineEditor(x, y, '', (val) => {
      pushUndo();
      const label = { id: newId('t'), x, y, text: val };
      textLabels.push(label);
      setMode('select');
      selectOnly('text', label.id);
      renderInspector();
      renderBoard();
    });
  }

  function editItem(type, item) {
    const field = type === 'node' ? 'label' : 'text';
    const [dx, dy] = type === 'node' ? [10, 24] : type === 'sticky' ? [8, 8] : [0, -4];
    openInlineEditor(item.x + dx, item.y + dy, item[field], (val) => {
      if (val === item[field]) return;
      pushUndo();
      item[field] = val;
      renderInspector();
      renderBoard();
    });
  }

  svg.addEventListener('wheel', (e) => {
    e.preventDefault();
    if (closeInlineEditor) closeInlineEditor(true); // it is positioned in screen space
    const { vbX, vbY } = clientToWorld(e);
    zoomAt(vbX, vbY, e.deltaY < 0 ? 1.1 : 0.9);
  }, { passive: false });

  svg.addEventListener('pointerdown', (e) => {
    if (e.button > 1 || (gesture && !gesture.awaiting)) return;
    if (closeInlineEditor) closeInlineEditor(true);
    const pt = clientToWorld(e);
    const press = { pointerId: e.pointerId, start: pt, cur: pt, clientX: e.clientX, clientY: e.clientY, moved: false };

    if (e.button === 1 || mode === 'pan' || spaceDown) {
      gesture = { ...press, type: 'pan', origX: view.x, origY: view.y };
      refreshCursor();
      return;
    }
    if (mode === 'pen') {
      pushUndo();
      gesture = { ...press, type: 'pen', stroke: { color: penColor, points: [{ x: pt.x, y: pt.y }] } };
      freehandPaths.push(gesture.stroke);
      renderBoard();
      return;
    }
    if (mode === 'eraser') {
      gesture = { ...press, type: 'erase', lastX: e.clientX, lastY: e.clientY };
      eraseAt(e.clientX, e.clientY);
      return;
    }

    const item = itemAtTarget(e.target);
    if (mode === 'text') {
      const label = item && item.type === 'text' && textLabels.find(t => t.id === item.id);
      if (label) editItem('text', label); else placeText(pt);
      return;
    }
    if (mode === 'arrow') {
      if (gesture) { // second click of click-to-click connecting
        gesture = { ...gesture, awaiting: false, secondClick: true, pointerId: e.pointerId, cur: pt };
      } else {
        const node = nodeAt(pt, 10);
        if (node) gesture = { ...press, type: 'connect', fromId: node.id };
      }
      renderBoard();
      return;
    }

    // Select mode
    if (item && item.type === 'node') {
      if (e.target.classList.contains('port-dot')) {
        gesture = { ...press, type: 'connect', fromId: item.id };
        renderBoard();
        return;
      }
      if (e.target.classList.contains('resize-handle')) {
        const { w, h } = nodeRect(board.nodes.find(n => n.id === item.id));
        gesture = { ...press, type: 'resize', nodeId: item.id, w, h };
        return;
      }
    }
    if (item && item.type === 'edge') {
      clearSelection();
      selectedEdgeIdx = Number(item.id);
    } else if (item && selectionSets[item.type]) {
      const set = selectionSets[item.type];
      selectedEdgeIdx = null;
      const wasSelected = set.has(item.id);
      if (e.shiftKey && wasSelected) {
        set.delete(item.id);
      } else {
        if (e.shiftKey) set.add(item.id);
        else if (!wasSelected) selectOnly(item.type, item.id);
        const items = [
          ...board.nodes.filter(n => selectedNodeIds.has(n.id)),
          ...stickies.filter(s => selectedStickyIds.has(s.id)),
          ...textLabels.filter(t => selectedTextIds.has(t.id))
        ].map(ref => ({ ref, x: ref.x, y: ref.y }));
        // Pressing one item of a group keeps the group for dragging; a plain click narrows to that item.
        gesture = { ...press, type: 'drag', items, anchor: items.find(i => i.ref.id === item.id), item, narrowOnClick: wasSelected };
      }
    } else {
      if (!e.shiftKey) clearSelection();
      selectedEdgeIdx = null;
      gesture = {
        ...press,
        type: 'marquee',
        base: { node: [...selectedNodeIds], sticky: [...selectedStickyIds], text: [...selectedTextIds] }
      };
    }
    renderInspector();
    renderBoard();
  });

  // Selecting re-renders the board on pointerdown, which removes the pressed element, so browsers
  // never dispatch click/dblclick. Use the second mousedown and hit-test the board model instead.
  svg.addEventListener('mousedown', (e) => {
    // Middle button would start autoscroll; an editor opened by this press must keep its focus.
    if (e.button === 1 || !inlineEditor.hidden) { e.preventDefault(); return; }
    if (e.detail !== 2 || e.button !== 0 || mode !== 'select' || spaceDown) return;
    if (gesture && (gesture.type === 'connect' || gesture.type === 'resize')) return;
    const pt = clientToWorld(e);
    const topmost = (items, rectOf) => [...items].reverse().find(item => contains(rectOf(item), pt));
    const text = topmost(textLabels, textRect);
    const node = !text && nodeAt(pt);
    const sticky = !text && !node && topmost(stickies, stickyRect);
    const item = text || node || sticky;
    if (!item) return;
    e.preventDefault();
    endGesture();
    editItem(text ? 'text' : node ? 'node' : 'sticky', item);
  });

  window.addEventListener('pointermove', (e) => {
    if (!gesture || (e.pointerId !== gesture.pointerId && !gesture.awaiting)) return;
    if (e.buttons === 0 && !gesture.awaiting) { endGesture(); return; } // the release was never delivered
    const pt = clientToWorld(e);
    gesture.cur = pt;

    if (gesture.type === 'pan') {
      view.x = gesture.origX + (pt.vbX - gesture.start.vbX);
      view.y = gesture.origY + (pt.vbY - gesture.start.vbY);
      applyViewport();
      return;
    }
    if (gesture.type === 'erase') { eraseAlong(e); return; }
    if (gesture.type === 'pen') {
      const { points } = gesture.stroke;
      const last = points[points.length - 1];
      if (Math.hypot(pt.x - last.x, pt.y - last.y) * view.scale < 1.5) return;
      points.push({ x: pt.x, y: pt.y });
      requestRender();
      return;
    }

    const isPastSlop = Math.hypot(e.clientX - gesture.clientX, e.clientY - gesture.clientY) >= DRAG_SLOP;
    if (gesture.type === 'connect') {
      gesture.moved = gesture.moved || isPastSlop;
      requestRender();
      return;
    }
    if (!gesture.moved && !isPastSlop) return;
    gesture.moved = true;

    if (gesture.type === 'marquee') {
      updateMarqueeSelection();
    } else if (gesture.type === 'drag') {
      // Snap the grabbed item and shift the rest by the same amount, so the group keeps its layout.
      const { anchor } = gesture;
      const dx = snap(anchor.x + pt.x - gesture.start.x) - anchor.x;
      const dy = snap(anchor.y + pt.y - gesture.start.y) - anchor.y;
      if (anchor.ref.x === anchor.x + dx && anchor.ref.y === anchor.y + dy) return;
      if (!gesture.hasUndo) { pushUndo(); gesture.hasUndo = true; }
      gesture.items.forEach(i => { i.ref.x = i.x + dx; i.ref.y = i.y + dy; });
    } else if (gesture.type === 'resize') {
      const fit = (v, min, max) => Math.max(min, Math.min(max, Math.round(v / 4) * 4));
      const w = fit(gesture.w + pt.x - gesture.start.x, NODE_MIN_W, NODE_MAX_W);
      const h = fit(gesture.h + pt.y - gesture.start.y, NODE_MIN_H, NODE_MAX_H);
      const now = nodeRect(board.nodes.find(n => n.id === gesture.nodeId));
      if (now.w === w && now.h === h) return;
      if (!gesture.hasUndo) { pushUndo(); gesture.hasUndo = true; }
      nodeSizes[gesture.nodeId] = { w, h };
    }
    requestRender();
  });

  window.addEventListener('pointerup', (e) => {
    if (!gesture || gesture.awaiting || e.pointerId !== gesture.pointerId) return;
    if (gesture.type === 'connect') {
      const target = nodeAt(clientToWorld(e), 10);
      if (target && target.id !== gesture.fromId) {
        gesture.boardChanged = connectNodes(gesture.fromId, target);
      } else if (mode === 'arrow' && !gesture.moved && !gesture.secondClick) {
        gesture.awaiting = true; // plain click on a node: the next click picks the target
        return;
      }
    } else if (gesture.type === 'drag' && !gesture.moved && gesture.narrowOnClick && !e.shiftKey) {
      selectOnly(gesture.item.type, gesture.item.id);
    }
    endGesture();
  });

  window.addEventListener('pointercancel', (e) => {
    if (gesture && e.pointerId === gesture.pointerId) endGesture();
  });

  // Keyboard shortcuts (Space=Pan, Delete=Remove, Ctrl+Z/Y=Undo/Redo, ?=Help)
  window.addEventListener('keydown', (e) => {
    if (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA' || e.target.tagName === 'SELECT') return;
    // Off the whiteboard, Space keeps its native role (scrolling, pressing the focused button).
    if (document.querySelector('dialog[open]') || !screens.room.classList.contains('active')) return;
    if (e.target.closest('.room-bar, .chat-pane, .popover')) return;
    if (e.code === 'Space') { e.preventDefault(); spaceDown = true; refreshCursor(); return; }
    if (e.key === 'Escape') {
      if (gesture) { endGesture(); return; }
      clearSelection();
      setMode('select');
      renderInspector();
      renderBoard();
      return;
    }
    if (gesture && !gesture.awaiting) return; // finish the current drag first
    if (e.key === '?') { e.preventDefault(); shortcutsDialog.showModal(); return; }
    if (e.key === 'Delete' || e.key === 'Backspace') { deleteSelected(); return; }
    if (e.ctrlKey || e.metaKey) {
      if (e.code === 'KeyZ') { e.preventDefault(); if (e.shiftKey) doRedo(); else doUndo(); }
      if (e.code === 'KeyY') { e.preventDefault(); doRedo(); }
      return;
    }
    if (e.altKey || e.repeat) return;
    // e.code keeps the shortcuts working while a Korean IME is active.
    const toolMode = { KeyV: 'select', KeyH: 'pan', KeyA: 'arrow', KeyT: 'text', KeyP: 'pen', KeyE: 'eraser' }[e.code];
    if (toolMode) setMode(toolMode);
    if (e.code === 'KeyN') addSticky();
  });
  window.addEventListener('keyup', (e) => {
    if (e.code === 'Space') { spaceDown = false; refreshCursor(); }
  });
  // Releases in another window never reach us, so do not leave pan mode or a drag stuck on.
  window.addEventListener('blur', () => {
    spaceDown = false;
    if (gesture) endGesture(); else refreshCursor();
  });

  async function auditBoardLive() {
    renderInspector();
    renderBoard(); // show the edit immediately; findings repaint once the audit returns
    const seq = ++auditSeq;
    try {
      const res = await fetch('/api/v1/whiteboard/audit', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(board)
      });
      const latest = res.ok ? await res.json() : findings;
      if (seq !== auditSeq) return; // a newer edit or session already superseded this audit
      findings = latest;
    } catch (_) {}
    // Clears a resolved blocker outline, unless that would interrupt typing a node name.
    if (!floatingInspector.contains(document.activeElement)) renderInspector();
    renderFindings();
    renderBoard();
  }

  /* ==================== CHAT ==================== */
  function appendMessage(role, text) {
    const msg = el('div', `msg ${role}`);
    msg.append(el('p', '', text));
    chatScroll.append(msg);
    return msg;
  }

  function evidenceDetails(turn) {
    const ev = turn.evaluation;
    const satisfied = ev.satisfiedCheckpoints || [];
    const gaps = ev.detectedGaps || [];
    const details = el('details', 'evidence');
    details.append(el('summary', '', '평가 근거 보기'));

    const facts = [ev.oralDepth, ev.evidenceGrade, `충족 ${satisfied.length} / 누락 ${gaps.length}`];
    if (turn.traceId) facts.push(turn.traceId.slice(0, 8));
    details.append(el('p', 'mono', facts.join(' · ')));
    if (ev.bluffingDetected) details.append(el('p', '', '과장이나 오개념으로 보이는 표현이 있습니다.'));
    if (turn.holdReason) details.append(el('p', '', humanize(turn.holdReason)));

    const list = el('ul');
    satisfied.forEach(s => list.append(el('li', 'met', s)));
    gaps.forEach(g => list.append(el('li', 'missed', g)));
    if (list.childElementCount > 0) details.append(list);

    const dev = el('p', 'mono dev-only', `${turn.judgeRoute === 'FRONTIER_API_FALLBACK' ? 'FALLBACK' : 'LOCAL'} · ${ev.nextProbeLens} `);
    if (turn.traceId) dev.append(traceLink(turn.traceId));
    details.append(dev);
    return details;
  }

  function renderChat() {
    chatScroll.replaceChildren();
    if (!session) return;
    const firstStage = session.turns.length > 0 ? session.turns[0].stageAtSubmission : session.currentStage;
    appendMessage('interviewer', humanize(stagePrompts[firstStage]));

    session.turns.forEach(t => {
      const ev = t.evaluation;
      appendMessage('candidate', t.candidateAnswer);
      if (ev.abstained) {
        chatScroll.append(el('p', 'abstain-note', `판정 보류 (ABSTAIN) · ${ABSTAIN_REASONS[ev.abstainReason] || ev.abstainReason || '추가 설명이 필요합니다.'}`));
      }

      const completed = t.stageAfterEvaluation === 'COMPLETED';
      const nextPrompt = t.advanced && !completed ? stagePrompts[t.stageAfterEvaluation] || '' : '';
      // The rubric judge appends the next prompt to its reply; show that prompt on its own under the stage divider.
      const reply = completed ? (ev.followupQuestion || session.currentPrompt) : nextPrompt ? ev.followupQuestion.replace(nextPrompt, () => '') : ev.followupQuestion;
      appendMessage('interviewer', humanize(reply)).append(evidenceDetails(t));
      if (nextPrompt) {
        chatScroll.append(el('p', 'stage-divider', stageLabel(t.stageAfterEvaluation)));
        appendMessage('interviewer', humanize(nextPrompt));
      }
    });
    chatScroll.scrollTop = chatScroll.scrollHeight;
  }

  async function submitTurn() {
    if (!session || isSubmitting) return;
    if (session.currentStage === 'COMPLETED') return switchScreen('report');
    const text = answerInput.value.trim();
    if (!text) {
      statusMsg.textContent = '답변을 입력해 주세요.';
      answerInput.focus();
      return;
    }
    const sessionId = session.sessionId;
    isSubmitting = true;
    setBusy(submitTurnBtn, '확인 중...');
    statusMsg.textContent = '';
    try {
      const res = await fetch(`/api/v1/sessions/${sessionId}/turns`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ candidateAnswer: text, whiteboard: board })
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const updated = await res.json();
      if (!session || session.sessionId !== sessionId) return; // left the room while waiting
      session = updated;
      stagePrompts[session.currentStage] = session.currentPrompt;
      findings = session.latestFindings || [];
      if (answerInput.value.trim() === text) answerInput.value = '';
      if (session.currentStage === 'COMPLETED') { pauseTimer(); renderTimer(); }
      renderFindings();
      renderBoard();
      renderChat();
      if (screens.report.classList.contains('active')) renderReport();
    } catch (_) {
      if (session && session.sessionId === sessionId) statusMsg.textContent = '보내지 못했습니다. 다시 시도해 주세요.';
    } finally {
      isSubmitting = false;
      setBusy(submitTurnBtn, '', '보내기');
      if (session) renderProgress();
    }
  }

  /* ==================== STEP 4: REPORT ==================== */
  function renderReport() {
    reportContent.replaceChildren();
    if (!session) return;
    if (session.turns.length === 0) {
      const empty = el('div', 'report-empty');
      empty.append(el('h2', '', '아직 제출한 답변이 없습니다'), el('p', '', '면접실에서 답변을 한 번 이상 보내면 리포트가 만들어집니다.'));
      reportContent.append(empty);
      return;
    }

    const turns = session.turns;
    const depthRank = { I1: 1, I2: 2, I3: 3, I4: 4, I5: 5 };
    const avgDepth = (turns.reduce((acc, t) => acc + (depthRank[t.evaluation.oralDepth] || 2), 0) / turns.length).toFixed(1);
    const bluffCount = turns.filter(t => t.evaluation.bluffingDetected).length;
    const passedCount = turns.filter(t => t.advanced).length;
    const blockerCount = findings.filter(f => f.blocksHldGate).length;
    const completed = session.currentStage === 'COMPLETED';

    const hero = el('div', 'report-hero');
    hero.innerHTML = `
      <div>
        <h2>${escapeHtml(session.scenarioTitle)}</h2>
        <p>${completed ? '면접 완료' : `${escapeHtml(stageLabel(session.currentStage))} 단계까지 진행`} · 답변 ${turns.length}회</p>
      </div>
      <div class="report-score"><span>평균 깊이</span><strong>I${avgDepth}</strong></div>
    `;

    const pctGate = Math.round((passedCount / turns.length) * 100);
    const axes = [
      ['수직 깊이', `I${avgDepth} / I5`, Math.round((Number(avgDepth) / 5) * 100)],
      ['단계 통과율', `${pctGate}%`, pctGate],
      ['화이트보드 안정성', blockerCount === 0 ? '정상' : `블로커 ${blockerCount}건`, blockerCount === 0 ? 100 : 45],
      ['과장·오개념 방어', bluffCount === 0 ? '감지 없음' : `${bluffCount}건 감지`, bluffCount === 0 ? 100 : Math.max(20, 100 - bluffCount * 35)]
    ];
    const bars = el('div', 'axis-list');
    bars.innerHTML = axes.map(([label, value, pct]) => `
      <div class="axis"><span>${label}</span><div class="bar-track"><div class="bar-fill" style="width:${pct}%"></div></div><strong>${value}</strong></div>
    `).join('');
    reportContent.append(hero, bars, ...turns.map(renderTurnReview), renderCalibration());
  }

  function renderTurnReview(t) {
    const ev = t.evaluation;
    const gaps = ev.detectedGaps || [];
    const review = el('section', 'turn-review');
    review.innerHTML = `
      <div class="turn-head">
        <h3>${t.turnIndex}. ${escapeHtml(stageLabel(t.stageAtSubmission))}</h3>
        <span class="mono">${ev.abstained ? '판정 보류 (ABSTAIN)' : `${escapeHtml(ev.oralDepth)} · ${escapeHtml(ev.evidenceGrade)}`}</span>
      </div>
      <div class="compare">
        <div><h4>내 답변</h4><p>${escapeHtml(t.candidateAnswer)}</p></div>
        <div><h4>보강 포인트</h4>${gaps.length > 0
          ? `<ul>${gaps.map(g => `<li>${escapeHtml(g)}</li>`).join('')}</ul>`
          : `<p>${ev.abstained ? '구성 요소와 데이터 흐름, 선택 이유를 더 구체적으로 설명해 보세요.' : '핵심 체크포인트를 모두 충족했습니다.'}</p>`}</div>
      </div>
    `;
    const rate = el('div', 'rate-row');
    rate.append(el('span', '', '이 질문이 실제 면접 같았나요?'));
    [['REALISTIC', '실제 같음'], ['OFF_TARGET', '어색함']].forEach(([key, label]) => {
      const btn = el('button', 'choice', label);
      btn.type = 'button';
      btn.disabled = Boolean(savedCalibration);
      btn.setAttribute('aria-pressed', String(turnRatings[t.turnIndex] === key));
      btn.addEventListener('click', () => {
        turnRatings[t.turnIndex] = key;
        rate.querySelectorAll('.choice').forEach(b => b.setAttribute('aria-pressed', String(b === btn)));
      });
      rate.append(btn);
    });
    review.append(rate);
    return review;
  }

  // ADR-004 holdout calibration; the server keeps only the first record per session.
  function renderCalibration() {
    const row = el('div', 'calibration');
    const status = el('span', '', savedCalibration ? '평가를 저장했습니다. 감사합니다.' : 'AI 판정이 실제 면접관 기준과 맞았나요?');
    status.setAttribute('role', 'status');
    row.append(status);
    [['AGREE', '동의'], ['TOO_LENIENT', '후함'], ['TOO_STRICT', '깐깐함']].forEach(([key, label]) => {
      const btn = el('button', 'choice', label);
      btn.type = 'button';
      btn.disabled = Boolean(savedCalibration);
      btn.setAttribute('aria-pressed', String(Boolean(savedCalibration) && savedCalibration.calib === key));
      btn.addEventListener('click', () => submitCalibration(key, row, status));
      row.append(btn);
    });
    if (savedCalibration) row.append(el('span', 'mono dev-only', `Langfuse ${savedCalibration.langfuseScoresPublished}건`));
    return row;
  }

  async function submitCalibration(calibKey, row, status) {
    const sessionId = session.sessionId;
    const buttons = row.querySelectorAll('.choice');
    buttons.forEach(b => { b.disabled = true; });
    try {
      const res = await fetch(`/api/v1/sessions/${sessionId}/feedback`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          turnRatings: session.turns.map(t => ({ turnIndex: t.turnIndex, probeQuality: turnRatings[t.turnIndex] || 'REALISTIC' })),
          finalCalibration: calibKey
        })
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();
      refreshHoldoutStats();
      if (!session || session.sessionId !== sessionId) return;
      savedCalibration = { calib: calibKey, langfuseScoresPublished: data.langfuseScoresPublished ?? 0 };
      const scrollTop = reportContent.scrollTop;
      renderReport();
      reportContent.scrollTop = scrollTop;
    } catch (_) {
      status.textContent = '저장하지 못했습니다. 다시 시도해 주세요.';
      buttons.forEach(b => { b.disabled = false; });
    }
  }

  async function refreshHoldoutStats() {
    try {
      const res = await fetch('/api/v1/feedback/summary');
      if (!res.ok) return;
      const s = await res.json();
      byId('dev-holdout').textContent = s.totalSessions === 0
        ? '0세션'
        : `${s.totalSessions}세션 · 현실성 ${(s.realisticProbeRate * 100).toFixed(0)}% · 동의 ${(s.judgmentAgreementRate * 100).toFixed(0)}%`;
    } catch (_) {}
  }

  /* ==================== EVENT WIRING ==================== */
  renderThemeToggle();
  document.querySelectorAll('.theme-toggle').forEach(btn => btn.addEventListener('click', toggleTheme));
  let savedDev = null;
  try { savedDev = localStorage.getItem(DEV_KEY); } catch (_) {}
  setDevMode(savedDev === 'on');
  byId('dev-toggle').addEventListener('change', (e) => setDevMode(e.target.checked));

  document.querySelectorAll('[data-popover]').forEach(btn => btn.addEventListener('click', () => togglePopover(btn)));
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closePopovers(); });
  byId('shortcuts-btn').addEventListener('click', () => shortcutsDialog.showModal());
  byId('close-shortcuts-btn').addEventListener('click', () => shortcutsDialog.close());
  shortcutsDialog.addEventListener('click', (e) => { if (e.target === shortcutsDialog) shortcutsDialog.close(); });

  byId('enter-scenarios-btn').addEventListener('click', () => {
    switchScreen('scenarios');
    if (scenarios.length === 0) loadScenarios();
  });
  byId('enter-resume-btn').addEventListener('click', () => switchScreen('resume'));
  document.querySelectorAll('[data-go="home"]').forEach(btn => btn.addEventListener('click', leaveInterview));
  byId('leave-room-btn').addEventListener('click', leaveInterview);
  leaveDialog.addEventListener('close', () => { if (leaveDialog.returnValue === 'leave') goHome(); });
  byId('go-report-btn').addEventListener('click', () => switchScreen('report'));
  byId('back-to-room-btn').addEventListener('click', () => switchScreen('room'));

  byId('scenario-search').addEventListener('input', renderScenarioList);
  startInterviewBtn.addEventListener('click', () => {
    const sessionMode = document.querySelector('input[name="session-mode"]:checked').value;
    startSession('/api/v1/sessions', { scenarioId: selectedScenarioId, mode: sessionMode }, startInterviewBtn, scenarioError);
  });

  resumeFile.addEventListener('change', () => uploadResume(resumeFile.files[0]));
  byId('resume-sample-btn').addEventListener('click', () => showProjects(SAMPLE_PROJECTS, '샘플 프로젝트를 골라 보세요'));
  byId('resume-reset-btn').addEventListener('click', () => showUpload());
  startResumeBtn.addEventListener('click', () => {
    if (!selectedProject) return;
    startSession('/api/v1/sessions/resume-custom', {
      projectTitle: selectedProject.title,
      resumeText: selectedProject.rawExcerpt
    }, startResumeBtn, resumeError);
  });
  // Handled on the whole screen so a near miss does not make the browser open the PDF instead.
  screens.resume.addEventListener('dragover', (e) => {
    e.preventDefault();
    resumeDropzone.classList.add('dragging');
  });
  screens.resume.addEventListener('dragleave', (e) => {
    if (!screens.resume.contains(e.relatedTarget)) resumeDropzone.classList.remove('dragging');
  });
  screens.resume.addEventListener('drop', (e) => {
    e.preventDefault();
    resumeDropzone.classList.remove('dragging');
    if (!byId('resume-upload').hidden) uploadResume(e.dataTransfer.files[0]);
  });

  byId('undo-btn').addEventListener('click', doUndo);
  byId('redo-btn').addEventListener('click', doRedo);
  zoomLabel.addEventListener('click', () => { view = { x: 0, y: 0, scale: 1 }; applyViewport(); });
  document.querySelectorAll('.dock-btn[data-mode]').forEach(b => b.addEventListener('click', () => setMode(b.dataset.mode)));
  document.querySelectorAll('.color-dot').forEach(dot => {
    dot.addEventListener('click', () => {
      penColor = dot.dataset.color;
      document.querySelectorAll('.color-dot').forEach(d => d.classList.toggle('active', d === dot));
    });
  });
  byId('clear-pen-btn').addEventListener('click', () => {
    if (freehandPaths.length === 0) return;
    pushUndo();
    freehandPaths = [];
    renderBoard();
  });

  // New items land near the middle of what is currently visible, cascading so they do not stack exactly.
  function spawnPoint(width, height, count) {
    const offset = (count % 6) * GRID_SNAP;
    return {
      x: snap((VIEW_W / 2 - view.x) / view.scale - width / 2 + offset),
      y: snap((VIEW_H / 2 - view.y) / view.scale - height / 2 + offset)
    };
  }

  function addSticky() {
    pushUndo();
    const id = newId('st');
    stickies.push({ id, ...spawnPoint(STICKY_W, STICKY_H, stickies.length), text: '메모' });
    setMode('select');
    selectOnly('sticky', id);
    renderInspector();
    renderBoard();
  }
  byId('add-sticky-btn').addEventListener('click', addSticky);

  document.querySelectorAll('.add-node-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      pushUndo();
      const kind = btn.dataset.kind;
      const id = newId('n');
      const count = board.nodes.filter(n => n.kind === kind).length + 1;
      board.nodes.push({
        id,
        label: `${NEW_NODE_LABELS[kind]} ${count}`,
        kind,
        redundant: ['SERVICE', 'GATEWAY', 'CLIENT'].includes(kind),
        ...spawnPoint(NODE_W, NODE_H, board.nodes.length)
      });
      btn.blur(); // so Ctrl+Z right after adding reaches the whiteboard
      closePopovers();
      setMode('select');
      selectOnly('node', id);
      auditBoardLive();
    });
  });

  hintBtn.addEventListener('click', () => setHintOpen(hintPanel.hidden));
  submitTurnBtn.addEventListener('click', submitTurn);
  answerInput.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); submitTurn(); }
  });

  async function loadScenarios() {
    try {
      const res = await fetch('/api/v1/scenarios');
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      scenarios = await res.json();
      byId('scenario-count').textContent = String(scenarios.length);
      renderScenarioList();
      if (scenarios.length > 0) selectScenario(scenarios[0].scenarioId);
    } catch (_) {
      byId('scenario-list').replaceChildren(el('p', 'empty-note', '문제를 불러오지 못했습니다. 잠시 후 다시 들어와 주세요.'));
    }
  }

  loadScenarios();
  refreshHoldoutStats();
})();
