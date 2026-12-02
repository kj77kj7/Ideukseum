/* 빠른 계산기 화면: 폼으로 입력 → /api/recommend */
(() => {
    'use strict';

    const {$, $$, esc, man} = UI;

    const EMPLOYMENT_FALLBACK = [
        {value: 'REGULAR', label: '정규직'},
        {value: 'CONTRACT', label: '계약직'},
        {value: 'FREELANCE', label: '프리랜서'},
        {value: 'JOB_SEEKER', label: '구직자'},
        {value: 'STUDENT', label: '학생'}
    ];

    const PRESETS = {
        rookie: {age: 26, annualIncome: 2800, employmentType: 'REGULAR', monthlySaving: 50, goalMonths: 60},
        seeker: {age: 24, annualIncome: 0, employmentType: 'JOB_SEEKER', monthlySaving: 10, goalMonths: 12},
        freelancer: {age: 31, annualIncome: 1400, employmentType: 'FREELANCE', monthlySaving: 30, goalMonths: 36}
    };

    const state = {
        employmentType: 'REGULAR',
        goalMonths: 36,
        result: null,
        typeFilter: 'all',
        sortKey: 'supportTotal'
    };

    /* ---------- form ---------- */
    function bindRange(rangeId, numId) {
        const range = $('#' + rangeId);
        const num = $('#' + numId);
        const paint = () => {
            const fill = (range.value - range.min) / (range.max - range.min) * 100;
            range.style.background = `linear-gradient(to right, var(--brand) ${fill}%, var(--line) ${fill}%)`;
        };
        range.addEventListener('input', () => { num.value = range.value; paint(); });
        num.addEventListener('input', () => { range.value = Math.min(num.value || 0, range.max); paint(); });
        paint();
        return {set: v => { num.value = v; range.value = Math.min(v, range.max); paint(); }};
    }

    const incomeCtl = bindRange('annualIncome', 'annualIncomeNum');
    const savingCtl = bindRange('monthlySaving', 'monthlySavingNum');

    $$('.stepper button').forEach(btn => btn.addEventListener('click', () => {
        const input = $('#age');
        input.value = Math.max(15, Math.min(70, Number(input.value || 0) + Number(btn.dataset.step)));
    }));

    function renderEmployment(types) {
        $('#employmentChips').innerHTML = types.map(t =>
            `<button type="button" class="chip${t.value === state.employmentType ? ' is-active' : ''}" role="radio" data-value="${t.value}">${esc(t.label)}</button>`
        ).join('');
    }

    function bindChips(containerId, key, cast = v => v) {
        $('#' + containerId).addEventListener('click', e => {
            const chip = e.target.closest('.chip');
            if (!chip) return;
            state[key] = cast(chip.dataset.value);
            syncChips(containerId, chip.dataset.value);
        });
    }

    function syncChips(containerId, value) {
        $$('#' + containerId + ' .chip').forEach(c => c.classList.toggle('is-active', c.dataset.value === String(value)));
    }

    bindChips('employmentChips', 'employmentType');
    bindChips('goalChips', 'goalMonths', Number);

    $('#presets').addEventListener('click', e => {
        const btn = e.target.closest('[data-preset]');
        if (!btn) return;
        const p = PRESETS[btn.dataset.preset];
        $('#age').value = p.age;
        incomeCtl.set(p.annualIncome);
        savingCtl.set(p.monthlySaving);
        state.employmentType = p.employmentType;
        state.goalMonths = p.goalMonths;
        syncChips('employmentChips', p.employmentType);
        syncChips('goalChips', p.goalMonths);
        UI.toast(`'${btn.textContent}' 예시 값을 채웠어요`);
    });

    function readProfile() {
        return {
            age: Number($('#age').value),
            annualIncome: Number($('#annualIncomeNum').value),
            employmentType: state.employmentType,
            monthlySaving: Number($('#monthlySavingNum').value),
            goalMonths: state.goalMonths
        };
    }

    function validate(p) {
        if (!p.age || p.age < 15 || p.age > 70) return '나이는 15~70세 사이로 입력해 주세요';
        if (p.annualIncome < 0 || p.annualIncome > 20000) return '연소득은 0~20,000만원 사이로 입력해 주세요';
        if (p.monthlySaving < 0 || p.monthlySaving > 1000) return '월 저축여력은 0~1,000만원 사이로 입력해 주세요';
        return null;
    }

    $('#profileForm').addEventListener('submit', async e => {
        e.preventDefault();
        const profile = readProfile();
        const errBox = $('#formError');
        const err = validate(profile);
        errBox.hidden = !err;
        if (err) { errBox.textContent = err; return; }

        const btn = $('#submitBtn');
        btn.disabled = true;
        btn.classList.add('is-loading');
        $('.btn__label', btn).textContent = '계산 중';
        try {
            const res = await fetch('/api/recommend', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify(profile)
            });
            const body = await res.json();
            if (!res.ok) throw new Error(body.message || '계산에 실패했어요');
            state.result = body;
            renderResults();
            $('#results').hidden = false;
            $('#results').scrollIntoView({behavior: 'smooth'});
        } catch (ex) {
            errBox.hidden = false;
            errBox.textContent = ex.message === 'Failed to fetch' ? '서버에 연결할 수 없어요. 스프링부트 서버가 켜져 있는지 확인해 주세요.' : ex.message;
        } finally {
            btn.disabled = false;
            btn.classList.remove('is-loading');
            $('.btn__label', btn).textContent = '다시 계산하기';
        }
    });

    /* ---------- results ---------- */
    function renderResults() {
        const r = state.result;
        const b = r.bundle;
        const eligible = r.evaluations.length;
        const usedRatio = b.monthlySavingBudget ? b.monthlyDepositUsed / b.monthlySavingBudget : 0;

        $('#summary').innerHTML = `
            <div>
                <div class="summary__label">추천 조합으로 받을 수 있는 정부 지원금</div>
                <div class="summary__big ${b.totalSupport > 0 ? 'pos' : ''}">${b.items.some(e => e.upTo) ? '최대 ' : ''}${man(b.totalSupport)}</div>
                <p class="summary__sub">공식 안내에 숫자로 적힌 기여금 · 매칭 · 수당 · 장려금만 더했어요. 은행 이자는 은행마다 달라 넣지 않았어요 (참고: 일반 적금 평균 연 ${r.marketRate.toFixed(2)}%).</p>
                <div class="stats">
                    <div class="stat"><div class="stat__k">검토한 제도</div><div class="stat__v">${r.reviewedCount}개</div></div>
                    <div class="stat"><div class="stat__k">자격 통과</div><div class="stat__v">${eligible}개</div></div>
                    <div class="stat">
                        <div class="stat__k">월 저축여력 사용</div>
                        <div class="stat__v">${man(b.monthlyDepositUsed)}</div>
                        <div class="meter"><i style="width:${Math.min(100, usedRatio * 100)}%"></i></div>
                    </div>
                </div>
            </div>
            <div class="bundle">
                <h3><span>추천 조합</span><span class="muted small">${esc(r.computedAt)} 기준</span></h3>
                ${UI.bundleList(b.items)}
            </div>`;

        renderTable();

        $('#excluded').hidden = !r.exclusions.length;
        $('#excludedTitle').textContent = `자격요건을 통과하지 못한 제도 ${r.exclusions.length}개`;
        $('#excludedList').innerHTML = UI.exclusionList(r.exclusions);
    }

    function renderTable() {
        const r = state.result;
        const picked = new Set(r.bundle.items.map(e => e.productId));
        const rows = r.evaluations.filter(e =>
            state.typeFilter === 'all' || e.typeLabel === state.typeFilter);
        $('#compareBody').innerHTML = UI.compareRows(UI.sortRows(rows, state.sortKey), picked);
    }

    UI.bindDetailClicks($('#results'), () => state.result);

    $('#typeTabs').addEventListener('click', e => {
        const tab = e.target.closest('.tab');
        if (!tab) return;
        state.typeFilter = tab.dataset.type;
        $$('#typeTabs .tab').forEach(t => t.classList.toggle('is-active', t === tab));
        renderTable();
    });

    $('#sortSelect').addEventListener('change', e => {
        state.sortKey = e.target.value;
        renderTable();
    });

    const STATUS_LABEL = { ok: '연결됨', fail: '연결 실패', manual: '직접 정리', off: '꺼짐' };

    /* ---------- init ---------- */
    async function init() {
        UI.initDrawer();
        renderEmployment(EMPLOYMENT_FALLBACK);
        const [meta, types] = await Promise.all([
            UI.loadSyncBadge(),
            fetch('/api/employment-types').then(r => r.json()).catch(() => null)
        ]);
        if (types) renderEmployment(types);
        $('#sourceBody').innerHTML = meta ? meta.sources.map(s => `
            <tr>
                <td><b>${esc(s.name)}</b></td>
                <td>${esc(s.org)}</td>
                <td><span class="badge">${esc(s.kind)}</span></td>
                <td>${esc(s.cycle)}</td>
                <td><span class="status status--${s.status}" title="${esc(s.detail || '')}">${STATUS_LABEL[s.status] || s.status}</span></td>
            </tr>`).join('') : '<tr><td colspan="5" class="muted">서버에 연결되면 수집 현황이 표시돼요</td></tr>';
    }

    init();
})();
