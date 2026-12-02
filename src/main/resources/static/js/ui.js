/* 계산기 · 챗봇 화면이 함께 쓰는 포맷터, 비교표, 상세 패널 */
window.UI = (() => {
    'use strict';

    const $ = (sel, root = document) => root.querySelector(sel);
    const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

    /* ---------- formatting ---------- */
    const won = n => `${Math.round(n).toLocaleString('ko-KR')}원`;
    const man = n => {
        const abs = Math.abs(n);
        if (abs < 10000) return won(n);
        const digits = abs >= 1_000_000 ? 0 : 1;
        return `${(n / 10000).toLocaleString('ko-KR', {maximumFractionDigits: digits})}만원`;
    };
    const signed = n => (n > 0 ? '+' : n < 0 ? '−' : '') + man(Math.abs(n));
    const months = m => m % 12 === 0 ? `${m / 12}년` : `${m}개월`;
    const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c]));
    const netClass = n => n > 0 ? 'pos' : n < 0 ? 'neg' : '';

    /** 정부 지원금 표시. 최대 금액이면 '최대'를 붙인다 */
    const amount = e => `${e.upTo ? '최대 ' : ''}${man(e.supportTotal)}`;

    function depositText(e) {
        if (e.monthlyDeposit) return `월 ${man(e.monthlyDeposit)} × ${months(e.termMonths)}`;
        return e.typeLabel === '현금지원' ? (e.termMonths > 1 ? `${months(e.termMonths)} 지급` : '연 1회 지급') : '납입액 자유';
    }

    function typeBadge(e) {
        return `<span class="badge ${e.typeLabel === '현금지원' ? 'badge--pos' : 'badge--brand'}">${esc(e.typeLabel)}</span>`;
    }

    /** 금액이 없는 제도(금리 · 소득공제형)는 금액 대신 혜택 문장을 보여 준다 */
    function amountCell(e) {
        if (e.supportTotal > 0) {
            return `<span class="net pos">${amount(e)}</span><span class="amt-sub">${esc(e.supportDetail)}</span>`;
        }
        return `<span class="amt-sub">${(e.otherBenefits || []).map(esc).join('<br>')}</span>`;
    }

    /* ---------- 비교표 ---------- */
    function sortRows(rows, key) {
        return [...rows].sort((a, b) => key === 'principal' ? a[key] - b[key] : b[key] - a[key]);
    }

    /** 전체 열 비교표 (계산기 화면) */
    function compareRows(rows, picked) {
        return rows.map(e => `
            <tr data-id="${e.productId}" class="${picked.has(e.productId) ? 'is-picked' : ''}">
                <td>
                    <div class="p-name">${esc(e.name)} ${typeBadge(e)} ${picked.has(e.productId) ? '<span class="badge badge--warn">추천</span>' : ''}</div>
                    <div class="p-meta">${esc(e.provider)} · ${esc(e.summary)}</div>
                </td>
                <td class="num" data-label="납입 · 기간">${depositText(e)}</td>
                <td class="num" data-label="본인 납입 원금">${e.principal ? man(e.principal) : '—'}</td>
                <td class="num" data-label="정부 지원금">${amountCell(e)}</td>
                <td data-label="그 밖의 혜택">${e.supportTotal > 0 && e.otherBenefits?.length
                    ? `<span class="muted small">${e.otherBenefits.map(esc).join('<br>')}</span>` : '<span class="muted">—</span>'}</td>
            </tr>`).join('');
    }

    /** 좁은 패널용 비교 목록 (챗봇 화면) */
    function compactRows(rows, picked) {
        return rows.map(e => `
            <li class="mini-row ${picked.has(e.productId) ? 'is-picked' : ''}" data-id="${e.productId}" tabindex="0">
                <div class="mini-row__main">
                    <div class="p-name">${esc(e.name)} ${typeBadge(e)}</div>
                    <div class="p-meta">${depositText(e)}${e.supportTotal > 0 ? ' · ' + esc(e.supportDetail) : ''}</div>
                </div>
                <span class="net ${e.supportTotal > 0 ? 'pos' : ''}">${e.supportTotal > 0 ? amount(e) : '금리 혜택'}</span>
            </li>`).join('');
    }

    function bundleList(items) {
        if (!items.length) {
            return `<div class="empty">지금 조건에서 정부 지원금을 받을 수 있는 제도를 찾지 못했어요.<br>저축여력이나 소득을 바꿔 보세요.</div>`;
        }
        return `<ul class="bundle__list">${items.map((e, i) => `
            <li class="bundle__item" data-id="${e.productId}" data-bundle="1" tabindex="0">
                <span class="bundle__rank">${i + 1}</span>
                <div>
                    <div class="bundle__name">${esc(e.name)}</div>
                    <div class="bundle__meta">${esc(e.typeLabel)} · ${e.monthlyDeposit ? `월 ${man(e.monthlyDeposit)} × ${months(e.termMonths)}` : `납입 없음 · ${depositText(e)}`}</div>
                </div>
                <span class="bundle__amt">${amount(e)}</span>
            </li>`).join('')}</ul>`;
    }

    function exclusionList(list) {
        return list.map(x => `<li><b>${esc(x.name)}</b><span class="muted">${x.reasons.map(esc).join(' · ')}</span></li>`).join('');
    }

    /* ---------- 상세 패널 ---------- */
    /** @param profile 이 결과를 계산한 조건 (AI 설명 요청에 같이 보낸다) */
    function openDrawer(e, inBundle, profile) {
        const isCash = e.typeLabel === '현금지원';
        const hasAmount = e.supportTotal > 0;

        const kvRows = isCash
            ? [['지급 방식', esc(e.supportDetail)], ['정부 지원금 합계', amount(e)]]
            : hasAmount
                ? [['월 납입액', won(e.monthlyDeposit)], ['가입 기간', months(e.termMonths)],
                   ['본인 납입 원금', won(e.principal)], ['정부 지원금', esc(e.supportDetail)],
                   ['정부 지원금 합계', won(e.supportTotal)], ['원금 + 정부 지원금', `${won(e.principal + e.supportTotal)} (은행 이자 별도)`]]
                : [];

        $('#drawerBody').innerHTML = `
            <div class="d-head">
                ${typeBadge(e)}
                ${inBundle ? '<span class="badge badge--warn">추천 조합 기준 금액</span>' : ''}
                <h2 id="drawerTitle">${esc(e.name)}</h2>
                <p class="muted">${esc(e.provider)} · ${esc(e.summary)}</p>
            </div>

            <div class="d-hero">
                <div class="summary__label">정부 지원금 <span class="hint">공식 안내 기준</span></div>
                <div class="summary__big ${hasAmount ? 'pos' : ''}">${hasAmount ? amount(e) : '금리 · 소득공제 혜택'}</div>
                <p class="muted small">${hasAmount
                    ? '공식 안내에 숫자로 적힌 기여금 · 매칭 · 수당만 더한 금액이에요. 은행 이자는 은행마다 달라 넣지 않았어요.'
                    : '공시된 정부 지원금이 없어 금액 대신 공식 안내의 혜택을 보여 드려요.'}</p>
            </div>

            ${!profile || !hasAmount ? '' : `
            <div class="d-sec ai-box">
                <div class="ai-box__head">
                    <h3>AI 쉬운 설명</h3>
                    <button type="button" class="btn-mini" id="aiExplainBtn">설명 듣기</button>
                </div>
                <p class="ai-box__text muted small" id="aiExplainText">버튼을 누르면 이 계산 결과를 AI가 쉬운 말로 풀어 드려요.</p>
            </div>`}

            ${kvRows.length ? `
            <div class="d-sec">
                <h3>계산 근거</h3>
                <table class="kv">${kvRows.map(([k, v]) => `<tr><td class="muted">${k}</td><td>${v}</td></tr>`).join('')}</table>
                ${e.notes.length ? `<ul class="notes" style="margin-top:12px">${e.notes.map(n => `<li>${esc(n)}</li>`).join('')}</ul>` : ''}
            </div>` : ''}

            ${e.otherBenefits?.length ? `
            <div class="d-sec">
                <h3>${hasAmount ? '금액에 넣지 않은 혜택' : '혜택'}</h3>
                <ul class="notes">${e.otherBenefits.map(n => `<li>${esc(n)}</li>`).join('')}</ul>
            </div>` : ''}

            <div class="d-sec">
                <div class="ai-box__head">
                    <h3 id="checklistTitle">신청 전에 직접 확인할 조건</h3>
                    <button type="button" class="btn-mini" id="aiChecklistBtn">AI로 준비할 것 정리</button>
                </div>
                <ul class="checklist" id="checklist">${(e.checkItems || []).map(c => `<li>${esc(c)}</li>`).join('')}</ul>
            </div>

            <p class="muted small" id="officialLine">출처 · ${esc(e.source)}</p>`;

        $('#aiExplainBtn')?.addEventListener('click', ev => streamExplain(ev.currentTarget, e, inBundle, profile));
        // 공공 API에서 받은 공식 안내가 있으면 원문 링크를 붙인다
        fetch(`/api/official/${encodeURIComponent(e.productId)}`).then(r => r.ok ? r.json() : null).then(o => {
            const line = $('#officialLine');
            if (!o || !line) return;
            line.innerHTML += ` · <a href="${esc(o.url)}" target="_blank" rel="noopener">공식 안내 보기</a> (${esc(o.updatedAt)})`;
        }).catch(() => {});
        $('#aiChecklistBtn')?.addEventListener('click', ev => loadChecklist(ev.currentTarget, e.productId));

        $('#drawer').classList.add('is-open');
        $('#drawer').setAttribute('aria-hidden', 'false');
        $('.drawer__panel').scrollTop = 0;
    }

    /** 수업 9/16 화면처럼 Flux<String> 응답을 읽는 대로 이어 붙인다 */
    async function streamExplain(btn, e, inBundle, profile) {
        const box = $('#aiExplainText');
        btn.disabled = true;
        btn.textContent = '설명 중…';
        box.classList.remove('muted');
        box.textContent = '';
        try {
            const formData = new URLSearchParams({...profile, productId: e.productId, bundle: inBundle});
            const response = await fetch('/ai/explain-stream', {method: 'POST', body: formData});
            if (!response.ok) throw new Error();
            const reader = response.body.getReader();
            const decoder = new TextDecoder('utf-8');
            for (;;) {
                const {value, done} = await reader.read();
                if (done) break;
                box.textContent += decoder.decode(value, {stream: true});
            }
        } catch {
            box.textContent = 'AI 설명을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.';
        } finally {
            btn.disabled = false;
            btn.textContent = '다시 듣기';
        }
    }

    /** 수업 9/30 ListOutputConverter 결과(List<String>)를 체크리스트로 보여 준다 */
    async function loadChecklist(btn, productId) {
        btn.disabled = true;
        btn.textContent = '정리 중…';
        try {
            const response = await fetch('/ai/checklist', {method: 'POST', body: new URLSearchParams({productId})});
            if (!response.ok) throw new Error();
            const items = await response.json();
            if (items.length) {
                $('#checklist').innerHTML = items.map(c => `<li>${esc(c)}</li>`).join('');
                $('#checklistTitle').textContent = '신청 전에 준비할 것 (AI가 안내문을 보고 정리)';
            }
            btn.remove();
        } catch {
            btn.disabled = false;
            btn.textContent = '다시 시도';
        }
    }

    function closeDrawer() {
        $('#drawer').classList.remove('is-open');
        $('#drawer').setAttribute('aria-hidden', 'true');
    }

    /** 결과 안의 행 · 추천 항목을 누르면 상세 패널을 연다 */
    function bindDetailClicks(root, getResult) {
        const open = target => {
            const el = target.closest('[data-id]');
            if (!el || !root.contains(el)) return;
            const r = getResult();
            const list = el.dataset.bundle ? r.bundle.items : r.evaluations;
            const ev = list.find(x => x.productId === el.dataset.id);
            if (ev) openDrawer(ev, !!el.dataset.bundle, r.profile);
        };
        root.addEventListener('click', e => open(e.target));
        root.addEventListener('keydown', e => { if (e.key === 'Enter') open(e.target); });
    }

    function initDrawer() {
        $$('[data-close]').forEach(el => el.addEventListener('click', closeDrawer));
        document.addEventListener('keydown', e => { if (e.key === 'Escape') closeDrawer(); });
    }

    /* ---------- misc ---------- */
    let toastTimer;
    function toast(msg) {
        const t = $('#toast');
        if (!t) return;
        t.textContent = msg;
        t.classList.add('is-show');
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => t.classList.remove('is-show'), 2200);
    }

    async function loadSyncBadge() {
        try {
            const meta = await fetch('/api/meta').then(r => r.json());
            $('#syncBadge')?.classList.add('is-ok');
            const txt = $('#syncText');
            if (txt) txt.textContent = `데이터 갱신 ${meta.lastSync}`;
            return meta;
        } catch {
            const txt = $('#syncText');
            if (txt) txt.textContent = '서버 연결 안 됨';
            return null;
        }
    }

    return {
        $, $$,
        won, man, signed, months, esc, netClass, amount,
        sortRows, compareRows, compactRows, bundleList, exclusionList,
        openDrawer, closeDrawer, bindDetailClicks, initDrawer, toast, loadSyncBadge
    };
})();
