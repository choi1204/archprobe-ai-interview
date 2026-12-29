(() => {
  const STAGES = [
    { id: 'REQUIREMENTS', num: '1', label: '요구사항' },
    { id: 'API_CONTRACT', num: '2', label: 'API 계약' },
    { id: 'HIGH_LEVEL_DESIGN', num: '3', label: 'HLD 화이트보드' },
    { id: 'DEEP_DIVE', num: '4', label: 'Deep Dive' },
    { id: 'COMPLETED', num: '✓', label: '완료' }
  ];

  const KIND_COLORS = {
    CLIENT: '#38bdf8',
    GATEWAY: '#818cf8',
    SERVICE: '#4f8cff',
    CACHE: '#f43f5e',
    QUEUE: '#10b981',
    DATABASE: '#f59e0b',
    EXTERNAL_API: '#a855f7'
  };

  const STAGE_COACH = {
    REQUIREMENTS: '🧭 Step 1 (요구사항): 아직 화이트보드를 안 그려도 됩니다! 피크 RPS·목표 지연·정합성 vs 가용성 우선순위를 답해보세요.',
    API_CONTRACT: '🧭 Step 2 (API 계약): 중복 방지(멱등 키/유니크 제약)와 실패·품절 시 응답 상태 코드 계약을 정리해 주세요.',
    HIGH_LEVEL_DESIGN: '🧭 Step 3 (HLD 화이트보드): 노드 위 파란 점을 드래그해 연결하세요! 더블클릭=이름 편집, 휠=확대/축소, Space+드래그=이동.',
    DEEP_DIVE: '🧭 Step 4 (Deep Dive): 방금 그린 구조에서 핫키·크래시·장애 복구 경계를 집중 파고듭니다.',
    COMPLETED: '🎉 모든 단계를 통과했습니다! 상단 [③ 분석 리포트]에서 종합 평가와 보강 가이드를 확인하세요.'
  };

  const NODE_W = 168;
  const NODE_H = 66;
  const GRID_SNAP = 24;
  const svgNs = 'http://www.w3.org/2000/svg';
  const langfuseMeta = document.querySelector('meta[name="langfuse-base-url"]');
  const LANGFUSE_BASE_URL = (langfuseMeta && langfuseMeta.content) || 'http://localhost:3000';

  let scenarios = [];
  let selectedScenarioId = null;
  let lobbyQuery = '';
  let lobbyLevelFilter = 'ALL';
  let session = null;
  let sessionStartMs = null;
  let timerInterval = null;

  // Whiteboard state + Undo/Redo stacks (Google Meet / FigJam style)
  let board = { scenarioId: '', nodes: [], edges: [] };
  let stickies = []; // { id, x, y, text }
  let freehandPaths = []; // { color, points: [{x,y}] }
  let undoStack = [];
  let redoStack = [];
  let findings = [];

  // Canvas viewport transform (Zoom & Pan)
  let view = { x: 0, y: 0, scale: 1 };
  let mode = 'select'; // select | pan | pen
  let penColor = '#f8fafc';
  let spaceDown = false;
  let selectedNodeId = null;
  let selectedEdgeIdx = null;
  let selectedStickyId = null;
  let pulseTarget = null;

  // Active pointer gestures
  let draggingNode = null;
  let draggingSticky = null;
  let panning = null;
  let portDrag = null; // { fromId, startX, startY, curX, curY }
  let activePenStroke = null;

  let turnRatings = {};
  let isSubmitting = false;
  let savedCalibration = null;

  // DOM refs
  const screens = {
    lobby: document.getElementById('screen-lobby'),
    room: document.getElementById('screen-room'),
    report: document.getElementById('screen-report')
  };
  const svg = document.getElementById('arch-svg');
  const viewportGroup = document.getElementById('viewport-group');
  const stickyLayer = document.getElementById('sticky-layer');
  const penLayer = document.getElementById('pen-layer');
  const edgeLayer = document.getElementById('edge-layer');
  const tempEdgeLayer = document.getElementById('temp-edge-layer');
  const nodeLayer = document.getElementById('node-layer');
  const floatingInspector = document.getElementById('floating-inspector');
  const inlineEditor = document.getElementById('inline-editor');
  const findingsStrip = document.getElementById('findings-strip');
  const chatScroll = document.getElementById('chat-scroll');
  const answerInput = document.getElementById('answer-input');
  const statusMsg = document.getElementById('status-msg');
  const submitTurnBtn = document.getElementById('submit-turn-btn');
  const headerRouteBadge = document.getElementById('header-route-badge');
  const roomBlockerBadge = document.getElementById('room-blocker-badge');
  const roomBriefDrawer = document.getElementById('room-brief-drawer');
  const coachText = document.getElementById('coach-text');
  const zoomLabel = document.getElementById('zoom-label');
  const penColorsBar = document.getElementById('pen-colors');
  const hintChipsEl = document.getElementById('hint-chips');
  const reportContent = document.getElementById('report-content');
  const resumeModal = document.getElementById('resume-modal');

  function escapeHtml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function snap(v) { return Math.round(v / GRID_SNAP) * GRID_SNAP; }

  function pushUndo() {
    undoStack.push(JSON.stringify({ board, stickies, freehandPaths }));
    if (undoStack.length > 40) undoStack.shift();
    redoStack = [];
  }

  function doUndo() {
    if (undoStack.length === 0) return;
    redoStack.push(JSON.stringify({ board, stickies, freehandPaths }));
    const prev = JSON.parse(undoStack.pop());
    board = prev.board;
    stickies = prev.stickies;
    freehandPaths = prev.freehandPaths;
    selectedNodeId = null;
    selectedEdgeIdx = null;
    selectedStickyId = null;
    auditBoardLive();
  }

  function doRedo() {
    if (redoStack.length === 0) return;
    undoStack.push(JSON.stringify({ board, stickies, freehandPaths }));
    const next = JSON.parse(redoStack.pop());
    board = next.board;
    stickies = next.stickies;
    freehandPaths = next.freehandPaths;
    auditBoardLive();
  }

  function switchScreen(name) {
    Object.entries(screens).forEach(([k, el]) => el.classList.toggle('active', k === name));
    document.querySelectorAll('.screen-btn').forEach(b => b.classList.toggle('active', b.dataset.screen === name));
    if (name === 'report') renderReport();
  }

  function clientToWorld(evt) {
    const rect = svg.getBoundingClientRect();
    const vbX = ((evt.clientX - rect.left) / rect.width) * 1100;
    const vbY = ((evt.clientY - rect.top) / rect.height) * 620;
    return {
      x: (vbX - view.x) / view.scale,
      y: (vbY - view.y) / view.scale,
      vbX,
      vbY
    };
  }

  function applyViewport() {
    viewportGroup.setAttribute('transform', `translate(${view.x.toFixed(1)}, ${view.y.toFixed(1)}) scale(${view.scale.toFixed(3)})`);
    zoomLabel.textContent = `${Math.round(view.scale * 100)}%`;
  }

  function setMode(nextMode) {
    mode = nextMode;
    document.querySelectorAll('.dock-btn[data-mode]').forEach(b => b.classList.toggle('active', b.dataset.mode === mode));
    penColorsBar.hidden = mode !== 'pen';
    svg.style.cursor = mode === 'pan' ? 'grab' : mode === 'pen' ? 'crosshair' : 'default';
  }

  /* ==================== SCREEN 1: LOBBY ==================== */
  function levelBucket(targetLevel) {
    const s = String(targetLevel || '').toLowerCase();
    return (s.includes('staff') || s.includes('principal') || s.includes('5년')) ? 'Staff+' : 'Senior';
  }

  function renderLobbyFilters() {
    const el = document.getElementById('lobby-filters');
    el.innerHTML = '';
    ['ALL', 'Senior', 'Staff+'].forEach(lv => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'filter-chip' + (lobbyLevelFilter === lv ? ' active' : '');
      btn.textContent = lv === 'ALL' ? `전체 (${scenarios.length})` : lv;
      btn.addEventListener('click', () => {
        lobbyLevelFilter = lv;
        renderLobbyFilters();
        renderLobbyGrid();
      });
      el.appendChild(btn);
    });
  }

  function renderLobbyPreview() {
    const sc = scenarios.find(s => s.scenarioId === selectedScenarioId) || scenarios[0];
    if (!sc) return;
    selectedScenarioId = sc.scenarioId;
    const db = sc.domainBoundary || {};
    document.getElementById('preview-tag').textContent = db.domainTag || '시스템 디자인';
    document.getElementById('preview-title').textContent = sc.title;
    document.getElementById('preview-level').textContent = sc.targetLevel;
    document.getElementById('preview-brief').textContent = sc.problemBrief;
    document.getElementById('preview-peak').textContent = db.peakMetric || '-';
    document.getElementById('preview-latency').textContent = db.latencyTarget || '-';
    document.getElementById('preview-invariant').textContent = db.coreInvariant || '-';
    document.getElementById('preview-boundary').textContent = db.serviceBoundary || '-';
    document.getElementById('preview-out').textContent = db.outOfScope || '-';
  }

  function renderLobbyGrid() {
    const grid = document.getElementById('lobby-scenario-grid');
    const q = lobbyQuery.trim().toLowerCase();
    const filtered = scenarios.filter(sc => {
      const matchLv = lobbyLevelFilter === 'ALL' || levelBucket(sc.targetLevel) === lobbyLevelFilter;
      const tag = (sc.domainBoundary && sc.domainBoundary.domainTag) || '';
      const matchQ = !q || sc.title.toLowerCase().includes(q) || sc.problemBrief.toLowerCase().includes(q) || tag.toLowerCase().includes(q);
      return matchLv && matchQ;
    });

    grid.innerHTML = '';
    filtered.forEach(sc => {
      const card = document.createElement('button');
      card.type = 'button';
      card.className = 'sc-card' + (sc.scenarioId === selectedScenarioId ? ' selected' : '');
      const tag = (sc.domainBoundary && sc.domainBoundary.domainTag) || sc.targetLevel;
      card.innerHTML = `
        <span class="pill accent" style="align-self:flex-start;">${escapeHtml(tag)}</span>
        <h4>${escapeHtml(sc.title)}</h4>
        <p>${escapeHtml(sc.problemBrief)}</p>
      `;
      card.addEventListener('click', () => {
        selectedScenarioId = sc.scenarioId;
        renderLobbyGrid();
        renderLobbyPreview();
      });
      grid.appendChild(card);
    });
  }

  /* ==================== SCREEN 2: INTERVIEW ROOM ==================== */
  function startTimer() {
    if (timerInterval) clearInterval(timerInterval);
    sessionStartMs = Date.now();
    const el = document.getElementById('session-timer');
    const tick = () => {
      const sec = Math.floor((Date.now() - sessionStartMs) / 1000);
      const m = String(Math.floor(sec / 60)).padStart(2, '0');
      const s = String(sec % 60).padStart(2, '0');
      el.textContent = `⏱ ${m}:${s} · ${session ? session.currentStage : ''}`;
    };
    tick();
    timerInterval = setInterval(tick, 1000);
  }

  function renderStageBar() {
    const bar = document.getElementById('stage-bar');
    bar.innerHTML = '';
    if (!session) return;
    const currentIdx = STAGES.findIndex(s => s.id === session.currentStage);

    STAGES.forEach((st, idx) => {
      const item = document.createElement('div');
      const cls = idx === currentIdx ? 'current' : idx < currentIdx ? 'done' : '';
      item.className = `step-item ${cls}`.trim();
      const dot = document.createElement('span');
      dot.className = 'step-dot';
      dot.textContent = idx < currentIdx ? '✓' : st.num;
      const lbl = document.createElement('span');
      lbl.textContent = st.label;
      item.append(dot, lbl);
      bar.appendChild(item);

      if (idx < STAGES.length - 1) {
        const line = document.createElement('div');
        line.className = 'step-line' + (idx < currentIdx ? ' done' : '');
        bar.appendChild(line);
      }
    });

    coachText.textContent = STAGE_COACH[session.currentStage] || STAGE_COACH.HIGH_LEVEL_DESIGN;

    const deferred = session.deferredDeepDiveTopics || [];
    const deferredEl = document.getElementById('deferred-topics');
    deferredEl.innerHTML = '';
    if (deferred.length > 0) {
      const chip = document.createElement('span');
      chip.className = 'pill warn';
      chip.textContent = `이월 Deep Dive (${deferred.length}): ${deferred.join(' / ')}`;
      deferredEl.appendChild(chip);
    }

    renderHintChips();
  }

  function renderHintChips() {
    hintChipsEl.innerHTML = '';
    if (!session) return;
    const hintsByStage = {
      REQUIREMENTS: [
        { label: '💡 수치·우선순위 초안', text: '피크 트래픽과 목표 p99 레이턴시를 먼저 고정하고, 정합성이 절대 깨지면 안 되는 경로와 장애 시 폴백 가능한 화면을 분리하겠습니다.' },
        { label: '❓ 도메인 경계 되묻기', text: '전시 배너와 핵심 도메인 서비스가 현재 같은 BFF 뒤에 있는지, 별도 서비스로 분리된 상태인지 전제를 확인하고 싶습니다.' }
      ],
      API_CONTRACT: [
        { label: '💡 멱등성·응답코드 초안', text: '클라이언트 Idempotency-Key 헤더와 유니크 제약으로 중복 요청을 제어하고, 품절·제한 시 409/429 및 폴백 응답 계약을 정의합니다.' }
      ],
      HIGH_LEVEL_DESIGN: [
        { label: '💡 화이트보드 핵심 설명', text: '화이트보드에 Redis 캐시 계층과 Kafka 비동기 큐 -> DB 원장 경로를 배치했고, 외부 동기 호출에 Timeout과 Circuit Breaker를 적용했습니다.' }
      ],
      DEEP_DIVE: [
        { label: '💡 장애 복구·대사 초안', text: '캐시-DB 불일치는 Outbox/DLT와 주기적 정산 대사(Reconciliation) 배치로 복구하고, 핫키 병목은 키 샤딩과 세마포어/백프레셔로 격리합니다.' }
      ]
    };
    (hintsByStage[session.currentStage] || []).forEach(h => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'hint-chip';
      btn.textContent = h.label;
      btn.addEventListener('click', () => {
        answerInput.value = h.text;
        answerInput.focus();
      });
      hintChipsEl.appendChild(btn);
    });
  }

  function renderHeaderRouteBadge() {
    if (!session || !session.turns || session.turns.length === 0) {
      headerRouteBadge.className = 'pill mono';
      headerRouteBadge.textContent = 'Judge: 대기';
      return;
    }
    const last = session.turns[session.turns.length - 1].judgeRoute;
    if (last === 'FRONTIER_API_FALLBACK') {
      headerRouteBadge.className = 'pill mono route-fallback';
      headerRouteBadge.textContent = 'Judge: FALLBACK';
    } else {
      headerRouteBadge.className = 'pill mono route-local';
      headerRouteBadge.textContent = 'Judge: LOCAL vLLM';
    }
  }

  /* Contextual Floating Inspector */
  function renderInspector() {
    floatingInspector.innerHTML = '';
    floatingInspector.classList.remove('danger');

    if (selectedNodeId) {
      const node = board.nodes.find(n => n.id === selectedNodeId);
      if (!node) { floatingInspector.hidden = true; return; }
      floatingInspector.hidden = false;

      const head = document.createElement('div');
      head.className = 'inspector-head';
      head.innerHTML = `<span class="mono">${escapeHtml(node.kind)}</span>`;
      const closeBtn = document.createElement('button');
      closeBtn.type = 'button';
      closeBtn.className = 'btn-xs';
      closeBtn.textContent = '✕';
      closeBtn.addEventListener('click', () => { selectedNodeId = null; renderInspector(); renderBoard(); });
      head.appendChild(closeBtn);

      const input = document.createElement('input');
      input.type = 'text';
      input.value = node.label;
      input.addEventListener('input', () => { node.label = input.value; renderBoard(); });

      const haLabel = document.createElement('label');
      haLabel.style.display = 'flex';
      haLabel.style.alignItems = 'center';
      haLabel.style.gap = '6px';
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
      head.innerHTML = `<span class="mono">${isDanger ? '🚨 BLOCKER 연결' : '연결선 편집'}</span>`;
      const closeBtn = document.createElement('button');
      closeBtn.type = 'button';
      closeBtn.className = 'btn-xs';
      closeBtn.textContent = '✕';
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
      cbLabel.style.display = 'flex';
      cbLabel.style.alignItems = 'center';
      cbLabel.style.gap = '6px';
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
    if (selectedNodeId) {
      pushUndo();
      board.nodes = board.nodes.filter(n => n.id !== selectedNodeId);
      board.edges = board.edges.filter(e => e.from !== selectedNodeId && e.to !== selectedNodeId);
      selectedNodeId = null;
      auditBoardLive();
    } else if (selectedEdgeIdx !== null && board.edges[selectedEdgeIdx]) {
      pushUndo();
      board.edges.splice(selectedEdgeIdx, 1);
      selectedEdgeIdx = null;
      auditBoardLive();
    } else if (selectedStickyId) {
      pushUndo();
      stickies = stickies.filter(s => s.id !== selectedStickyId);
      selectedStickyId = null;
      renderBoard();
    }
  }

  function openInlineEditor(worldX, worldY, initialText, onCommit) {
    const rect = svg.getBoundingClientRect();
    const screenX = ((worldX * view.scale + view.x) / 1100) * rect.width;
    const screenY = ((worldY * view.scale + view.y) / 620) * rect.height;
    inlineEditor.style.left = `${Math.max(8, screenX)}px`;
    inlineEditor.style.top = `${Math.max(8, screenY)}px`;
    inlineEditor.value = initialText;
    inlineEditor.hidden = false;
    inlineEditor.focus();
    inlineEditor.select();

    const finish = (save) => {
      inlineEditor.hidden = true;
      inlineEditor.onblur = null;
      inlineEditor.onkeydown = null;
      if (save && inlineEditor.value.trim()) {
        onCommit(inlineEditor.value.trim());
      }
    };
    inlineEditor.onblur = () => finish(true);
    inlineEditor.onkeydown = (e) => {
      if (e.key === 'Enter') { e.preventDefault(); finish(true); }
      if (e.key === 'Escape') { e.preventDefault(); finish(false); }
    };
  }

  function renderFindings() {
    findingsStrip.innerHTML = '';
    const sorted = [...(findings || [])].sort((a, b) => Number(Boolean(b.blocksHldGate)) - Number(Boolean(a.blocksHldGate)));
    const blockers = sorted.filter(f => f.blocksHldGate).length;
    const warns = sorted.length - blockers;

    if (blockers > 0) {
      roomBlockerBadge.className = 'pill danger';
      roomBlockerBadge.textContent = `Blocker ${blockers} · 경고 ${warns}`;
    } else if (warns > 0) {
      roomBlockerBadge.className = 'pill warn';
      roomBlockerBadge.textContent = `SPOF 경고 ${warns}건`;
    } else {
      roomBlockerBadge.className = 'pill ok';
      roomBlockerBadge.textContent = '정적 점검 정상';
    }

    if (sorted.length === 0) {
      const ok = document.createElement('div');
      ok.style.color = '#34d399';
      ok.textContent = '✓ 치명적 단일장애점(SPOF)이나 미보호 외부 동기 호출이 없습니다.';
      findingsStrip.appendChild(ok);
      return;
    }

    sorted.forEach(f => {
      const row = document.createElement('div');
      row.className = `finding-row ${f.blocksHldGate ? 'BLOCKER' : 'WARNING'}`;
      row.textContent = `[${f.blocksHldGate ? 'BLOCKER' : 'WARNING'}] ${f.description}`;
      row.addEventListener('click', () => {
        if (f.targetEdgeFrom && f.targetEdgeTo) {
          const idx = board.edges.findIndex(e => e.from === f.targetEdgeFrom && e.to === f.targetEdgeTo);
          if (idx >= 0) {
            selectedNodeId = null;
            selectedEdgeIdx = idx;
            pulseTarget = { type: 'edge', key: `${f.targetEdgeFrom}->${f.targetEdgeTo}` };
            renderInspector();
            renderBoard();
            return;
          }
        }
        if (f.targetNodeId) {
          selectedEdgeIdx = null;
          selectedNodeId = f.targetNodeId;
          pulseTarget = { type: 'node', key: f.targetNodeId };
          renderInspector();
          renderBoard();
        }
      });
      findingsStrip.appendChild(row);
    });
  }

  /* Curved Cubic Bezier path between nearest ports of two nodes */
  function bezierBetween(src, dst) {
    const sx = src.x + NODE_W / 2;
    const sy = src.y + NODE_H / 2;
    const dx = dst.x + NODE_W / 2;
    const dy = dst.y + NODE_H / 2;
    const horizontal = Math.abs(dx - sx) >= Math.abs(dy - sy);

    let x1, y1, x2, y2, cx1, cy1, cx2, cy2;
    if (horizontal) {
      const dir = dx >= sx ? 1 : -1;
      x1 = sx + dir * (NODE_W / 2);
      y1 = sy;
      x2 = dx - dir * (NODE_W / 2 + 4);
      y2 = dy;
      const offset = Math.max(40, Math.abs(x2 - x1) * 0.45);
      cx1 = x1 + dir * offset;
      cy1 = y1;
      cx2 = x2 - dir * offset;
      cy2 = y2;
    } else {
      const dir = dy >= sy ? 1 : -1;
      x1 = sx;
      y1 = sy + dir * (NODE_H / 2);
      x2 = dx;
      y2 = dy - dir * (NODE_H / 2 + 4);
      const offset = Math.max(36, Math.abs(y2 - y1) * 0.45);
      cx1 = x1;
      cy1 = y1 + dir * offset;
      cx2 = x2;
      cy2 = y2 - dir * offset;
    }
    return {
      d: `M ${x1} ${y1} C ${cx1} ${cy1}, ${cx2} ${cy2}, ${x2} ${y2}`,
      midX: (x1 + x2) / 2,
      midY: (y1 + y2) / 2
    };
  }

  function renderBoard() {
    stickyLayer.innerHTML = '';
    penLayer.innerHTML = '';
    edgeLayer.innerHTML = '';
    tempEdgeLayer.innerHTML = '';
    nodeLayer.innerHTML = '';

    const blockerNodeIds = new Set(findings.filter(f => f.blocksHldGate && f.targetNodeId).map(f => f.targetNodeId));
    const warnNodeIds = new Set(findings.filter(f => !f.blocksHldGate && f.targetNodeId).map(f => f.targetNodeId));
    const blockerEdges = new Set(findings.filter(f => f.blocksHldGate && f.targetEdgeFrom && f.targetEdgeTo).map(f => `${f.targetEdgeFrom}->${f.targetEdgeTo}`));

    // 1. Sticky Notes
    stickies.forEach(st => {
      const g = document.createElementNS(svgNs, 'g');
      g.setAttribute('transform', `translate(${st.x}, ${st.y})`);
      g.style.cursor = 'grab';
      const rect = document.createElementNS(svgNs, 'rect');
      rect.setAttribute('width', '156');
      rect.setAttribute('height', '86');
      rect.setAttribute('rx', '8');
      rect.setAttribute('fill', '#fef08a');
      rect.setAttribute('stroke', selectedStickyId === st.id ? '#4f8cff' : '#eab308');
      rect.setAttribute('stroke-width', selectedStickyId === st.id ? '2.5' : '1.2');

      const txt = document.createElementNS(svgNs, 'text');
      txt.setAttribute('x', '10');
      txt.setAttribute('y', '24');
      txt.setAttribute('fill', '#1e293b');
      txt.setAttribute('font-size', '12');
      txt.setAttribute('font-weight', '600');
      txt.textContent = st.text.length > 20 ? st.text.slice(0, 19) + '…' : st.text;

      const hint = document.createElementNS(svgNs, 'text');
      hint.setAttribute('x', '10');
      hint.setAttribute('y', '74');
      hint.setAttribute('fill', '#713f12');
      hint.setAttribute('font-size', '9.5');
      hint.textContent = '더블클릭 편집 · Del 삭제';

      g.append(rect, txt, hint);
      g.addEventListener('pointerdown', (e) => {
        e.stopPropagation();
        selectedStickyId = st.id;
        selectedNodeId = null;
        selectedEdgeIdx = null;
        const pt = clientToWorld(e);
        draggingSticky = { st, offsetX: pt.x - st.x, offsetY: pt.y - st.y };
        renderInspector();
        renderBoard();
      });
      g.addEventListener('dblclick', (e) => {
        e.stopPropagation();
        openInlineEditor(st.x + 8, st.y + 8, st.text, (val) => {
          pushUndo();
          st.text = val;
          renderBoard();
        });
      });
      stickyLayer.appendChild(g);
    });

    // 2. Freehand Pen Strokes
    freehandPaths.forEach(stroke => {
      if (stroke.points.length < 2) return;
      const p = document.createElementNS(svgNs, 'path');
      p.setAttribute('d', stroke.points.map((pt, i) => `${i === 0 ? 'M' : 'L'} ${pt.x.toFixed(1)} ${pt.y.toFixed(1)}`).join(' '));
      p.setAttribute('fill', 'none');
      p.setAttribute('stroke', stroke.color || '#f8fafc');
      p.setAttribute('stroke-width', '2.4');
      p.setAttribute('stroke-linecap', 'round');
      p.setAttribute('stroke-linejoin', 'round');
      penLayer.appendChild(p);
    });

    // 3. Curved Bezier Edges
    const nodeMap = Object.fromEntries(board.nodes.map(n => [n.id, n]));
    board.edges.forEach((edge, idx) => {
      const src = nodeMap[edge.from];
      const dst = nodeMap[edge.to];
      if (!src || !dst) return;
      const { d, midX, midY } = bezierBetween(src, dst);
      const edgeKey = `${edge.from}->${edge.to}`;
      const isDanger = blockerEdges.has(edgeKey);
      const isSelected = selectedEdgeIdx === idx;
      const isPulsed = pulseTarget && pulseTarget.type === 'edge' && pulseTarget.key === edgeKey;

      const g = document.createElementNS(svgNs, 'g');
      g.style.cursor = 'pointer';

      const strokeColor = isDanger ? '#f43f5e' : edge.callMode === 'ASYNC' ? '#34d399' : edge.callMode === 'REPLICATION' ? '#a855f7' : '#60a5fa';
      const markerEnd = isDanger ? 'url(#arrow-danger)' : edge.callMode === 'ASYNC' ? 'url(#arrow-async)' : edge.callMode === 'REPLICATION' ? 'url(#arrow-rep)' : 'url(#arrow-normal)';

      const path = document.createElementNS(svgNs, 'path');
      path.setAttribute('d', d);
      path.setAttribute('fill', 'none');
      path.setAttribute('stroke', strokeColor);
      path.setAttribute('stroke-width', isSelected || isDanger ? '3.4' : '2.4');
      if (edge.callMode !== 'SYNC') path.setAttribute('stroke-dasharray', '6 4');
      path.setAttribute('marker-end', markerEnd);
      if (isDanger) path.setAttribute('filter', 'url(#blocker-glow)');
      if (isPulsed) path.classList.add('svg-focus-pulse');

      const hit = document.createElementNS(svgNs, 'path');
      hit.setAttribute('d', d);
      hit.setAttribute('fill', 'none');
      hit.setAttribute('stroke', 'transparent');
      hit.setAttribute('stroke-width', '16');

      const cbMark = edge.callMode === 'SYNC' ? (edge.hasTimeoutOrCb ? ' [CB]' : ' [No-CB!]') : '';
      const labelStr = `${edge.callMode}${cbMark}`;
      const pillW = Math.max(66, labelStr.length * 7.2 + 12);
      const pillBg = document.createElementNS(svgNs, 'rect');
      pillBg.setAttribute('x', midX - pillW / 2);
      pillBg.setAttribute('y', midY - 11);
      pillBg.setAttribute('width', pillW);
      pillBg.setAttribute('height', '18');
      pillBg.setAttribute('rx', '5');
      pillBg.setAttribute('fill', isDanger ? '#3f1320' : '#111623');
      pillBg.setAttribute('stroke', isDanger ? '#f43f5e' : 'rgba(148,163,184,0.3)');

      const txt = document.createElementNS(svgNs, 'text');
      txt.setAttribute('x', midX);
      txt.setAttribute('y', midY + 2);
      txt.setAttribute('text-anchor', 'middle');
      txt.setAttribute('fill', isDanger ? '#fda4af' : '#cbd5e1');
      txt.setAttribute('font-size', '10.5');
      txt.setAttribute('font-weight', '700');
      txt.setAttribute('font-family', 'JetBrains Mono, monospace');
      txt.textContent = labelStr;

      g.append(path, hit, pillBg, txt);
      g.addEventListener('click', (e) => {
        e.stopPropagation();
        selectedNodeId = null;
        selectedStickyId = null;
        selectedEdgeIdx = idx;
        renderInspector();
        renderBoard();
      });
      edgeLayer.appendChild(g);
    });

    // 4. Live Rubber-band Port Drag Preview
    if (portDrag) {
      const p = document.createElementNS(svgNs, 'path');
      const midX = (portDrag.startX + portDrag.curX) / 2;
      p.setAttribute('d', `M ${portDrag.startX} ${portDrag.startY} C ${midX} ${portDrag.startY}, ${midX} ${portDrag.curY}, ${portDrag.curX} ${portDrag.curY}`);
      p.setAttribute('fill', 'none');
      p.setAttribute('stroke', '#4f8cff');
      p.setAttribute('stroke-width', '2.5');
      p.setAttribute('stroke-dasharray', '6 4');
      p.setAttribute('marker-end', 'url(#arrow-normal)');
      tempEdgeLayer.appendChild(p);
    }

    // 5. Nodes + 4 Hover Connection Ports
    board.nodes.forEach(node => {
      const g = document.createElementNS(svgNs, 'g');
      g.setAttribute('class', 'node-group' + (portDrag ? ' connecting' : ''));
      g.setAttribute('transform', `translate(${node.x}, ${node.y})`);
      g.style.cursor = 'grab';

      const isBlocker = blockerNodeIds.has(node.id);
      const isWarn = warnNodeIds.has(node.id);
      const isSelected = selectedNodeId === node.id;
      const isPulsed = pulseTarget && pulseTarget.type === 'node' && pulseTarget.key === node.id;

      if (isSelected) {
        const ring = document.createElementNS(svgNs, 'rect');
        ring.setAttribute('x', '-4');
        ring.setAttribute('y', '-4');
        ring.setAttribute('width', NODE_W + 8);
        ring.setAttribute('height', NODE_H + 8);
        ring.setAttribute('rx', '14');
        ring.setAttribute('fill', 'none');
        ring.setAttribute('stroke', '#60a5fa');
        ring.setAttribute('stroke-width', '2');
        if (isPulsed) ring.classList.add('svg-focus-pulse');
        g.appendChild(ring);
      }

      const rect = document.createElementNS(svgNs, 'rect');
      rect.setAttribute('width', NODE_W);
      rect.setAttribute('height', NODE_H);
      rect.setAttribute('rx', '11');
      rect.setAttribute('fill', isBlocker ? '#1f121b' : '#131a29');
      rect.setAttribute('stroke', isBlocker ? '#f43f5e' : isWarn ? '#f59e0b' : (KIND_COLORS[node.kind] || '#475569'));
      rect.setAttribute('stroke-width', isBlocker ? '2.8' : isWarn ? '2.4' : '1.8');
      if (isWarn && !isBlocker) rect.setAttribute('stroke-dasharray', '5 3');
      if (isBlocker) rect.setAttribute('filter', 'url(#blocker-glow)');

      const kindText = document.createElementNS(svgNs, 'text');
      kindText.setAttribute('x', '12');
      kindText.setAttribute('y', '21');
      kindText.setAttribute('fill', KIND_COLORS[node.kind] || '#93c5fd');
      kindText.setAttribute('font-size', '10');
      kindText.setAttribute('font-weight', '700');
      kindText.setAttribute('font-family', 'JetBrains Mono, monospace');
      kindText.textContent = `${node.kind} · ${node.redundant ? 'HA' : 'Single'}`;

      const titleText = document.createElementNS(svgNs, 'text');
      titleText.setAttribute('x', '12');
      titleText.setAttribute('y', '45');
      titleText.setAttribute('fill', '#f8fafc');
      titleText.setAttribute('font-size', '13.5');
      titleText.setAttribute('font-weight', '700');
      titleText.textContent = node.label.length > 18 ? node.label.slice(0, 17) + '…' : node.label;

      g.append(rect, kindText, titleText);

      if (isBlocker || isWarn) {
        const alertPill = document.createElementNS(svgNs, 'text');
        alertPill.setAttribute('x', NODE_W - 10);
        alertPill.setAttribute('y', '21');
        alertPill.setAttribute('text-anchor', 'end');
        alertPill.setAttribute('fill', isBlocker ? '#fda4af' : '#fbbf24');
        alertPill.setAttribute('font-size', '10');
        alertPill.setAttribute('font-weight', '700');
        alertPill.setAttribute('font-family', 'JetBrains Mono, monospace');
        alertPill.textContent = isBlocker ? 'BLOCKER' : 'SPOF';
        g.appendChild(alertPill);
      }

      // 4 Hover Connection Ports (Drag to connect!)
      [
        { cx: NODE_W / 2, cy: 0 },
        { cx: NODE_W, cy: NODE_H / 2 },
        { cx: NODE_W / 2, cy: NODE_H },
        { cx: 0, cy: NODE_H / 2 }
      ].forEach(pt => {
        const dot = document.createElementNS(svgNs, 'circle');
        dot.setAttribute('class', 'port-dot');
        dot.setAttribute('cx', pt.cx);
        dot.setAttribute('cy', pt.cy);
        dot.setAttribute('r', '5.5');
        dot.setAttribute('fill', '#4f8cff');
        dot.setAttribute('stroke', '#090c14');
        dot.setAttribute('stroke-width', '2');
        dot.addEventListener('pointerdown', (e) => {
          e.stopPropagation();
          portDrag = {
            fromId: node.id,
            startX: node.x + pt.cx,
            startY: node.y + pt.cy,
            curX: node.x + pt.cx,
            curY: node.y + pt.cy
          };
          renderBoard();
        });
        g.appendChild(dot);
      });

      g.addEventListener('pointerdown', (e) => {
        if (mode === 'pan' || spaceDown || mode === 'pen') return;
        e.stopPropagation();
        selectedEdgeIdx = null;
        selectedStickyId = null;
        selectedNodeId = node.id;
        const pt = clientToWorld(e);
        draggingNode = { node, offsetX: pt.x - node.x, offsetY: pt.y - node.y, moved: false };
        renderInspector();
        renderBoard();
      });

      g.addEventListener('dblclick', (e) => {
        e.stopPropagation();
        openInlineEditor(node.x + 10, node.y + 24, node.label, (val) => {
          pushUndo();
          node.label = val;
          renderInspector();
          renderBoard();
        });
      });

      nodeLayer.appendChild(g);
    });

    pulseTarget = null;
    applyViewport();
  }

  // Canvas pointer & wheel interactions
  svg.addEventListener('wheel', (e) => {
    e.preventDefault();
    const factor = e.deltaY < 0 ? 1.1 : 0.9;
    const nextScale = Math.max(0.45, Math.min(2.2, view.scale * factor));
    const rect = svg.getBoundingClientRect();
    const vbX = ((e.clientX - rect.left) / rect.width) * 1100;
    const vbY = ((e.clientY - rect.top) / rect.height) * 620;
    view.x = vbX - ((vbX - view.x) / view.scale) * nextScale;
    view.y = vbY - ((vbY - view.y) / view.scale) * nextScale;
    view.scale = nextScale;
    applyViewport();
  }, { passive: false });

  svg.addEventListener('pointerdown', (e) => {
    if (e.button === 1 || mode === 'pan' || spaceDown) {
      const pt = clientToWorld(e);
      panning = { startVbX: pt.vbX, startVbY: pt.vbY, origX: view.x, origY: view.y };
      svg.style.cursor = 'grabbing';
      return;
    }
    if (mode === 'pen') {
      pushUndo();
      const pt = clientToWorld(e);
      activePenStroke = { color: penColor, points: [{ x: pt.x, y: pt.y }] };
      freehandPaths.push(activePenStroke);
      renderBoard();
      return;
    }
    selectedNodeId = null;
    selectedEdgeIdx = null;
    selectedStickyId = null;
    renderInspector();
    renderBoard();
  });

  window.addEventListener('pointermove', (e) => {
    if (panning) {
      const pt = clientToWorld(e);
      view.x = panning.origX + (pt.vbX - panning.startVbX);
      view.y = panning.origY + (pt.vbY - panning.startVbY);
      applyViewport();
      return;
    }
    if (portDrag) {
      const pt = clientToWorld(e);
      portDrag.curX = pt.x;
      portDrag.curY = pt.y;
      renderBoard();
      return;
    }
    if (draggingNode) {
      if (!draggingNode.moved) { pushUndo(); draggingNode.moved = true; }
      const pt = clientToWorld(e);
      draggingNode.node.x = snap(pt.x - draggingNode.offsetX);
      draggingNode.node.y = snap(pt.y - draggingNode.offsetY);
      renderBoard();
      return;
    }
    if (draggingSticky) {
      const pt = clientToWorld(e);
      draggingSticky.st.x = snap(pt.x - draggingSticky.offsetX);
      draggingSticky.st.y = snap(pt.y - draggingSticky.offsetY);
      renderBoard();
      return;
    }
    if (activePenStroke) {
      const pt = clientToWorld(e);
      activePenStroke.points.push({ x: pt.x, y: pt.y });
      renderBoard();
    }
  });

  window.addEventListener('pointerup', (e) => {
    if (panning) {
      panning = null;
      svg.style.cursor = mode === 'pan' ? 'grab' : 'default';
    }
    if (portDrag) {
      const pt = clientToWorld(e);
      const target = board.nodes.find(n =>
        n.id !== portDrag.fromId &&
        pt.x >= n.x - 10 && pt.x <= n.x + NODE_W + 10 &&
        pt.y >= n.y - 10 && pt.y <= n.y + NODE_H + 10
      );
      if (target) {
        const exists = board.edges.some(edge => edge.from === portDrag.fromId && edge.to === target.id);
        if (!exists) {
          pushUndo();
          board.edges.push({
            from: portDrag.fromId,
            to: target.id,
            callMode: target.kind === 'QUEUE' ? 'ASYNC' : 'SYNC',
            hasTimeoutOrCb: target.kind !== 'EXTERNAL_API'
          });
          portDrag = null;
          auditBoardLive();
          return;
        }
      }
      portDrag = null;
      renderBoard();
    }
    draggingNode = null;
    draggingSticky = null;
    activePenStroke = null;
  });

  // Keyboard shortcuts (Space=Pan, Delete=Remove, Ctrl+Z/Y=Undo/Redo)
  window.addEventListener('keydown', (e) => {
    if (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA' || e.target.tagName === 'SELECT') return;
    if (e.code === 'Space') { spaceDown = true; svg.style.cursor = 'grab'; }
    if (e.key === 'Delete' || e.key === 'Backspace') { deleteSelected(); }
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') { e.preventDefault(); doUndo(); }
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'y') { e.preventDefault(); doRedo(); }
  });
  window.addEventListener('keyup', (e) => {
    if (e.code === 'Space') { spaceDown = false; svg.style.cursor = mode === 'pan' ? 'grab' : 'default'; }
  });

  async function auditBoardLive() {
    renderInspector();
    try {
      const res = await fetch('/api/v1/whiteboard/audit', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(board)
      });
      if (res.ok) findings = await res.json();
    } catch (_) {}
    renderFindings();
    renderBoard();
  }

  /* Chat Rendering */
  function renderChat() {
    chatScroll.innerHTML = '';
    if (!session) return;

    session.turns.forEach(t => {
      const cand = document.createElement('div');
      cand.className = 'msg-card candidate';
      cand.innerHTML = `<div class="mono" style="font-size:11px; color:var(--muted); margin-bottom:4px;">내 답변 · T${t.turnIndex} · ${escapeHtml(t.stageAtSubmission)}</div>`;
      const body = document.createElement('div');
      body.textContent = t.candidateAnswer;
      cand.appendChild(body);
      chatScroll.appendChild(cand);

      const iv = document.createElement('div');
      iv.className = 'msg-card interviewer';
      const ev = t.evaluation;

      const head = document.createElement('div');
      head.className = 'eval-header';
      const meta = document.createElement('div');
      meta.className = 'eval-meta';
      const badges = [
        `<span class="badge mono depth-${escapeHtml(ev.oralDepth)}">깊이 ${escapeHtml(ev.oralDepth)}</span>`,
        `<span class="badge mono">근거 ${escapeHtml(ev.evidenceGrade)}</span>`
      ];
      if (ev.abstained) badges.push('<span class="badge abstain">판정 보류 (ABSTAIN)</span>');
      else if (t.advanced) badges.push('<span class="badge ok">✓ 통과</span>');
      else badges.push('<span class="badge warn">압박 유지</span>');
      if (ev.bluffingDetected) badges.push('<span class="badge danger">과장/오개념</span>');
      badges.push(t.judgeRoute === 'FRONTIER_API_FALLBACK'
        ? '<span class="badge mono route-fallback">FALLBACK</span>'
        : '<span class="badge mono route-local">LOCAL</span>');
      meta.innerHTML = badges.join('');
      head.appendChild(meta);

      if (t.traceId) {
        const a = document.createElement('a');
        a.className = 'trace-link';
        a.href = `${LANGFUSE_BASE_URL.replace(/\/$/, '')}/trace/${encodeURIComponent(t.traceId)}`;
        a.target = '_blank';
        a.rel = 'noopener noreferrer';
        a.textContent = `trace:${t.traceId.slice(0, 6)} ↗`;
        a.addEventListener('click', () => { if (navigator.clipboard) navigator.clipboard.writeText(t.traceId).catch(() => {}); });
        head.appendChild(a);
      }
      iv.appendChild(head);

      if (ev.abstained) {
        const box = document.createElement('div');
        box.className = 'callout abstain';
        box.textContent = `판정 보류 (ABSTAIN): ${ev.abstainReason || '아키텍처 근거가 부족해 추가 설명이 필요합니다.'}`;
        iv.appendChild(box);
      }
      if (t.holdReason) {
        const box = document.createElement('div');
        box.className = 'callout hold';
        box.textContent = `보류 사유: ${t.holdReason}`;
        iv.appendChild(box);
      }

      const q = document.createElement('div');
      q.textContent = ev.followupQuestion;
      iv.appendChild(q);

      const sat = ev.satisfiedCheckpoints || [];
      const gaps = ev.detectedGaps || [];
      if (sat.length > 0 || gaps.length > 0) {
        const det = document.createElement('details');
        det.className = 'rubric-details';
        const sum = document.createElement('summary');
        sum.textContent = `▸ Judge 근거 보기 (충족 ${sat.length} / 부족 ${gaps.length} · 렌즈 ${ev.nextProbeLens})`;
        det.appendChild(sum);
        const chips = document.createElement('div');
        chips.className = 'checkpoint-chips';
        sat.forEach(s => { const sp = document.createElement('span'); sp.className = 'badge ok'; sp.textContent = `✓ ${s}`; chips.appendChild(sp); });
        gaps.forEach(g => { const sp = document.createElement('span'); sp.className = 'badge danger'; sp.textContent = `✕ ${g}`; chips.appendChild(sp); });
        det.appendChild(chips);
        iv.appendChild(det);
      }

      const rateRow = document.createElement('div');
      rateRow.className = 'rate-row';
      rateRow.innerHTML = '<span>질문이 실제 면접 같았나요?</span>';
      const wrap = document.createElement('div');
      wrap.style.display = 'flex';
      wrap.style.gap = '4px';
      [
        { key: 'REALISTIC', label: '👍 실제 같음', cls: 'selected-up' },
        { key: 'OFF_TARGET', label: '👎 어색함', cls: 'selected-down' }
      ].forEach(opt => {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'rate-btn' + (turnRatings[t.turnIndex] === opt.key ? ` ${opt.cls}` : '');
        b.textContent = opt.label;
        b.addEventListener('click', () => { turnRatings[t.turnIndex] = opt.key; renderChat(); });
        wrap.appendChild(b);
      });
      rateRow.appendChild(wrap);
      iv.appendChild(rateRow);
      chatScroll.appendChild(iv);
    });

    const cur = document.createElement('div');
    cur.className = 'msg-card interviewer';
    const curHead = document.createElement('div');
    curHead.style.fontWeight = '700';
    curHead.style.color = '#93c5fd';
    curHead.style.marginBottom = '4px';
    curHead.textContent = `현재 면접관 질문 (${session.currentStage})`;
    const curBody = document.createElement('div');
    curBody.textContent = session.currentPrompt;
    cur.append(curHead, curBody);
    chatScroll.appendChild(cur);
    chatScroll.scrollTop = chatScroll.scrollHeight;
  }

  /* ==================== SCREEN 3: ASCENT-STYLE REPORT ==================== */
  function renderReport() {
    reportContent.innerHTML = '';
    if (!session || session.turns.length === 0) {
      const empty = document.createElement('div');
      empty.className = 'setup-preview';
      empty.innerHTML = '<h2>아직 진행한 면접 턴이 없습니다</h2><p class="preview-brief">[② 집중 면접실]에서 최소 1턴 이상 답변을 제출하면 다차원 분석 리포트가 생성됩니다.</p>';
      reportContent.appendChild(empty);
      return;
    }

    const depthRank = { I1: 1, I2: 2, I3: 3, I4: 4, I5: 5 };
    const avgDepth = (session.turns.reduce((acc, t) => acc + (depthRank[t.evaluation.oralDepth] || 2), 0) / session.turns.length).toFixed(1);
    const bluffCount = session.turns.filter(t => t.evaluation.bluffingDetected).length;
    const passedCount = session.turns.filter(t => t.advanced).length;
    const blockerCount = (findings || []).filter(f => f.blocksHldGate).length;

    const hero = document.createElement('div');
    hero.className = 'score-hero';
    hero.innerHTML = `
      <div>
        <span class="pill ${session.currentStage === 'COMPLETED' ? 'ok' : 'accent'}">${session.currentStage === 'COMPLETED' ? '면접 완료' : '진행 중 중간 리포트'} · ${escapeHtml(session.scenarioTitle)}</span>
        <h1 style="margin:8px 0 4px; font-size:21px;">다차원 시스템 디자인 분석 리포트</h1>
        <div style="color:var(--text-2); font-size:13px;">총 ${session.turns.length}턴 진행 · 통과 ${passedCount}회 · 과장 감지 ${bluffCount}건 · 잔여 블로커 ${blockerCount}건</div>
      </div>
      <div style="text-align:right;">
        <div style="font-size:11px; color:var(--muted);">평균 수직 깊이</div>
        <div class="score-big">I${avgDepth}</div>
      </div>
    `;
    reportContent.appendChild(hero);

    const bars = document.createElement('div');
    bars.className = 'bars-grid';
    const pctDepth = Math.min(100, Math.round((Number(avgDepth) / 5) * 100));
    const pctGate = Math.round((passedCount / session.turns.length) * 100);
    const pctBoard = blockerCount === 0 ? 100 : 45;
    const pctBluff = bluffCount === 0 ? 100 : Math.max(20, 100 - bluffCount * 35);
    bars.innerHTML = `
      <div class="bar-card"><div style="font-size:11.5px;color:var(--muted);">수직 깊이 (I1~I5)</div><div style="font-size:17px;font-weight:700;margin-top:4px;">I${avgDepth} / I5</div><div class="bar-track"><div class="bar-fill ok" style="width:${pctDepth}%"></div></div></div>
      <div class="bar-card"><div style="font-size:11.5px;color:var(--muted);">단계 게이트 통과율</div><div style="font-size:17px;font-weight:700;margin-top:4px;">${pctGate}%</div><div class="bar-track"><div class="bar-fill" style="width:${pctGate}%"></div></div></div>
      <div class="bar-card"><div style="font-size:11.5px;color:var(--muted);">화이트보드 안정성</div><div style="font-size:17px;font-weight:700;margin-top:4px;">${blockerCount === 0 ? '정상' : `Blocker ${blockerCount}`}</div><div class="bar-track"><div class="bar-fill ok" style="width:${pctBoard}%"></div></div></div>
      <div class="bar-card"><div style="font-size:11.5px;color:var(--muted);">과장/오개념 방어</div><div style="font-size:17px;font-weight:700;margin-top:4px;">${bluffCount}건 감지</div><div class="bar-track"><div class="bar-fill ok" style="width:${pctBluff}%"></div></div></div>
    `;
    reportContent.appendChild(bars);

    session.turns.forEach(t => {
      const ev = t.evaluation;
      const rev = document.createElement('div');
      rev.className = 'turn-review';
      const gapsText = (ev.detectedGaps || []).length > 0
        ? ev.detectedGaps.map(g => `• ${g}`).join('\n')
        : '• 핵심 체크포인트를 모두 충족했습니다.';
      rev.innerHTML = `
        <div style="display:flex; justify-content:space-between; align-items:center; gap:8px; flex-wrap:wrap;">
          <strong>Turn ${t.turnIndex} · ${escapeHtml(t.stageAtSubmission)}</strong>
          <div style="display:flex; gap:5px;">
            <span class="badge mono depth-${escapeHtml(ev.oralDepth)}">깊이 ${escapeHtml(ev.oralDepth)}</span>
            <span class="badge mono">근거 ${escapeHtml(ev.evidenceGrade)}</span>
            ${ev.abstained ? '<span class="badge abstain">ABSTAIN</span>' : ''}
          </div>
        </div>
        <div class="guide-compare">
          <div class="gc-box"><strong style="color:var(--text);">내 답변</strong><br/>${escapeHtml(t.candidateAnswer)}</div>
          <div class="gc-box"><strong style="color:#34d399;">보강 포인트 & 다음 꼬리질문</strong><br/>${escapeHtml(gapsText).replace(/\n/g, '<br/>')}<br/><br/><em>"${escapeHtml(ev.followupQuestion)}"</em></div>
        </div>
      `;
      reportContent.appendChild(rev);
    });

    // ADR-004 Holdout Calibration Footer
    const calib = document.createElement('div');
    calib.className = 'calib-footer';
    const savedText = savedCalibration
      ? `<span class="pill ok">홀드아웃 저장됨 (Langfuse ${savedCalibration.langfuseScoresPublished}건)</span>`
      : '';
    calib.innerHTML = `
      <div>
        <div style="display:flex; align-items:center; gap:8px;">
          <strong>현직자 판정 검증 (ADR-004 홀드아웃 → Langfuse Score)</strong>
          ${savedText}
        </div>
        <div style="font-size:12px; color:var(--muted); margin-top:3px;">오늘 AI 면접관 판정이 실제 현직 면접관 기준과 얼마나 일치했나요?</div>
      </div>
      <div style="display:flex; gap:8px;">
        <button type="button" class="btn-ghost calib-btn ${savedCalibration && savedCalibration.calib === 'AGREE' ? 'selected' : ''}" data-calib="AGREE">판정 동의 ✓</button>
        <button type="button" class="btn-ghost calib-btn ${savedCalibration && savedCalibration.calib === 'TOO_LENIENT' ? 'selected' : ''}" data-calib="TOO_LENIENT">AI가 너무 후함</button>
        <button type="button" class="btn-ghost calib-btn ${savedCalibration && savedCalibration.calib === 'TOO_STRICT' ? 'selected' : ''}" data-calib="TOO_STRICT">AI가 너무 깐깐함</button>
      </div>
    `;
    calib.querySelectorAll('.calib-btn').forEach(btn => {
      btn.addEventListener('click', () => submitCalibration(btn.dataset.calib, btn.textContent));
    });
    reportContent.appendChild(calib);
  }

  async function submitCalibration(calibKey, label) {
    if (!session || session.turns.length === 0) return;
    const ratingsPayload = session.turns.map(t => ({
      turnIndex: t.turnIndex,
      probeQuality: turnRatings[t.turnIndex] || 'REALISTIC'
    }));
    const res = await fetch(`/api/v1/sessions/${session.sessionId}/feedback`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ turnRatings: ratingsPayload, finalCalibration: calibKey })
    });
    if (res.ok) {
      const data = await res.json();
      savedCalibration = { calib: calibKey, langfuseScoresPublished: data.langfuseScoresPublished ?? 0 };
      statusMsg.textContent = `홀드아웃 평가(${label}) 저장 완료.`;
      await refreshAlphaSummary();
      renderReport();
    }
  }

  async function refreshAlphaSummary() {
    try {
      const res = await fetch('/api/v1/feedback/summary');
      if (!res.ok) return;
      const s = await res.json();
      const badge = document.getElementById('alpha-summary-badge');
      badge.textContent = s.totalSessions === 0
        ? '홀드아웃 0세션 · 현실성 -'
        : `홀드아웃 ${s.totalSessions}세션 · 현실성 ${(s.realisticProbeRate * 100).toFixed(0)}% · 동의 ${(s.judgmentAgreementRate * 100).toFixed(0)}%`;
    } catch (_) {}
  }

  async function startNewSession(scenarioId, goToRoom = true) {
    const res = await fetch('/api/v1/sessions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ scenarioId })
    });
    if (!res.ok) return;
    session = await res.json();
    selectedScenarioId = session.scenarioId;
    board = JSON.parse(JSON.stringify(session.whiteboard));
    stickies = [];
    freehandPaths = [];
    undoStack = [];
    redoStack = [];
    view = { x: 0, y: 0, scale: 1 };
    findings = session.latestFindings || [];
    selectedNodeId = null;
    selectedEdgeIdx = null;
    selectedStickyId = null;
    turnRatings = {};
    savedCalibration = null;

    document.getElementById('room-scenario-title').textContent = session.scenarioTitle;
    const db = session.domainBoundary || {};
    document.getElementById('drawer-boundary').textContent = db.serviceBoundary || session.problemBrief;
    document.getElementById('drawer-metrics').textContent = `${db.peakMetric || '-'} | ${db.latencyTarget || '-'} | ${db.coreInvariant || '-'}`;
    document.getElementById('drawer-out').textContent = db.outOfScope || '-';

    startTimer();
    renderStageBar();
    renderHeaderRouteBadge();
    renderInspector();
    renderFindings();
    renderBoard();
    renderChat();
    statusMsg.textContent = '새 모의면접이 시작되었습니다.';
    if (goToRoom) switchScreen('room');
  }

  async function submitTurn() {
    if (!session || isSubmitting) return;
    const text = answerInput.value.trim();
    if (!text) {
      statusMsg.textContent = '설계 설명 답변을 먼저 입력해 주세요.';
      return;
    }
    isSubmitting = true;
    submitTurnBtn.disabled = true;
    submitTurnBtn.innerHTML = '<span class="spinner"></span>평가 중...';
    statusMsg.textContent = '루브릭·화이트보드 평가 중...';
    try {
      const res = await fetch(`/api/v1/sessions/${session.sessionId}/turns`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ candidateAnswer: text, whiteboard: board })
      });
      if (!res.ok) {
        statusMsg.textContent = '제출 중 오류가 발생했습니다.';
        return;
      }
      session = await res.json();
      board = JSON.parse(JSON.stringify(session.whiteboard));
      findings = session.latestFindings || [];
      answerInput.value = '';
      renderStageBar();
      renderHeaderRouteBadge();
      renderFindings();
      renderBoard();
      renderChat();
      statusMsg.textContent = session.currentStage === 'COMPLETED'
        ? '면접 완료! [③ 분석 리포트]에서 종합 결과를 확인하세요.'
        : '피드백이 반영되었습니다.';
    } catch (_) {
      statusMsg.textContent = '네트워크 오류로 제출에 실패했습니다.';
    } finally {
      isSubmitting = false;
      submitTurnBtn.disabled = false;
      submitTurnBtn.textContent = '화이트보드 + 답변 제출';
    }
  }

  // Wire UI Events
  document.querySelectorAll('.screen-btn').forEach(b => b.addEventListener('click', () => switchScreen(b.dataset.screen)));
  document.getElementById('go-report-btn').addEventListener('click', () => switchScreen('report'));
  document.getElementById('start-interview-btn').addEventListener('click', () => {
    if (selectedScenarioId) startNewSession(selectedScenarioId, true);
  });
  document.getElementById('lobby-search').addEventListener('input', (e) => {
    lobbyQuery = e.target.value;
    renderLobbyGrid();
  });
  document.getElementById('mode-resume-btn').addEventListener('click', () => resumeModal.classList.add('open'));
  document.getElementById('close-resume-modal').addEventListener('click', () => resumeModal.classList.remove('open'));
  resumeModal.addEventListener('click', (e) => { if (e.target === resumeModal) resumeModal.classList.remove('open'); });

  document.getElementById('toggle-brief-drawer').addEventListener('click', () => roomBriefDrawer.classList.toggle('open'));
  document.getElementById('audit-board-btn').addEventListener('click', auditBoardLive);
  document.getElementById('undo-btn').addEventListener('click', doUndo);
  document.getElementById('redo-btn').addEventListener('click', doRedo);
  document.getElementById('zoom-in-btn').addEventListener('click', () => { view.scale = Math.min(2.2, view.scale * 1.15); applyViewport(); });
  document.getElementById('zoom-out-btn').addEventListener('click', () => { view.scale = Math.max(0.45, view.scale * 0.85); applyViewport(); });
  document.getElementById('zoom-reset-btn').addEventListener('click', () => { view = { x: 0, y: 0, scale: 1 }; applyViewport(); });

  document.querySelectorAll('.dock-btn[data-mode]').forEach(b => b.addEventListener('click', () => setMode(b.dataset.mode)));
  document.querySelectorAll('.color-dot').forEach(dot => {
    dot.addEventListener('click', () => {
      penColor = dot.dataset.color;
      document.querySelectorAll('.color-dot').forEach(d => d.classList.toggle('active', d === dot));
    });
  });
  document.getElementById('clear-pen-btn').addEventListener('click', () => { pushUndo(); freehandPaths = []; renderBoard(); });

  document.getElementById('add-sticky-btn').addEventListener('click', () => {
    pushUndo();
    const id = 'st-' + Math.random().toString(36).slice(2, 7);
    stickies.push({ id, x: snap(140 + stickies.length * 28), y: snap(80 + stickies.length * 24), text: '메모 (더블클릭 편집)' });
    selectedStickyId = id;
    setMode('select');
    renderBoard();
  });

  document.querySelectorAll('.add-node-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      pushUndo();
      const kind = btn.dataset.kind;
      const id = 'n-' + Math.random().toString(36).slice(2, 7);
      const count = board.nodes.filter(n => n.kind === kind).length + 1;
      board.nodes.push({
        id,
        label: `${kind} ${count}`,
        kind,
        redundant: kind === 'SERVICE' || kind === 'GATEWAY' || kind === 'CLIENT',
        x: snap(180 + ((board.nodes.length * 48) % 520)),
        y: snap(96 + ((board.nodes.length * 48) % 320))
      });
      selectedNodeId = id;
      selectedEdgeIdx = null;
      setMode('select');
      auditBoardLive();
    });
  });

  submitTurnBtn.addEventListener('click', submitTurn);
  answerInput.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); submitTurn(); }
  });

  async function init() {
    const res = await fetch('/api/v1/scenarios');
    scenarios = await res.json();
    document.getElementById('lobby-scenario-count').textContent = String(scenarios.length);
    if (scenarios.length > 0) selectedScenarioId = scenarios[0].scenarioId;
    renderLobbyFilters();
    renderLobbyGrid();
    renderLobbyPreview();
    await refreshAlphaSummary();
    if (scenarios.length > 0) {
      await startNewSession(scenarios[0].scenarioId, false); // keep lobby active on first load
    }
  }

  init();
})();
