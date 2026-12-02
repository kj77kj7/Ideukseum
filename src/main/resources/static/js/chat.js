/* AI 상담 화면: /api/chat/stream (SSE) ↔ Spring AI ChatClient */
(() => {
    'use strict';

    const {$, $$, esc, man} = UI;

    const state = {
        conversationId: newId(),
        busy: false,
        result: null,
        typeFilter: 'all',
        aiLabel: 'AI가 답변을 만드는 중이에요'
    };

    const els = {
        scroll: $('#chatScroll'),
        messages: $('#messages'),
        input: $('#input'),
        send: $('#sendBtn'),
        panel: $('#resultPanel'),
        panelBody: $('#panelBody'),
        panelMeta: $('#panelMeta'),
        panelBadge: $('#panelBadge')
    };
    const emptyPanelHtml = els.panelBody.innerHTML;

    function newId() {
        try { return crypto.randomUUID(); } catch { return 'c-' + Date.now() + '-' + Math.random().toString(16).slice(2); }
    }

    /* ---------- 가벼운 마크다운 (굵게 · 목록 · 코드) ---------- */
    function renderMarkdown(text) {
        const inline = s => esc(s)
            .replace(/\*\*(.+?)\*\*/g, '<b>$1</b>')
            .replace(/`([^`]+)`/g, '<code>$1</code>');
        const out = [];
        let list = null;
        const closeList = () => { if (list) { out.push(`</${list}>`); list = null; } };

        for (const raw of text.split('\n')) {
            const line = raw.trimEnd();
            const ul = line.match(/^\s*[-*•]\s+(.*)$/);
            const ol = line.match(/^\s*\d+[.)]\s+(.*)$/);
            if (ul || ol) {
                const tag = ul ? 'ul' : 'ol';
                if (list !== tag) { closeList(); out.push(`<${tag}>`); list = tag; }
                out.push(`<li>${inline((ul || ol)[1])}</li>`);
            } else if (!line.trim()) {
                closeList();
            } else {
                closeList();
                const h = line.match(/^#{1,4}\s+(.*)$/);
                out.push(h ? `<p><b>${inline(h[1])}</b></p>` : `<p>${inline(line)}</p>`);
            }
        }
        closeList();
        return out.join('');
    }

    /* ---------- 메시지 ---------- */
    function scrollToBottom() {
        els.scroll.scrollTop = els.scroll.scrollHeight;
    }

    function hideWelcome() {
        const w = $('#welcome');
        if (w) w.remove();
    }

    function addUser(text) {
        hideWelcome();
        const el = document.createElement('div');
        el.className = 'msg msg--user';
        el.innerHTML = `<div class="bubble">${esc(text)}</div>`;
        els.messages.appendChild(el);
        scrollToBottom();
        return el;
    }

    /** 서버가 가린 문장으로 내 말풍선을 바꾸고, 가린 부분(*)을 강조한다 */
    function showMasked(userEl, masked) {
        $('.bubble', userEl).innerHTML = esc(masked)
            .replace(/(?:\d{3}-)?\*{3,}[-*@]*\*/g, m => `<mark class="masked">${m}</mark>`);
    }

    function addBot() {
        const el = document.createElement('div');
        el.className = 'msg msg--bot';
        el.innerHTML = `<div class="bot-avatar">₩</div><div class="bubble"><span class="typing"><i></i><i></i><i></i></span></div>`;
        els.messages.appendChild(el);
        scrollToBottom();
        // 서버가 바로 답하는 경우는 곧 지워지고, 로컬 AI가 답할 때만 이 안내가 보인다
        setTimeout(() => {
            const typing = $('.typing', el);
            if (typing) {
                typing.insertAdjacentHTML('afterend', `<span class="typing-label">${esc(state.aiLabel)}</span>`);
                scrollToBottom();
            }
        }, 1500);
        return el;
    }

    function addResultChip(r) {
        const b = r.bundle;
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'result-chip';
        btn.innerHTML = `
            <span class="result-chip__icon">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M4 19V9M10 19V5M16 19v-7"/></svg>
            </span>
            <span>
                <b>정부 지원금 ${UI.man(b.totalSupport)} · 추천 ${b.items.length}개</b>
                <small>${r.evaluations.length}개 제도를 비교했어요 · ${esc(r.computedAt)}</small>
            </span>
            <span class="result-chip__go">비교표 보기 →</span>`;
        btn.addEventListener('click', () => openPanel());
        els.messages.appendChild(btn);
        scrollToBottom();
    }

    /* ---------- 전송 · 스트리밍 ---------- */
    async function send(text) {
        text = text.trim();
        if (!text || state.busy) return;
        setBusy(true);
        const userEl = addUser(text);
        const botEl = addBot();
        const bubble = $('.bubble', botEl);
        let answer = '';

        try {
            const res = await fetch('/api/chat/stream', {
                method: 'POST',
                headers: {'Content-Type': 'application/json', 'Accept': 'text/event-stream'},
                body: JSON.stringify({conversationId: state.conversationId, message: text})
            });
            if (!res.ok || !res.body) throw new Error(`HTTP ${res.status}`);

            await readSse(res.body, ev => {
                if (ev.type === 'token') {
                    answer += ev.text;
                    bubble.innerHTML = renderMarkdown(answer);
                    bubble.classList.add('cursor');
                    scrollToBottom();
                } else if (ev.type === 'masked') {
                    showMasked(userEl, ev.text);
                } else if (ev.type === 'notice') {
                    addNotice(ev.text);
                } else if (ev.type === 'sources') {
                    addSources(botEl, ev.sources);
                } else if (ev.type === 'draft') {
                    showDraft(ev.draft);
                } else if (ev.type === 'result') {
                    showResult(ev.result);
                    addResultChip(ev.result);
                } else if (ev.type === 'error') {
                    botEl.classList.add('msg--error');
                    bubble.innerHTML = renderMarkdown(ev.text);
                    checkAiStatus();
                }
            });
            if (!answer && !botEl.classList.contains('msg--error')) {
                bubble.innerHTML = '<p class="muted">답변이 비어 있어요. 다시 한 번 말씀해 주세요.</p>';
            }
        } catch (e) {
            botEl.classList.add('msg--error');
            bubble.innerHTML = '<p>서버에 연결할 수 없어요. 스프링부트 서버가 켜져 있는지 확인해 주세요.</p>';
        } finally {
            bubble.classList.remove('cursor');
            setBusy(false);
            scrollToBottom();
            els.input.focus();
        }
    }

    /** 개인정보 마스킹 같은 안내. 사용자 말풍선 바로 아래에 작게 표시 */
    function addNotice(text) {
        const el = document.createElement('div');
        el.className = 'notice';
        el.innerHTML = `<span aria-hidden="true">🔒</span> ${esc(text)}`;
        const bot = els.messages.lastElementChild;
        els.messages.insertBefore(el, bot);
    }

    /** 답변의 근거가 된 안내문. 같은 제도는 한 번만 보여 준다 */
    function addSources(botEl, sources) {
        const seen = new Set();
        const chips = sources.filter(s => {
            const key = `${s.productName}·${s.section}`;
            if (seen.has(key)) return false;
            seen.add(key);
            return true;
        }).map(s => `<span class="source-chip" title="유사도 ${s.score}">${esc(s.productName)}${s.section ? ' · ' + esc(s.section) : ''}</span>`).join('');
        const el = document.createElement('div');
        el.className = 'sources';
        el.innerHTML = `<span class="sources__label">근거 안내문</span>${chips}`;
        botEl.after(el);
    }

    /** fetch 스트림에서 SSE 이벤트(data: JSON)를 꺼낸다 */
    async function readSse(body, onEvent) {
        const reader = body.getReader();
        const decoder = new TextDecoder();
        let buf = '';
        for (;;) {
            const {value, done} = await reader.read();
            if (done) break;
            buf += decoder.decode(value, {stream: true});
            let idx;
            while ((idx = buf.search(/\r?\n\r?\n/)) >= 0) {
                const chunk = buf.slice(0, idx);
                buf = buf.slice(idx).replace(/^\r?\n\r?\n/, '');
                const data = chunk.split(/\r?\n/)
                    .filter(l => l.startsWith('data:'))
                    .map(l => l.slice(5))
                    .join('\n');
                if (data) {
                    try { onEvent(JSON.parse(data)); } catch { /* 불완전한 이벤트는 건너뛴다 */ }
                }
            }
        }
    }

    function setBusy(busy) {
        state.busy = busy;
        els.send.disabled = busy || !els.input.value.trim();
        els.input.placeholder = busy ? '답변을 만드는 중이에요…' : '예) 29살 계약직, 연봉 3,200이고 월 70만원 저축 가능해요';
    }

    /* ---------- 결과 패널 ---------- */
    const JOB_LABELS = {REGULAR: '정규직', CONTRACT: '계약직', FREELANCE: '프리랜서', JOB_SEEKER: '구직자', STUDENT: '학생'};

    /** 계산 전: 대화에서 파악한 조건을 빈 패널의 체크 칩에 표시한다 */
    function showDraft(d) {
        if (state.result) return;
        const values = {
            age: d.age != null ? `${d.age}세` : null,
            income: d.annualIncome != null ? (d.annualIncome === 0 ? '소득 없음' : `연 ${d.annualIncome.toLocaleString('ko-KR')}만원`) : null,
            job: d.employmentType ? JOB_LABELS[d.employmentType] : null,
            saving: d.monthlySaving != null ? `월 ${d.monthlySaving}만원` : null,
            goal: d.goalMonths != null ? (d.goalMonths >= 120 ? '시점 미정' : `${UI.months(d.goalMonths)} 후`) : null
        };
        $$('.panel-empty__steps li', els.panelBody).forEach(li => {
            const v = values[li.dataset.key];
            li.classList.toggle('is-done', !!v);
            if (v) li.textContent = v;
        });
        const count = Object.values(values).filter(Boolean).length;
        if (count) els.panelMeta.textContent = `조건 ${count}/5 파악됨`;
    }

    function showResult(r) {
        state.result = r;
        renderPanel();
        els.panel.classList.add('is-updated');
        setTimeout(() => els.panel.classList.remove('is-updated'), 5000);
        els.panelBadge.hidden = els.panel.classList.contains('is-open');
    }

    function renderPanel() {
        const r = state.result;
        const p = r.profile;
        const b = r.bundle;
        const picked = new Set(b.items.map(e => e.productId));

        const rows = r.evaluations.filter(e =>
            state.typeFilter === 'all' || e.typeLabel === state.typeFilter);

        els.panelMeta.textContent = `${r.computedAt} 계산 · 공공 API 공식 안내 기준`;
        els.panelBody.innerHTML = `
            <div class="profile-chips">
                <span>${p.age}세</span>
                <span>연 ${p.annualIncome.toLocaleString('ko-KR')}만원</span>
                <span>${JOB_LABELS[p.employmentType] ?? p.employmentType}</span>
                <span>월 ${p.monthlySaving}만원 저축</span>
                <span>${p.goalMonths >= 120 ? '목표 시점 미정' : UI.months(p.goalMonths) + ' 후 사용'}</span>
            </div>

            <div class="p-total">
                <div class="summary__label">추천 조합 정부 지원금 <span class="hint">공식 안내 기준</span></div>
                <div class="summary__big ${b.totalSupport > 0 ? 'pos' : ''}">${b.items.some(e => e.upTo) ? '최대 ' : ''}${man(b.totalSupport)}</div>
                <div class="p-total__stats">
                    <span>자격 통과 <b>${r.evaluations.length}개</b></span>
                    <span>월 납입 <b>${man(b.monthlyDepositUsed)}</b> / ${man(b.monthlySavingBudget)}</span>
                </div>
            </div>

            <div class="p-sec">
                <div class="p-sec__head"><h3>추천 조합</h3></div>
                ${UI.bundleList(b.items)}
            </div>

            <div class="p-sec">
                <div class="p-sec__head">
                    <h3>제도별 비교</h3>
                    <div class="tabs" id="panelTabs">
                        ${['all', '정책금융', '현금지원'].map(t => `<button class="tab ${state.typeFilter === t ? 'is-active' : ''}" data-type="${t}">${t === 'all' ? '전체' : t}</button>`).join('')}
                    </div>
                </div>
                <ul class="mini-list">${UI.compactRows(UI.sortRows(rows, 'supportTotal'), picked)}</ul>
            </div>

            ${r.exclusions.length ? `
            <details class="p-sec p-excluded">
                <summary>자격요건을 통과하지 못한 제도 ${r.exclusions.length}개</summary>
                <ul>${r.exclusions.map(x => `<li><b>${esc(x.name)}</b><span class="muted">${x.reasons.map(esc).join(' · ')}</span></li>`).join('')}</ul>
            </details>` : ''}

            <a class="p-link" href="/calculator.html">빠른 계산기에서 조건 바꿔 보기 →</a>`;
    }

    els.panelBody.addEventListener('click', e => {
        const tab = e.target.closest('#panelTabs .tab');
        if (!tab) return;
        state.typeFilter = tab.dataset.type;
        renderPanel();
    });
    UI.bindDetailClicks(els.panelBody, () => state.result);

    function openPanel() {
        els.panel.classList.add('is-open');
        els.panel.classList.remove('is-updated');
        els.panelBadge.hidden = true;
        $('#panelToggle').setAttribute('aria-expanded', 'true');
    }

    function closePanel() {
        els.panel.classList.remove('is-open');
        $('#panelToggle').setAttribute('aria-expanded', 'false');
    }

    $('#panelToggle').addEventListener('click', () => els.panel.classList.contains('is-open') ? closePanel() : openPanel());
    $('#panelClose').addEventListener('click', closePanel);

    /* ---------- 입력창 ---------- */
    function autosize() {
        // 비어 있으면 placeholder 줄바꿈이 scrollHeight에 잡히므로 기본 높이로 둔다
        els.input.style.height = 'auto';
        if (els.input.value) {
            els.input.style.height = Math.min(els.input.scrollHeight, 160) + 'px';
        }
        els.send.disabled = state.busy || !els.input.value.trim();
    }

    els.input.addEventListener('input', autosize);
    els.input.addEventListener('keydown', e => {
        if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
            e.preventDefault();
            $('#composer').requestSubmit();
        }
    });
    $('#composer').addEventListener('submit', e => {
        e.preventDefault();
        const text = els.input.value;
        els.input.value = '';
        autosize();
        send(text);
    });

    els.messages.addEventListener('click', e => {
        const starter = e.target.closest('.starter');
        if (starter) send(starter.dataset.prompt);
    });

    /* 조건 카드: 폼 값을 자연어 문장으로 바꿔 보낸다 */
    $('#formCardBtn').addEventListener('click', () => {
        if ($('.form-card', els.messages)) {
            $('.form-card input', els.messages).focus();
            return;
        }
        hideWelcome();
        const node = $('#formCardTpl').content.firstElementChild.cloneNode(true);
        els.messages.appendChild(node);
        scrollToBottom();
        $('form', node).addEventListener('submit', e => {
            e.preventDefault();
            const f = new FormData(e.target);
            const goal = Number(f.get('goal'));
            const goalText = goal >= 120 ? '쓸 시점은 아직 정하지 않았어요' : `${goal / 12}년 뒤에 쓸 돈이에요`;
            node.remove();
            send(`${f.get('age')}살 ${f.get('job')}이고 연소득은 ${Number(f.get('income')).toLocaleString('ko-KR')}만원이에요. ` +
                `한 달에 ${f.get('saving')}만원 저축할 수 있고, ${goalText}.`);
        });
        $('input', node).focus();
    });

    $('#newChatBtn').addEventListener('click', async () => {
        if (state.busy) return;
        fetch(`/api/chat/${state.conversationId}`, {method: 'DELETE'}).catch(() => {});
        location.reload();
    });

    /* ---------- AI 상태 ---------- */
    async function checkAiStatus() {
        const badge = $('#aiStatus');
        const text = $('#aiStatusText');
        const setup = $('#setupCard');
        badge.classList.remove('is-ok', 'is-warn', 'is-off');
        try {
            const s = await fetch('/api/ai/status').then(r => r.json());
            const rag = s.rag?.ready ? ` · 안내문 ${s.rag.documents}건` : '';
            badge.title = `채팅: ${s.provider} ${s.model}\n임베딩: Ollama ${s.embeddingModel} (${s.ollamaConnected ? '연결됨' : '미연결'})\n안내문 검색: ${s.rag?.message ?? '-'}`;
            state.aiLabel = s.provider === 'Groq' || s.provider === 'Claude'
                ? 'AI가 안내문을 찾아 답변을 만드는 중이에요'
                : '로컬 AI가 답변을 만드는 중이에요 · CPU에서는 30초 이상 걸릴 수 있어요';
            if (s.connected && s.modelReady) {
                badge.classList.add(s.rag?.ready ? 'is-ok' : 'is-warn');
                text.textContent = `${s.provider} · ${s.model}${rag}`;
                if (setup) setup.hidden = true;
            } else if (s.connected) {
                badge.classList.add('is-warn');
                text.textContent = `모델 미설치 · ${s.model}`;
                showSetup(setup, `
                    <b>Ollama는 켜져 있지만 모델 <code>${esc(s.model)}</code>이(가) 없어요</b>
                    <ol><li>터미널에서 <code>ollama pull ${esc(s.model)}</code> 실행</li><li>받기가 끝나면 이 페이지를 새로고침</li></ol>`);
            } else {
                badge.classList.add('is-off');
                text.textContent = '로컬 AI 미연결';
                showSetup(setup, `
                    <b>로컬 AI(Ollama)에 연결되지 않았어요</b>
                    <ol>
                        <li>ollama.com에서 Ollama를 설치하고 실행</li>
                        <li>터미널에서 <code>ollama pull ${esc(s.model)}</code></li>
                        <li>이 페이지를 새로고침 (주소: <code>${esc(s.baseUrl)}</code>)</li>
                    </ol>`);
            }
        } catch {
            badge.classList.add('is-off');
            text.textContent = '서버 연결 안 됨';
        }
    }

    function showSetup(el, html) {
        if (!el) return;
        el.innerHTML = html;
        el.hidden = false;
    }

    UI.initDrawer();
    checkAiStatus();
    autosize();
})();
