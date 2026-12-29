(() => {
  const STAGES = [
    { id: 'REQUIREMENTS', num: '1', label: '요구사항' },
    { id: 'API_CONTRACT', num: '2', label: 'API' },
    { id: 'HIGH_LEVEL_DESIGN', num: '3', label: 'HLD' },
    { id: 'DEEP_DIVE', num: '4', label: 'Deep Dive' },
    { id: 'COMPLETED', num: '✓', label: '완료' }
  ];

  const KIND_COLORS = {
    CLIENT: '#38bdf8',
    GATEWAY: '#818cf8',
    SERVICE: '#3b82f6',
    CACHE: '#f43f5e',
    QUEUE: '#10b981',
    DATABASE: '#f59e0b',
    EXTERNAL_API: '#a855f7'
  };

  const NODE_W = 164;
  const NODE_H = 64;
  const svgNs = 'http://www.w3.org/2000/svg';
  const langfuseMeta = document.querySelector('meta[name="langfuse-base-url"]');
  const LANGFUSE_BASE_URL = (langfuseMeta && langfuseMeta.content) || 'http://localhost:3000';

  let scenarios = [];
  let selectedScenarioId = null;
  let scenarioQuery = '';
  let scenarioLevelFilter = 'ALL';
  let session = null;
  let board = { scenarioId: '', nodes: [], edges: [] };
  let findings = [];
  let mode = 'select'; // select | connect | pen
  let selectedNodeId = null;
  let selectedEdgeIdx = null;
  let pulseTarget = null; // { type: 'node'|'edge', key: string }
  let connectSourceId = null;
  let draggingNode = null;
  let freehandPaths = [];
  let activePenPoints = null;
  let turnRatings = {}; // turnIndex -> 'REALISTIC' | 'OFF_TARGET'
  let isSubmitting = false;
  let savedCalibration = null; // { calib, langfuseScoresPublished }

  const svg = document.getElementById('arch-svg');
  const nodeLayer = document.getElementById('node-layer');
  const edgeLayer = document.getElementById('edge-layer');
  const penLayer = document.getElementById('pen-layer');
  const inspectorBar = document.getElementById('inspector-bar');
  const findingsStrip = document.getElementById('findings-strip');
  const chatScroll = document.getElementById('chat-scroll');
  const answerInput = document.getElementById('answer-input');
  const statusMsg = document.getElementById('status-msg');
  const submitTurnBtn = document.getElementById('submit-turn-btn');
  const scenarioTrigger = document.getElementById('scenario-trigger');
  const scenarioTriggerLabel = document.getElementById('scenario-trigger-label');
  const scenarioCountBadge = document.getElementById('scenario-count-badge');
  const scenarioPopover = document.getElementById('scenario-popover');
  const scenarioSearch = document.getElementById('scenario-search');
  const scenarioFilters = document.getElementById('scenario-filters');
  const scenarioList = document.getElementById('scenario-list');
  const headerRouteBadge = document.getElementById('header-route-badge');
  const briefBox = document.getElementById('brief-box');
  const briefToggleBtn = document.getElementById('brief-toggle-btn');
  const deferredTopicsEl = document.getElementById('deferred-topics');
  const calibStatusEl = document.getElementById('calib-status');

  function escapeHtml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function svgCoords(evt) {
    const rect = svg.getBoundingClientRect();
    const scaleX = 1050 / rect.width;
    const scaleY = 560 / rect.height;
    return {
      x: Math.max(10, Math.min(1040 - NODE_W, (evt.clientX - rect.left) * scaleX)),
      y: Math.max(10, Math.min(550 - NODE_H, (evt.clientY - rect.top) * scaleY)),
      rawX: (evt.clientX - rect.left) * scaleX,
      rawY: (evt.clientY - rect.top) * scaleY
    };
  }

  function setMode(nextMode) {
    mode = nextMode;
    connectSourceId = null;
    document.querySelectorAll('.mode-btn').forEach(btn => {
      btn.classList.toggle('active-tool', btn.dataset.mode === mode);
    });
    if (mode === 'connect') {
      statusMsg.textContent = '연결 시작 노드를 클릭한 뒤 도착 노드를 클릭하세요.';
    } else if (mode === 'pen') {
      statusMsg.textContent = '캔버스에 마우스를 드래그해 자유 메모를 그리세요.';
    } else {
      statusMsg.textContent = '노드를 드래그해 배치하거나 클릭해 속성을 편집하세요.';
    }
    renderBoard();
  }

  /* C2: Searchable Scenario Picker */
  function toggleScenarioPopover(forceOpen) {
    const next = typeof forceOpen === 'boolean' ? forceOpen : !scenarioPopover.classList.contains('open');
    scenarioPopover.classList.toggle('open', next);
    scenarioTrigger.setAttribute('aria-expanded', String(next));
    if (next) {
      renderScenarioList();
      scenarioSearch.focus();
    }
  }

  function levelBucket(targetLevel) {
    const s = String(targetLevel || '').toLowerCase();
    if (s.includes('staff') || s.includes('principal') || s.includes('5년')) return 'Staff+';
    return 'Senior';
  }

  function renderScenarioFilters() {
    const buckets = ['ALL', 'Senior', 'Staff+'];
    scenarioFilters.innerHTML = '';
    buckets.forEach(b => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'filter-chip' + (scenarioLevelFilter === b ? ' active' : '');
      btn.textContent = b === 'ALL' ? `전체 (${scenarios.length})` : b;
      btn.addEventListener('click', () => {
        scenarioLevelFilter = b;
        renderScenarioFilters();
        renderScenarioList();
      });
      scenarioFilters.appendChild(btn);
    });
  }

  function renderScenarioList() {
    const q = scenarioQuery.trim().toLowerCase();
    const filtered = scenarios.filter(sc => {
      const matchLevel = scenarioLevelFilter === 'ALL' || levelBucket(sc.targetLevel) === scenarioLevelFilter;
      const matchQuery = !q ||
        sc.title.toLowerCase().includes(q) ||
        sc.scenarioId.toLowerCase().includes(q) ||
        sc.problemBrief.toLowerCase().includes(q);
      return matchLevel && matchQuery;
    });

    scenarioList.innerHTML = '';
    if (filtered.length === 0) {
      const empty = document.createElement('div');
      empty.style.color = 'var(--text-muted)';
      empty.style.padding = '12px';
      empty.textContent = '검색 조건에 맞는 시나리오가 없습니다.';
      scenarioList.appendChild(empty);
      return;
    }

    filtered.forEach(sc => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'scenario-item' + (sc.scenarioId === selectedScenarioId ? ' selected' : '');
      btn.innerHTML = `
        <div class="scenario-item-head">
          <span class="scenario-item-title">${escapeHtml(sc.title)}</span>
          <span class="badge mono">${escapeHtml(levelBucket(sc.targetLevel))}</span>
        </div>
        <div class="scenario-item-brief">${escapeHtml(sc.problemBrief)}</div>
      `;
      btn.addEventListener('click', () => {
        selectedScenarioId = sc.scenarioId;
        scenarioTriggerLabel.textContent = sc.title;
        toggleScenarioPopover(false);
        startNewSession(sc.scenarioId);
      });
      scenarioList.appendChild(btn);
    });
  }

  /* C3: 4-Step Horizontal Stepper + Deferred Topics */
  function renderStageBar() {
    const bar = document.getElementById('stage-bar');
    bar.innerHTML = '';
    if (!session) return;
    const currentIdx = STAGES.findIndex(s => s.id === session.currentStage);

    STAGES.forEach((st, idx) => {
      const item = document.createElement('div');
      const stateClass = idx === currentIdx ? 'current' : idx < currentIdx ? 'done' : '';
      item.className = `step-item ${stateClass}`.trim();

      const dot = document.createElement('span');
      dot.className = 'step-dot';
      dot.textContent = idx < currentIdx ? '✓' : st.num;

      const label = document.createElement('span');
      label.textContent = st.label;

      item.append(dot, label);
      bar.appendChild(item);

      if (idx < STAGES.length - 1) {
        const line = document.createElement('div');
        line.className = 'step-line' + (idx < currentIdx ? ' done' : '');
        bar.appendChild(line);
      }
    });

    const deferred = session.deferredDeepDiveTopics || [];
    deferredTopicsEl.innerHTML = '';
    if (deferred.length > 0) {
      const countChip = document.createElement('span');
      countChip.className = 'badge warn';
      countChip.textContent = `이월 Deep Dive (${deferred.length})`;
      countChip.title = deferred.join('\n');
      deferredTopicsEl.appendChild(countChip);
      deferred.forEach(topic => {
        const chip = document.createElement('span');
        chip.className = 'badge';
        chip.textContent = topic.length > 34 ? topic.slice(0, 33) + '…' : topic;
        chip.title = topic;
        deferredTopicsEl.appendChild(chip);
      });
    }
  }

  function renderHeaderRouteBadge() {
    if (!session || !session.turns || session.turns.length === 0) {
      headerRouteBadge.className = 'badge mono';
      headerRouteBadge.textContent = 'Judge: 대기';
      return;
    }
    const lastRoute = session.turns[session.turns.length - 1].judgeRoute;
    if (lastRoute === 'FRONTIER_API_FALLBACK') {
      headerRouteBadge.className = 'badge mono route-fallback';
      headerRouteBadge.textContent = 'Judge: FALLBACK';
      headerRouteBadge.title = '로컬 Judge 오류 또는 대기열 포화로 폴백 경로 사용됨';
    } else {
      headerRouteBadge.className = 'badge mono route-local';
      headerRouteBadge.textContent = 'Judge: LOCAL vLLM';
      headerRouteBadge.title = '로컬 전용 Rubric Judge 경로';
    }
  }

  function renderInspector() {
    inspectorBar.innerHTML = '';
    if (selectedNodeId) {
      const node = board.nodes.find(n => n.id === selectedNodeId);
      if (!node) return;
      const labelInput = document.createElement('input');
      labelInput.type = 'text';
      labelInput.value = node.label;
      labelInput.setAttribute('aria-label', '노드 이름');
      labelInput.addEventListener('input', () => {
        node.label = labelInput.value;
        renderBoard();
      });

      const haLabel = document.createElement('label');
      haLabel.style.display = 'flex';
      haLabel.style.alignItems = 'center';
      haLabel.style.gap = '4px';
      const haCheck = document.createElement('input');
      haCheck.type = 'checkbox';
      haCheck.checked = Boolean(node.redundant);
      haCheck.addEventListener('change', () => {
        node.redundant = haCheck.checked;
        auditBoardLive();
      });
      haLabel.append(haCheck, document.createTextNode('다중화/클러스터(HA)'));

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'danger-btn';
      delBtn.textContent = '노드 삭제';
      delBtn.addEventListener('click', () => {
        board.nodes = board.nodes.filter(n => n.id !== node.id);
        board.edges = board.edges.filter(e => e.from !== node.id && e.to !== node.id);
        selectedNodeId = null;
        auditBoardLive();
      });

      const tag = document.createElement('span');
      tag.className = 'badge mono';
      tag.textContent = `선택 노드: ${node.kind}`;
      inspectorBar.append(tag, labelInput, haLabel, delBtn);
      return;
    }

    if (selectedEdgeIdx !== null && board.edges[selectedEdgeIdx]) {
      const edge = board.edges[selectedEdgeIdx];
      const modeSel = document.createElement('select');
      ['SYNC', 'ASYNC', 'REPLICATION'].forEach(m => {
        const opt = document.createElement('option');
        opt.value = m;
        opt.textContent = m === 'SYNC' ? 'SYNC (동기 호출)' : m === 'ASYNC' ? 'ASYNC (비동기 이벤트)' : 'REPLICATION (복제/대사)';
        if (edge.callMode === m) opt.selected = true;
        modeSel.appendChild(opt);
      });
      modeSel.addEventListener('change', () => {
        edge.callMode = modeSel.value;
        auditBoardLive();
      });

      const cbLabel = document.createElement('label');
      cbLabel.style.display = 'flex';
      cbLabel.style.alignItems = 'center';
      cbLabel.style.gap = '4px';
      const cbCheck = document.createElement('input');
      cbCheck.type = 'checkbox';
      cbCheck.checked = Boolean(edge.hasTimeoutOrCb);
      cbCheck.addEventListener('change', () => {
        edge.hasTimeoutOrCb = cbCheck.checked;
        auditBoardLive();
      });
      cbLabel.append(cbCheck, document.createTextNode('Timeout + Circuit Breaker'));

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'danger-btn';
      delBtn.textContent = '연결선 삭제';
      delBtn.addEventListener('click', () => {
        board.edges.splice(selectedEdgeIdx, 1);
        selectedEdgeIdx = null;
        auditBoardLive();
      });

      const tag = document.createElement('span');
      tag.className = 'badge mono';
      tag.textContent = `선택 연결: ${edge.from} -> ${edge.to}`;
      inspectorBar.append(tag, modeSel, cbLabel, delBtn);
      return;
    }

    inspectorBar.innerHTML = '<span style="color:var(--text-muted);">노드 클릭: 이름·HA 편집 | 화살표 클릭: SYNC/ASYNC·CB 토글 | [화살표 연결]: 두 노드를 차례로 클릭</span>';
  }

  /* C5: Findings Strip (Blocker-first + count header + pulse focus) */
  function renderFindings() {
    findingsStrip.innerHTML = '';
    const sorted = [...(findings || [])].sort((a, b) => Number(Boolean(b.blocksHldGate)) - Number(Boolean(a.blocksHldGate)));
    const blockerCount = sorted.filter(f => f.blocksHldGate).length;
    const warnCount = sorted.length - blockerCount;

    const header = document.createElement('div');
    header.className = 'findings-header';
    header.innerHTML = `<span>정적 점검 (BLOCKER ${blockerCount} · WARNING ${warnCount})</span><span>항목 클릭 시 캔버스 포커스</span>`;
    findingsStrip.appendChild(header);

    if (sorted.length === 0) {
      const okDiv = document.createElement('div');
      okDiv.style.color = '#34d399';
      okDiv.textContent = '치명적 단일장애점(SPOF)이나 미보호 외부 동기 호출이 없습니다.';
      findingsStrip.appendChild(okDiv);
      return;
    }

    sorted.forEach(f => {
      const sev = f.blocksHldGate ? 'BLOCKER' : (f.severity || 'WARNING');
      const row = document.createElement('div');
      row.className = `finding-row ${sev}`;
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

  function renderBoard() {
    nodeLayer.innerHTML = '';
    edgeLayer.innerHTML = '';
    penLayer.innerHTML = '';

    const blockerNodeIds = new Set(findings.filter(f => f.blocksHldGate && f.targetNodeId).map(f => f.targetNodeId));
    const warnNodeIds = new Set(findings.filter(f => !f.blocksHldGate && f.targetNodeId).map(f => f.targetNodeId));
    const blockerEdges = new Set(findings.filter(f => f.blocksHldGate && f.targetEdgeFrom && f.targetEdgeTo).map(f => `${f.targetEdgeFrom}->${f.targetEdgeTo}`));

    freehandPaths.forEach(pts => {
      if (pts.length < 2) return;
      const p = document.createElementNS(svgNs, 'path');
      p.setAttribute('d', pts.map((pt, i) => `${i === 0 ? 'M' : 'L'} ${pt.x.toFixed(1)} ${pt.y.toFixed(1)}`).join(' '));
      p.setAttribute('fill', 'none');
      p.setAttribute('stroke', '#94a3b8');
      p.setAttribute('stroke-width', '2');
      p.setAttribute('stroke-linecap', 'round');
      penLayer.appendChild(p);
    });

    const nodeMap = Object.fromEntries(board.nodes.map(n => [n.id, n]));

    board.edges.forEach((edge, idx) => {
      const src = nodeMap[edge.from];
      const dst = nodeMap[edge.to];
      if (!src || !dst) return;

      const x1 = src.x + NODE_W / 2;
      const y1 = src.y + NODE_H / 2;
      const x2 = dst.x + NODE_W / 2;
      const y2 = dst.y + NODE_H / 2;
      const dx = x2 - x1;
      const dy = y2 - y1;
      const dist = Math.hypot(dx, dy) || 1;
      const startX = x1 + (dx / dist) * 62;
      const startY = y1 + (dy / dist) * 32;
      const endX = x2 - (dx / dist) * 72;
      const endY = y2 - (dy / dist) * 36;

      const edgeKey = `${edge.from}->${edge.to}`;
      const isDanger = blockerEdges.has(edgeKey);
      const isSelected = selectedEdgeIdx === idx;
      const isPulsed = pulseTarget && pulseTarget.type === 'edge' && pulseTarget.key === edgeKey;

      const g = document.createElementNS(svgNs, 'g');
      g.style.cursor = 'pointer';

      const strokeColor = isDanger
        ? '#ef4444'
        : edge.callMode === 'ASYNC'
          ? '#34d399'
          : edge.callMode === 'REPLICATION'
            ? '#a855f7'
            : '#60a5fa';
      const markerEnd = isDanger
        ? 'url(#arrow-danger)'
        : edge.callMode === 'ASYNC'
          ? 'url(#arrow-async)'
          : edge.callMode === 'REPLICATION'
            ? 'url(#arrow-rep)'
            : 'url(#arrow-normal)';

      const line = document.createElementNS(svgNs, 'line');
      line.setAttribute('x1', startX);
      line.setAttribute('y1', startY);
      line.setAttribute('x2', endX);
      line.setAttribute('y2', endY);
      line.setAttribute('stroke', strokeColor);
      line.setAttribute('stroke-width', isSelected || isDanger ? '3.5' : '2.4');
      if (edge.callMode !== 'SYNC') line.setAttribute('stroke-dasharray', '6 4');
      line.setAttribute('marker-end', markerEnd);
      if (isDanger) line.setAttribute('filter', 'url(#blocker-glow)');
      if (isPulsed) line.classList.add('svg-focus-pulse');

      const hitLine = document.createElementNS(svgNs, 'line');
      hitLine.setAttribute('x1', startX);
      hitLine.setAttribute('y1', startY);
      hitLine.setAttribute('x2', endX);
      hitLine.setAttribute('y2', endY);
      hitLine.setAttribute('stroke', 'transparent');
      hitLine.setAttribute('stroke-width', '16');

      const midX = (startX + endX) / 2;
      const midY = (startY + endY) / 2 - 8;
      const cbMark = edge.callMode === 'SYNC' ? (edge.hasTimeoutOrCb ? ' [CB]' : ' [No-CB!]') : '';
      const labelStr = `${edge.callMode}${cbMark}`;

      if (isDanger) {
        const pillBg = document.createElementNS(svgNs, 'rect');
        pillBg.setAttribute('x', midX - 46);
        pillBg.setAttribute('y', midY - 11);
        pillBg.setAttribute('width', '92');
        pillBg.setAttribute('height', '16');
        pillBg.setAttribute('rx', '4');
        pillBg.setAttribute('fill', 'rgba(239,68,68,0.28)');
        pillBg.setAttribute('stroke', '#ef4444');
        pillBg.setAttribute('stroke-width', '1');
        g.appendChild(pillBg);
      }

      const badgeText = document.createElementNS(svgNs, 'text');
      badgeText.setAttribute('x', midX);
      badgeText.setAttribute('y', midY);
      badgeText.setAttribute('text-anchor', 'middle');
      badgeText.setAttribute('fill', isDanger ? '#fecaca' : '#cbd5e1');
      badgeText.setAttribute('font-size', '11');
      badgeText.setAttribute('font-weight', '600');
      badgeText.setAttribute('font-family', 'JetBrains Mono, monospace');
      badgeText.textContent = labelStr;

      g.append(line, hitLine, badgeText);
      g.addEventListener('click', (evt) => {
        evt.stopPropagation();
        selectedNodeId = null;
        selectedEdgeIdx = idx;
        renderInspector();
        renderBoard();
      });
      edgeLayer.appendChild(g);
    });

    board.nodes.forEach(node => {
      const g = document.createElementNS(svgNs, 'g');
      g.setAttribute('transform', `translate(${node.x}, ${node.y})`);
      g.style.cursor = mode === 'connect' ? 'crosshair' : 'grab';

      const isBlocker = blockerNodeIds.has(node.id);
      const isWarn = warnNodeIds.has(node.id);
      const isSelected = selectedNodeId === node.id || connectSourceId === node.id;
      const isPulsed = pulseTarget && pulseTarget.type === 'node' && pulseTarget.key === node.id;

      if (isSelected) {
        const ring = document.createElementNS(svgNs, 'rect');
        ring.setAttribute('x', '-3');
        ring.setAttribute('y', '-3');
        ring.setAttribute('width', NODE_W + 6);
        ring.setAttribute('height', NODE_H + 6);
        ring.setAttribute('rx', '12');
        ring.setAttribute('fill', 'none');
        ring.setAttribute('stroke', '#60a5fa');
        ring.setAttribute('stroke-width', '2');
        if (isPulsed) ring.classList.add('svg-focus-pulse');
        g.appendChild(ring);
      }

      const rect = document.createElementNS(svgNs, 'rect');
      rect.setAttribute('width', NODE_W);
      rect.setAttribute('height', NODE_H);
      rect.setAttribute('rx', '10');
      rect.setAttribute('fill', '#141d2e');
      rect.setAttribute('stroke', isBlocker ? '#ef4444' : isWarn ? '#f59e0b' : (KIND_COLORS[node.kind] || '#475569'));
      rect.setAttribute('stroke-width', isBlocker ? '3' : isWarn ? '2.5' : '1.8');
      if (isWarn && !isBlocker) rect.setAttribute('stroke-dasharray', '5 3');
      if (isBlocker) rect.setAttribute('filter', 'url(#blocker-glow)');

      const kindText = document.createElementNS(svgNs, 'text');
      kindText.setAttribute('x', '10');
      kindText.setAttribute('y', '18');
      kindText.setAttribute('fill', KIND_COLORS[node.kind] || '#93c5fd');
      kindText.setAttribute('font-size', '10');
      kindText.setAttribute('font-weight', '700');
      kindText.setAttribute('font-family', 'JetBrains Mono, monospace');
      kindText.textContent = `${node.kind} · ${node.redundant ? 'HA' : 'Single'}`;

      const titleText = document.createElementNS(svgNs, 'text');
      titleText.setAttribute('x', '10');
      titleText.setAttribute('y', '42');
      titleText.setAttribute('fill', '#f1f5f9');
      titleText.setAttribute('font-size', '13');
      titleText.setAttribute('font-weight', '600');
      titleText.textContent = node.label.length > 18 ? node.label.slice(0, 17) + '…' : node.label;

      g.append(rect, kindText, titleText);

      if (isBlocker || isWarn) {
        const alertPill = document.createElementNS(svgNs, 'text');
        alertPill.setAttribute('x', NODE_W - 8);
        alertPill.setAttribute('y', '18');
        alertPill.setAttribute('text-anchor', 'end');
        alertPill.setAttribute('fill', isBlocker ? '#f87171' : '#fbbf24');
        alertPill.setAttribute('font-size', '10');
        alertPill.setAttribute('font-weight', '700');
        alertPill.setAttribute('font-family', 'JetBrains Mono, monospace');
        alertPill.textContent = isBlocker ? 'BLOCKER' : 'SPOF';
        g.appendChild(alertPill);
      }

      g.addEventListener('pointerdown', (evt) => {
        evt.stopPropagation();
        if (mode === 'connect') {
          if (!connectSourceId) {
            connectSourceId = node.id;
            statusMsg.textContent = `출발 노드(${node.label}) 선택됨 -> 도착 노드를 클릭하세요.`;
            renderBoard();
          } else if (connectSourceId !== node.id) {
            const exists = board.edges.some(e => e.from === connectSourceId && e.to === node.id);
            if (!exists) {
              const defaultAsync = node.kind === 'QUEUE';
              board.edges.push({
                from: connectSourceId,
                to: node.id,
                callMode: defaultAsync ? 'ASYNC' : 'SYNC',
                hasTimeoutOrCb: node.kind !== 'EXTERNAL_API'
              });
            }
            connectSourceId = null;
            setMode('select');
            auditBoardLive();
          }
          return;
        }
        selectedEdgeIdx = null;
        selectedNodeId = node.id;
        const pt = svgCoords(evt);
        draggingNode = { node, offsetX: pt.rawX - node.x, offsetY: pt.rawY - node.y };
        renderInspector();
        renderBoard();
      });

      nodeLayer.appendChild(g);
    });

    pulseTarget = null;
  }

  svg.addEventListener('pointerdown', (evt) => {
    if (mode === 'pen') {
      const pt = svgCoords(evt);
      activePenPoints = [{ x: pt.rawX, y: pt.rawY }];
      freehandPaths.push(activePenPoints);
      renderBoard();
      return;
    }
    selectedNodeId = null;
    selectedEdgeIdx = null;
    connectSourceId = null;
    renderInspector();
    renderBoard();
  });

  window.addEventListener('pointermove', (evt) => {
    if (draggingNode) {
      const pt = svgCoords(evt);
      draggingNode.node.x = Math.max(10, Math.min(1040 - NODE_W, pt.rawX - draggingNode.offsetX));
      draggingNode.node.y = Math.max(10, Math.min(550 - NODE_H, pt.rawY - draggingNode.offsetY));
      renderBoard();
    } else if (activePenPoints) {
      const pt = svgCoords(evt);
      activePenPoints.push({ x: pt.rawX, y: pt.rawY });
      renderBoard();
    }
  });

  window.addEventListener('pointerup', () => {
    draggingNode = null;
    activePenPoints = null;
  });

  async function auditBoardLive() {
    renderInspector();
    try {
      const res = await fetch('/api/v1/whiteboard/audit', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(board)
      });
      if (res.ok) {
        findings = await res.json();
      }
    } catch (_) {}
    renderFindings();
    renderBoard();
  }

  /* C4: Enhanced Judge Evaluation Cards */
  function renderChat() {
    chatScroll.innerHTML = '';
    if (!session) return;

    session.turns.forEach(t => {
      const candCard = document.createElement('div');
      candCard.className = 'msg-card candidate';
      const candHead = document.createElement('div');
      candHead.style.fontSize = '11px';
      candHead.style.color = 'var(--text-muted)';
      candHead.style.marginBottom = '4px';
      candHead.className = 'mono';
      candHead.textContent = `Candidate · T${t.turnIndex} · ${t.stageAtSubmission}`;
      const candBody = document.createElement('div');
      candBody.textContent = t.candidateAnswer;
      candCard.append(candHead, candBody);
      chatScroll.appendChild(candCard);

      const ivCard = document.createElement('div');
      ivCard.className = 'msg-card interviewer';
      const ev = t.evaluation;

      const evalHeader = document.createElement('div');
      evalHeader.className = 'eval-header';

      const meta = document.createElement('div');
      meta.className = 'eval-meta';

      const badges = [
        `<span class="badge mono depth-${escapeHtml(ev.oralDepth)}">깊이 ${escapeHtml(ev.oralDepth)}</span>`,
        `<span class="badge mono ev-${escapeHtml(ev.evidenceGrade)}">근거 ${escapeHtml(ev.evidenceGrade)}</span>`
      ];
      if (ev.abstained) {
        badges.push('<span class="badge abstain">판정 보류 (ABSTAIN)</span>');
      } else if (t.advanced) {
        badges.push('<span class="badge ok">✓ 단계 통과</span>');
      } else {
        badges.push('<span class="badge warn">압박 유지</span>');
      }
      if (ev.bluffingDetected) {
        badges.push('<span class="badge danger">과장/오개념 감지</span>');
      }
      if (t.judgeRoute === 'FRONTIER_API_FALLBACK') {
        badges.push('<span class="badge mono route-fallback" title="로컬 Judge 폴백">FALLBACK</span>');
      } else {
        badges.push('<span class="badge mono route-local">LOCAL vLLM</span>');
      }
      if (ev.nextProbeLens) {
        badges.push(`<span class="badge mono">렌즈: ${escapeHtml(ev.nextProbeLens)}</span>`);
      }
      meta.innerHTML = badges.join('');
      evalHeader.appendChild(meta);

      if (t.traceId) {
        const traceLink = document.createElement('a');
        traceLink.className = 'trace-link';
        traceLink.href = `${LANGFUSE_BASE_URL.replace(/\/$/, '')}/trace/${encodeURIComponent(t.traceId)}`;
        traceLink.target = '_blank';
        traceLink.rel = 'noopener noreferrer';
        traceLink.textContent = `trace: ${t.traceId.slice(0, 8)} ↗`;
        traceLink.title = `Langfuse Trace 열기 (클릭 시 traceId 복사): ${t.traceId}`;
        traceLink.addEventListener('click', () => {
          if (navigator.clipboard) {
            navigator.clipboard.writeText(t.traceId).catch(() => {});
          }
        });
        evalHeader.appendChild(traceLink);
      }

      ivCard.appendChild(evalHeader);

      if (ev.abstained) {
        const absBox = document.createElement('div');
        absBox.className = 'callout abstain';
        absBox.textContent = `판정 보류 사유 (ABSTAIN): ${ev.abstainReason || '충분한 아키텍처 근거가 부족해 추가 확인이 필요합니다.'}`;
        ivCard.appendChild(absBox);
      }

      if (t.holdReason) {
        const holdBox = document.createElement('div');
        holdBox.className = 'callout hold';
        holdBox.textContent = `보류 사유: ${t.holdReason}`;
        ivCard.appendChild(holdBox);
      }

      const satisfied = ev.satisfiedCheckpoints || [];
      const gaps = ev.detectedGaps || [];
      if (satisfied.length > 0 || gaps.length > 0) {
        const details = document.createElement('details');
        details.className = 'rubric-details';
        const summary = document.createElement('summary');
        summary.textContent = `▸ 체크포인트 충족 (${satisfied.length}) / 누락·갭 (${gaps.length})`;
        details.appendChild(summary);

        const chips = document.createElement('div');
        chips.className = 'checkpoint-chips';
        satisfied.forEach(s => {
          const span = document.createElement('span');
          span.className = 'badge ok';
          span.textContent = `✓ ${s}`;
          chips.appendChild(span);
        });
        gaps.forEach(g => {
          const span = document.createElement('span');
          span.className = 'badge danger';
          span.textContent = `✕ ${g}`;
          chips.appendChild(span);
        });
        details.appendChild(chips);
        ivCard.appendChild(details);
      }

      const qText = document.createElement('div');
      qText.textContent = ev.followupQuestion;
      ivCard.appendChild(qText);

      // ADR-004 ①: 턴별 꼬리질문 현실성 원클릭 평가
      const rateRow = document.createElement('div');
      rateRow.className = 'rate-row';
      rateRow.innerHTML = '<span>실제 경력 면접 같았나요?</span>';
      const btnWrap = document.createElement('div');
      btnWrap.style.display = 'flex';
      btnWrap.style.gap = '4px';

      [
        { key: 'REALISTIC', label: '실제 면접 같음 👍', cls: 'selected-up' },
        { key: 'OFF_TARGET', label: '어색·논점 이탈 👎', cls: 'selected-down' }
      ].forEach(opt => {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'rate-btn' + (turnRatings[t.turnIndex] === opt.key ? ` ${opt.cls}` : '');
        b.textContent = opt.label;
        b.addEventListener('click', () => {
          turnRatings[t.turnIndex] = opt.key;
          renderChat();
        });
        btnWrap.appendChild(b);
      });

      rateRow.appendChild(btnWrap);
      ivCard.appendChild(rateRow);
      chatScroll.appendChild(ivCard);
    });

    const promptCard = document.createElement('div');
    promptCard.className = 'msg-card interviewer';
    const promptHead = document.createElement('div');
    promptHead.style.fontWeight = '700';
    promptHead.style.color = '#93c5fd';
    promptHead.style.marginBottom = '4px';
    promptHead.textContent = `현재 면접관 질문 (${session.currentStage})`;
    const promptBody = document.createElement('div');
    promptBody.textContent = session.currentPrompt;
    promptCard.append(promptHead, promptBody);
    chatScroll.appendChild(promptCard);
    chatScroll.scrollTop = chatScroll.scrollHeight;
  }

  function renderCalibrationState() {
    document.querySelectorAll('.calib-btn').forEach(btn => {
      btn.classList.toggle('selected', Boolean(savedCalibration && savedCalibration.calib === btn.dataset.calib));
    });
    if (savedCalibration) {
      calibStatusEl.className = 'badge ok';
      calibStatusEl.textContent = `홀드아웃 저장됨 (Langfuse ${savedCalibration.langfuseScoresPublished}건)`;
      calibStatusEl.style.display = 'inline-flex';
    } else {
      calibStatusEl.style.display = 'none';
    }
  }

  async function refreshAlphaSummary() {
    try {
      const res = await fetch('/api/v1/feedback/summary');
      if (!res.ok) return;
      const s = await res.json();
      const badge = document.getElementById('alpha-summary-badge');
      if (s.totalSessions === 0) {
        badge.textContent = '홀드아웃 0세션 · 현실성 -';
      } else {
        badge.textContent = `홀드아웃 ${s.totalSessions}세션 · 현실성 ${(s.realisticProbeRate * 100).toFixed(0)}% · 동의 ${(s.judgmentAgreementRate * 100).toFixed(0)}%`;
      }
    } catch (_) {}
  }

  async function startNewSession(scenarioId) {
    const res = await fetch('/api/v1/sessions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ scenarioId })
    });
    if (!res.ok) return;
    session = await res.json();
    selectedScenarioId = session.scenarioId;
    scenarioTriggerLabel.textContent = session.scenarioTitle;
    board = JSON.parse(JSON.stringify(session.whiteboard));
    findings = session.latestFindings || [];
    selectedNodeId = null;
    selectedEdgeIdx = null;
    freehandPaths = [];
    turnRatings = {};
    savedCalibration = null;

    document.getElementById('brief-title').textContent = `${session.scenarioTitle} (${session.targetLevel})`;
    document.getElementById('brief-desc').textContent = session.problemBrief;

    renderStageBar();
    renderHeaderRouteBadge();
    renderInspector();
    renderFindings();
    renderBoard();
    renderChat();
    renderCalibrationState();
    statusMsg.textContent = '새 모의면접 세션이 시작되었습니다.';
  }

  /* C6: Loading state & duplicate submit prevention */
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
      statusMsg.textContent = '피드백이 반영되었습니다. 캔버스의 강조 표시를 확인하세요.';
    } catch (_) {
      statusMsg.textContent = '네트워크 오류로 제출에 실패했습니다.';
    } finally {
      isSubmitting = false;
      submitTurnBtn.disabled = false;
      submitTurnBtn.textContent = '화이트보드 + 답변 제출';
    }
  }

  scenarioTrigger.addEventListener('click', () => toggleScenarioPopover());
  scenarioSearch.addEventListener('input', () => {
    scenarioQuery = scenarioSearch.value;
    renderScenarioList();
  });
  document.addEventListener('keydown', (evt) => {
    if (evt.key === 'Escape' && scenarioPopover.classList.contains('open')) {
      toggleScenarioPopover(false);
    }
  });
  document.addEventListener('click', (evt) => {
    if (!scenarioPopover.contains(evt.target) && !scenarioTrigger.contains(evt.target)) {
      toggleScenarioPopover(false);
    }
  });

  briefToggleBtn.addEventListener('click', () => {
    const collapsed = briefBox.classList.toggle('collapsed');
    briefToggleBtn.textContent = collapsed ? '브리프 펼치기 ▾' : '브리프 접기 ▴';
  });

  document.querySelectorAll('.mode-btn').forEach(btn => {
    btn.addEventListener('click', () => setMode(btn.dataset.mode));
  });

  document.querySelectorAll('.add-node-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      const kind = btn.dataset.kind;
      const id = 'n-' + Math.random().toString(36).slice(2, 7);
      const count = board.nodes.filter(n => n.kind === kind).length + 1;
      board.nodes.push({
        id,
        label: `${kind} ${count}`,
        kind,
        redundant: kind === 'SERVICE' || kind === 'GATEWAY' || kind === 'CLIENT',
        x: 160 + ((board.nodes.length * 45) % 520),
        y: 90 + ((board.nodes.length * 55) % 340)
      });
      selectedNodeId = id;
      selectedEdgeIdx = null;
      setMode('select');
      auditBoardLive();
    });
  });

  document.getElementById('clear-pen-btn').addEventListener('click', () => {
    freehandPaths = [];
    renderBoard();
  });

  document.getElementById('audit-board-btn').addEventListener('click', auditBoardLive);
  submitTurnBtn.addEventListener('click', submitTurn);
  document.getElementById('new-session-btn').addEventListener('click', () => {
    if (selectedScenarioId) startNewSession(selectedScenarioId);
  });

  answerInput.addEventListener('keydown', (evt) => {
    if ((evt.ctrlKey || evt.metaKey) && evt.key === 'Enter') {
      evt.preventDefault();
      submitTurn();
    }
  });

  // ADR-004 ②: 최종 판정 동의/후함/깐깐함 홀드아웃 저장
  document.querySelectorAll('.calib-btn').forEach(btn => {
    btn.addEventListener('click', async () => {
      if (!session || session.turns.length === 0) {
        statusMsg.textContent = '최소 1턴 이상 면접을 진행한 뒤 판정 평가를 저장할 수 있습니다.';
        return;
      }
      const ratingsPayload = session.turns.map(t => ({
        turnIndex: t.turnIndex,
        probeQuality: turnRatings[t.turnIndex] || 'REALISTIC'
      }));
      const res = await fetch(`/api/v1/sessions/${session.sessionId}/feedback`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          turnRatings: ratingsPayload,
          finalCalibration: btn.dataset.calib
        })
      });
      if (res.ok) {
        const data = await res.json();
        savedCalibration = {
          calib: btn.dataset.calib,
          langfuseScoresPublished: data.langfuseScoresPublished ?? 0
        };
        renderCalibrationState();
        statusMsg.textContent = `현직자 홀드아웃 평가(${btn.textContent})가 저장되었습니다.`;
        refreshAlphaSummary();
      }
    });
  });

  async function init() {
    const res = await fetch('/api/v1/scenarios');
    scenarios = await res.json();
    scenarioCountBadge.textContent = String(scenarios.length);
    renderScenarioFilters();
    renderScenarioList();
    await refreshAlphaSummary();
    if (scenarios.length > 0) {
      await startNewSession(scenarios[0].scenarioId);
    }
  }

  init();
})();
