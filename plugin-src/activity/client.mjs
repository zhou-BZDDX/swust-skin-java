const STATUS_LABELS = { DRAFT: '草稿', OPEN: '开放报名', CLOSED: '已结束' };
const STATUS_CLASS = { DRAFT: '', OPEN: 'is-open', CLOSED: 'is-closed' };
const VERIFY_LABELS = { PENDING: '待核验', PASSED: '已通过', REJECTED: '未通过' };
const VERIFY_CLASS = { PENDING: 'is-pending', PASSED: 'is-passed', REJECTED: 'is-rejected' };
const SOURCE_LABELS = { SELF: '自助报名', MANUAL: '管理员添加', SERVER: '服务器同步' };
const ELIGIBILITY_LABELS = {
  ELIGIBLE: '可生成证明',
  SENIOR: '大四',
  GRADUATED: '已毕业',
  INVALID: '学号无效',
  NONE: '未填写',
};
const NON_STUDENT_CLASS = '非本校/已毕业';

const STYLE = `
.acv-tabs { display: inline-flex; gap: 6px; padding: 4px; border-radius: 999px; background: var(--paper); border: 1px solid var(--line); }
.acv-tabs .chip { border: 0; background: transparent; }
.acv-tabs .chip.is-active { background: var(--navy); color: #fff; }
.acv-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 20px; }
.acv-toolbar-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.acv-toolbar .search-box { min-width: 220px; max-width: 320px; }
.acv-toolbar .search-box input { min-width: 0; }
.acv-toolbar .select-box select { min-width: 108px; }
.acv-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 14px; }
.acv-card { display: flex; flex-direction: column; gap: 10px; padding: 20px; border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.88); }
.acv-card-top { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.acv-card h3 { font-family: var(--font-display); font-size: 21px; color: var(--navy); line-height: 1.35; }
.acv-card p { font-size: 12px; color: var(--muted); line-height: 1.75; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.acv-card-meta { display: flex; flex-direction: column; gap: 4px; font-size: 11px; color: var(--muted); }
.acv-card-meta span { display: flex; align-items: center; gap: 6px; }
.acv-card-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: auto; padding-top: 6px; }
.acv-badge { display: inline-flex; align-items: center; gap: 5px; padding: 2px 9px; border-radius: 999px; border: 1px solid var(--line); background: #fff; color: var(--muted); font-size: 10px; white-space: nowrap; }
.acv-badge.is-open { color: var(--success); border-color: rgba(60,122,91,.3); background: rgba(60,122,91,.08); }
.acv-badge.is-closed { color: var(--muted); }
.acv-badge.is-pending { color: #a1752c; border-color: rgba(207,170,85,.4); background: rgba(232,201,122,.14); }
.acv-badge.is-passed { color: var(--success); border-color: rgba(60,122,91,.3); background: rgba(60,122,91,.08); }
.acv-badge.is-rejected { color: var(--danger); border-color: rgba(180,75,75,.3); background: rgba(180,75,75,.08); }
.acv-panel { padding: 20px; border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.82); }
.acv-panel + .acv-panel { margin-top: 16px; }
.acv-panel-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; flex-wrap: wrap; margin-bottom: 16px; }
.acv-panel-head h2 { font-family: var(--font-display); font-size: 22px; color: var(--navy); }
.acv-panel-head p { font-size: 11.5px; color: var(--muted); margin-top: 3px; }
.acv-panel-head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.acv-form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.acv-form-grid.acv-form-grid-three { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.acv-time-pair { display: flex; gap: 8px; align-items: center; }
.acv-time-pair .acv-date-wrap { position: relative; flex: 1.25; min-width: 0; }
.acv-date-wrap input[type="text"] { width: 100%; padding-right: 34px; }
.acv-date-pick { position: absolute; right: 4px; top: 50%; transform: translateY(-50%); width: 28px; height: 28px; padding: 0; display: inline-flex; align-items: center; justify-content: center; border: 0; border-radius: 7px; background: transparent; color: var(--muted); cursor: pointer; }
.acv-date-pick:hover { background: var(--paper); color: var(--navy); }
.acv-date-wrap input.acv-date-native { position: absolute; right: 0; bottom: 0; width: 1px; height: 1px; padding: 0; border: 0; opacity: 0; pointer-events: none; }
.acv-time-pair input[type="time"] { flex: 0.75; min-width: 0; }
.acv-profile-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.acv-profile-item { display: flex; flex-direction: column; gap: 3px; min-width: 0; padding: 10px 12px; border: 1px solid var(--line); border-radius: 9px; background: #fff; }
.acv-profile-item span { font-size: 10px; font-weight: 700; letter-spacing: .06em; color: var(--muted); }
.acv-profile-item strong { font-size: 13px; font-weight: 600; color: var(--navy); overflow-wrap: anywhere; }
.acv-playtime { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 12px; }
.acv-playtime .acv-profile-item { background: var(--paper); }
.acv-playtime strong { font-family: var(--font-display); font-size: 20px; }
.acv-field { display: flex; flex-direction: column; gap: 5px; min-width: 0; }
.acv-field span { font-size: 10.5px; font-weight: 700; color: var(--muted); }
.acv-field input, .acv-field textarea, .acv-field select { width: 100%; border: 1px solid var(--line); border-radius: 9px; background: #fff; padding: 9px 11px; font-size: 12.5px; color: var(--text); }
.acv-field textarea { min-height: 92px; resize: vertical; }
.acv-field input:disabled { background: var(--paper); color: var(--muted); }
.acv-field.is-wide { grid-column: 1 / -1; }
.acv-switch { display: inline-flex; align-items: center; gap: 8px; font-size: 12.5px; color: var(--navy); font-weight: 600; }
.acv-switch input { width: 16px; height: 16px; }
.btn[hidden] { display: none !important; }
.acv-identity-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-top: 14px; }
.acv-identity-footer .acv-elig { flex: 1; min-width: 260px; margin-top: 0; }
.acv-elig { margin-top: 12px; padding: 10px 12px; border-radius: 10px; border: 1px dashed var(--line-strong); background: var(--paper); font-size: 11.5px; color: var(--muted); }
.acv-elig.is-warn { border-color: rgba(180,75,75,.3); background: rgba(180,75,75,.06); color: var(--danger); }
.acv-elig.is-ok { border-color: rgba(60,122,91,.3); background: rgba(60,122,91,.06); color: var(--success); }
.acv-table-wrap { overflow: auto; border-radius: 12px; border: 1px solid var(--line); }
.acv-table { width: 100%; border-collapse: collapse; font-size: 12px; min-width: 720px; }
.acv-table th { text-align: left; padding: 10px 12px; background: var(--paper); color: var(--muted); font-size: 10px; letter-spacing: .08em; text-transform: uppercase; white-space: nowrap; }
.acv-table td { padding: 10px 12px; border-top: 1px solid var(--line); vertical-align: middle; }
.acv-table tr:hover td { background: rgba(156,195,230,.07); }
.acv-table code { font-family: var(--font-mono); font-size: 11px; }
.acv-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.8); overflow: hidden; margin-bottom: 16px; }
.acv-stat { padding: 14px 16px; border-right: 1px solid var(--line); display: flex; flex-direction: column; gap: 2px; }
.acv-stat:last-child { border-right: 0; }
.acv-stat span { font-size: 10px; letter-spacing: .1em; text-transform: uppercase; color: var(--muted); }
.acv-stat strong { font-family: var(--font-display); font-size: 22px; color: var(--navy); }
.acv-pager { display: flex; align-items: center; justify-content: center; gap: 12px; margin-top: 18px; font-size: 12px; color: var(--muted); }
.acv-empty { padding: 56px 24px; text-align: center; border-radius: var(--radius); border: 1px dashed var(--line-strong); background: rgba(255,255,255,.6); color: var(--muted); }
.acv-empty h3 { font-family: var(--font-display); font-size: 22px; color: var(--navy); margin-bottom: 8px; }
.acv-empty p { font-size: 12.5px; max-width: 520px; margin: 0 auto 16px; line-height: 1.8; }
.acv-subtabs { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 18px; }
.acv-modal-content { display: flex; flex-direction: column; gap: 16px; }
.acv-modal-subtitle { margin: 0; font-size: 11.5px; line-height: 1.7; color: var(--muted); }
.acv-panel-actions { display: flex; justify-content: flex-end; gap: 8px; flex-wrap: wrap; }
.acv-detail-meta { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 16px; font-size: 11.5px; color: var(--muted); }
.acv-detail-meta strong { color: var(--navy); font-weight: 600; }
.acv-detail-desc { font-size: 12.5px; line-height: 1.9; color: var(--text); white-space: pre-wrap; }
.acv-check-row { display: flex; align-items: center; gap: 8px; padding: 8px 10px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 12px; }
.acv-check-row.is-wide { grid-column: 1 / -1; }
.acv-check-row input { width: 15px; height: 15px; }
.acv-server-picker { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; max-height: 220px; overflow: auto; padding: 8px; border: 1px solid var(--line); border-radius: 9px; background: var(--paper); }
.acv-server-picker input[type="checkbox"] { width: 15px; height: 15px; padding: 0; border: 0; border-radius: 3px; background: transparent; accent-color: var(--navy); }
.acv-server-picker .acv-check-row { background: #fff; }
.acv-server-picker .acv-check-row > span { font-size: 12px; font-weight: 400; color: var(--text); }
.acv-server-picker .acv-check-row .acv-note { font-size: 10.5px; font-weight: 400; color: var(--muted); }
.acv-server-picker .acv-note { display: inline; }
.acv-activity-picker { display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 8px; max-height: 260px; overflow: auto; }
.acv-preview-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.acv-note { font-size: 11px; color: var(--muted); line-height: 1.75; }
.acv-note code { font-family: var(--font-mono); font-size: 10px; }
.acv-row-actions { display: flex; gap: 6px; flex-wrap: wrap; }
.acv-row-actions .btn { height: 28px; padding: 0 10px; font-size: 11px; }
.acv-inline-input { width: 100%; min-width: 90px; border: 1px solid var(--line); border-radius: 7px; padding: 6px 8px; font-size: 12px; background: #fff; }
.acv-picker-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; min-height: 40px; padding: 5px 10px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 12.5px; color: var(--muted); }
.acv-picker-row > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.acv-bind-results { height: 360px; overflow: auto; border: 1px solid var(--line); border-radius: 10px; background: #fff; }
.acv-bind-results.is-loading { opacity: .55; pointer-events: none; }
.acv-bind-results .acv-table { min-width: 0; }
.acv-bind-results .acv-table thead th { position: sticky; top: 0; z-index: 1; }
.acv-bind-footer { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 10px; font-size: 11px; color: var(--muted); }
.acv-bind-empty { min-height: 100%; display: flex; align-items: center; justify-content: center; padding: 24px; color: var(--muted); font-size: 12px; }
.acv-file-picker { display: flex; align-items: center; gap: 10px; min-height: 40px; padding: 4px 6px; border: 1px solid var(--line); border-radius: 9px; background: #fff; cursor: pointer; }
.acv-file-picker:hover { border-color: var(--line-strong); }
.acv-file-name { flex: 1; min-width: 0; font-size: 12.5px; color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.acv-paragraphs { display: flex; flex-direction: column; gap: 10px; }
.acv-paragraphs textarea { min-height: 58px; font-size: 12.5px; line-height: 1.6; }
.acv-template { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; padding: 12px 14px; border-radius: 10px; border: 1px solid var(--line); background: var(--paper); font-size: 12px; color: var(--muted); }
.acv-template strong { color: var(--navy); }
.acv-template-preview { margin-top: 12px; max-height: 440px; overflow: auto; padding: 18px; border: 1px solid var(--line); border-radius: 12px; background: #eef1f4; }
.acv-template-preview .doc-preview { max-width: 760px; margin: 0 auto; padding: 38px 48px; background: #fff; border: 1px solid var(--line); box-shadow: 0 10px 30px rgba(11,42,68,.09); font-family: "SimSun","Songti SC",serif; font-size: 13px; line-height: 1.95; color: #111; }
.acv-template-preview .doc-preview p { margin: 0 0 8px; text-indent: 2em; }
.acv-template-preview .doc-preview p.align-center { text-align: center; text-indent: 0; }
.acv-template-preview .doc-preview p.align-right { text-align: right; text-indent: 0; }
.acv-template-preview .doc-preview p.align-justify { text-align: justify; }
.acv-template-preview .doc-preview p.is-empty { text-indent: 0; line-height: 1.2; }
.acv-template-preview .doc-table { width: 100%; margin-top: 16px; border-collapse: collapse; font-family: "SimSun","Songti SC",serif; font-size: 12px; line-height: 1.6; }
.acv-template-preview .doc-table td { border: 1px solid #333; padding: 7px 8px; text-align: center; vertical-align: middle; word-break: break-all; }
.acv-template-preview .preview-empty { margin: 24px 0; text-align: center; color: var(--muted); }
@media (max-width: 720px) { .acv-template-preview { padding: 10px; } .acv-template-preview .doc-preview { padding: 24px 18px; } }
@media (max-width: 860px) {
  .acv-form-grid, .acv-preview-grid, .acv-detail-meta { grid-template-columns: 1fr; }
  .acv-profile-grid, .acv-playtime { grid-template-columns: 1fr; }
  .acv-server-picker { grid-template-columns: 1fr; }
  .acv-stats { grid-template-columns: repeat(2, 1fr); }
  .acv-stat:nth-child(2) { border-right: 0; }
  .acv-stat:nth-child(-n+2) { border-bottom: 1px solid var(--line); }
  .acv-toolbar .search-box { width: 100%; max-width: none; }
}
`;

export async function mount(root, ctx) {
  const { api, user, toast, confirm, escapeHtml: esc, formatDate, navigate, ui } = ctx;
  const isAdmin = Boolean(user?.isAdmin);
  const base = '/plugins/activity';

  let disposed = false;
  let tab = ctx.query?.tab === 'admin' && isAdmin ? 'admin' : ctx.query?.tab === 'mine' && user ? 'mine' : 'square';
  let searchTimer = null;

  const square = { keyword: '', status: '', items: [] };
  const mine = { data: null, stamped: { items: [] }, serverPlaytime: null, continueSelected: false, sub: 'identity' };
  const adminSub = ['activities', 'verify', 'proof', 'identities', 'notifications'].includes(ctx.query?.sub)
    ? ctx.query.sub
    : 'activities';
  const admin = {
    sub: adminSub,
    activities: { keyword: '', status: '', page: 1, size: 20, data: null },
    verify: { activityId: '', keyword: '', verify: '', page: 1, data: null, selected: new Set(), options: [] },
    proof: { sub: 'generate', settings: null, templatePreview: '', exports: null, fixed: [], fixedGroups: [], stamped: [], selected: new Set(), mode: 'any', preview: null, activities: [] },
    identities: { keyword: '', eligibility: '', page: 1, data: null },
    notifications: { data: null, sub: '' },
  };

  injectStyle();
  root.innerHTML = `
    <section class="plugin-shell acv">
      <header class="plugin-head">
        <div>
          <p class="eyebrow">PLUGIN · ACTIVITY</p>
          <h1>社团活动</h1>
        </div>
        <div class="plugin-head-actions">
          <div class="acv-tabs" role="tablist">
            <button class="chip is-active" data-tab="square" role="tab">活动广场</button>
            ${user ? '<button class="chip" data-tab="mine" role="tab">我的活动</button>' : ''}
            ${isAdmin ? '<button class="chip" data-tab="admin" role="tab">活动管理</button>' : ''}
          </div>
        </div>
      </header>
      <div data-view></div>
    </section>
  `;
  const view = root.querySelector('[data-view]');

  function injectStyle() {
    let style = document.getElementById('acv-style');
    if (!style) {
      style = document.createElement('style');
      style.id = 'acv-style';
      document.head.append(style);
    }
    style.textContent = STYLE;
  }

  function timeText(value) {
    if (!value) return '待定';
    const match = String(value).match(/^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::\d{2})?)?$/);
    if (!match) return formatDate(value, { time: true });
    const [, year, month, day, hour = '00', minute = '00'] = match;
    return `${Number(year)}.${month}.${day} ${hour}:${minute}`;
  }

  function todayLabel() {
    const now = new Date();
    return `${now.getFullYear()}年${now.getMonth() + 1}月${now.getDate()}日`;
  }

  function displayDate(value) {
    return value ? String(value).replaceAll('-', '/') : '';
  }

  /** 手动日期输入只保留数字，并按 4 位年 / 2 位月 / 2 位日自动补斜杠。 */
  function formatDateDigits(raw) {
    const digits = String(raw || '').replace(/\D/g, '').slice(0, 8);
    if (digits.length <= 4) return digits;
    if (digits.length <= 6) return `${digits.slice(0, 4)}/${digits.slice(4)}`;
    return `${digits.slice(0, 4)}/${digits.slice(4, 6)}/${digits.slice(6)}`;
  }

  /** 解析日期输入文本，返回 YYYY-MM-DD；空值返回空字符串。 */
  function parseDateText(raw) {
    const text = String(raw || '').trim();
    if (!text) return { value: '', error: null };
    const match = text.match(/^(\d+)\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})\s*日?$/);
    if (!match) return { value: '', error: 'format' };
    const [, yearText, monthText, dayText] = match;
    if (yearText.length !== 4) return { value: '', error: 'year' };
    const year = Number(yearText);
    const month = Number(monthText);
    const day = Number(dayText);
    if (month < 1 || month > 12 || day < 1) return { value: '', error: 'format' };
    const probe = new Date(0);
    probe.setUTCHours(0, 0, 0, 0);
    probe.setUTCFullYear(year, month - 1, day);
    if (
      probe.getUTCFullYear() !== year ||
      probe.getUTCMonth() !== month - 1 ||
      probe.getUTCDate() !== day
    ) {
      return { value: '', error: 'format' };
    }
    return {
      value: `${yearText}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`,
      error: null,
    };
  }

  function statusBadge(status) {
    return `<span class="acv-badge ${STATUS_CLASS[status] || ''}">${esc(STATUS_LABELS[status] || status)}</span>`;
  }

  function verifyBadge(verify) {
    return `<span class="acv-badge ${VERIFY_CLASS[verify] || ''}">${esc(VERIFY_LABELS[verify] || verify)}</span>`;
  }

  function minutesText(minutes) {
    const value = Math.max(0, Number(minutes) || 0);
    const hours = Math.floor(value / 60);
    const rest = value % 60;
    if (hours <= 0) return `${rest} 分钟`;
    return rest ? `${hours} 小时 ${rest} 分钟` : `${hours} 小时`;
  }

  function millisText(millis) {
    return minutesText(Math.floor(Math.max(0, Number(millis) || 0) / 60000));
  }

  function profileItem(label, value) {
    return `<div class="acv-profile-item"><span>${esc(label)}</span><strong>${value ? esc(value) : '—'}</strong></div>`;
  }

  function eligibilityOf(studentNo, graduationYear) {
    const value = String(studentNo || '').trim();
    if (!value) return { status: 'NONE', label: '未填写学号', allowed: false, grade: 0, enrollmentYear: 0, graduationYear: 0 };
    if (!/^51\d{8}$/.test(value)) {
      return { status: 'INVALID', label: '学号格式无效', allowed: false, grade: 0, enrollmentYear: 0, graduationYear: 0 };
    }
    const enrollmentYear = Number(value.slice(2, 6));
    const now = new Date();
    const academic = now.getMonth() + 1 >= 9 ? now.getFullYear() : now.getFullYear() - 1;
    let grad = Number(graduationYear) || 0;
    if (grad < enrollmentYear || grad > enrollmentYear + 10) grad = enrollmentYear + 4;
    const grade = academic - enrollmentYear + 1;
    if (enrollmentYear < 2000 || grade < 1) {
      return { status: 'INVALID', label: '学号年份无效', allowed: false, grade: 0, enrollmentYear, graduationYear: grad };
    }
    const cutoff = new Date(grad, 7, 31, 23, 59, 59);
    if (now > cutoff) {
      return { status: 'GRADUATED', label: '已毕业', allowed: false, grade, enrollmentYear, graduationYear: grad };
    }
    if (grade >= 4) {
      return { status: 'SENIOR', label: '大四', allowed: false, grade, enrollmentYear, graduationYear: grad };
    }
    return {
      status: 'ELIGIBLE',
      label: grade === 1 ? '大一' : grade === 2 ? '大二' : '大三',
      allowed: true,
      grade,
      enrollmentYear,
      graduationYear: grad,
    };
  }

  function identityHint(proofOptIn, eligibility, continueSelected) {
    const expired = eligibility.status === 'SENIOR' || eligibility.status === 'GRADUATED';
    if (expired) {
      if (continueSelected) return '已选择继续参与活动证明，保存后仍会进入证明名单。';
      return `已过默认参与时间段（${eligibility.label}），默认不生成活动证明；可点击「继续参与」手动加入。`;
    }
    if (!proofOptIn) return '当前未参与活动证明，不会进入证明名单。';
    const endYear = eligibility.graduationYear ? eligibility.graduationYear - 1 : 0;
    return endYear
      ? `默认参与活动证明，预计于 ${endYear} 年 8 月 31 日后不再默认参与。`
      : '默认参与活动证明，填写学号后显示停止参与时间。';
  }

  function isNonStudent(identity) {
    return Boolean(identity?.nonStudent || String(identity?.className || '').trim() === NON_STUDENT_CLASS);
  }

  function identityIncomplete(identity) {
    if (!identity || isNonStudent(identity)) return false;
    return (
      !identity.realName ||
      !/^51\d{8}$/.test(String(identity.studentNo || '')) ||
      !identity.className
    );
  }

  function openProfilePage() {
    if (navigate) navigate('/profile');
    else location.hash = '#/profile';
  }

  function identityReminderKey() {
    return `activity.identityReminderDismissed.v1:${user?.id || user?.username || 'anonymous'}`;
  }

  function identityReminderDismissed() {
    try {
      return localStorage.getItem(identityReminderKey()) === '1';
    } catch {
      return false;
    }
  }

  function rememberIdentityReminderDismissed() {
    try {
      localStorage.setItem(identityReminderKey(), '1');
    } catch {
      // 忽略隐私模式下的存储错误
    }
  }

  function openIdentityReminderModal() {
    return new Promise((resolve) => {
      let settled = false;
      const settle = (value) => {
        if (settled) return;
        settled = true;
        resolve(value);
      };
      const dialog = openModal({
        title: '个人资料尚未填写完整',
        subtitle: '报名前提醒',
        body: `
          <p class="acv-note" style="font-size:12.5px;line-height:1.9;color:var(--text)">请先补全姓名、学号与班级，活动证明会读取个人资料信息。</p>
          <label class="acv-check-row" style="cursor:pointer">
            <input type="checkbox" data-dismiss-identity-reminder />
            <span>我已知悉，不再提醒</span>
          </label>`,
        onClose: () => settle('cancel'),
        actions: [
          {
            label: '跳转填写',
            className: 'btn-ghost',
            onClick: (close) => {
              settle('profile');
              close();
              openProfilePage();
            },
          },
          {
            label: '确认',
            className: 'btn-primary',
            onClick: (close) => {
              if (dialog.overlay.querySelector('[data-dismiss-identity-reminder]')?.checked) {
                rememberIdentityReminderDismissed();
              }
              settle('confirm');
              close();
            },
          },
        ],
      });
    });
  }

  async function checkIdentityBeforeSignup() {
    let identity;
    try {
      const data = await api.get(`${base}/me`);
      identity = data.identity || {};
    } catch {
      // 身份信息读取失败时不阻断报名，由报名接口继续校验活动状态。
      return true;
    }
    if (!identityIncomplete(identity) || identityReminderDismissed()) return true;
    const choice = await openIdentityReminderModal();
    return choice === 'confirm';
  }

  function requireLogin() {
    toast('请先登录后再报名活动', 'info');
    if (navigate) navigate('/login?next=' + encodeURIComponent('/plugin/activity'));
  }

  function openModal({ title, subtitle = '', body, wide = false, actions = [], onClose }) {
    const content = document.createElement('div');
    content.className = 'acv-modal-content';
    content.innerHTML = `${subtitle ? `<p class="acv-modal-subtitle">${esc(subtitle)}</p>` : ''}${body}`;
    const modal = ui.openModal({
      title,
      content,
      size: wide ? 'lg' : 'md',
      onClose,
      actions: actions.map((action) => ({
        label: action.label,
        className: action.className || 'btn-primary',
        onClick: ({ close }) => {
          action.onClick?.(close);
          return false;
        },
      })),
    });
    return { overlay: modal.overlay, close: modal.close };
  }

  /** 发送活动通知前询问操作人：发送 / 不发送 / 取消操作。 */
  function askNotify(title, message) {
    return new Promise((resolve) => {
      let result = 'cancel';
      openModal({
        title,
        body: `<p class="acv-note" style="font-size:12.5px;line-height:1.9;margin:0;color:var(--text)">${esc(message)}</p>`,
        actions: [
          {
            label: '取消操作',
            className: 'btn-ghost',
            onClick: (close) => {
              result = 'cancel';
              close();
            },
          },
          {
            label: '不发送通知',
            className: 'btn-ghost',
            onClick: (close) => {
              result = 'skip';
              close();
            },
          },
          {
            label: '发送通知',
            className: 'btn-primary',
            onClick: (close) => {
              result = 'send';
              close();
            },
          },
        ],
        onClose: () => resolve(result),
      });
    });
  }

  /** 活动通知未启用时跳过确认并返回 false；弹窗取消操作返回 null。 */
  async function confirmActivityNotify(title, message) {
    try {
      const status = await api.get(`${base}/admin/notify-status`);
      if (!status?.available) {
        toast('活动通知当前未启用，本次将不发送通知', 'info');
        return false;
      }
    } catch {
      return false;
    }
    const choice = await askNotify(title, message);
    if (choice === 'cancel') return null;
    return choice === 'send';
  }

  /** 插件内部下载请求：直接使用同源会话 Cookie，不依赖宿主 api.raw。 */
  function raw(path, { method = 'GET', body } = {}) {
    const url = path.startsWith('/api/') || path === '/api' ? path : `/api${path}`;
    const options = { method, credentials: 'same-origin', headers: {} };
    if (body !== undefined && !['GET', 'HEAD'].includes(method)) {
      options.headers['Content-Type'] = 'application/json';
      options.body = JSON.stringify(body);
    }
    return fetch(url, options).then(async (response) => {
      if (response.ok) return response;
      const type = response.headers.get('content-type') || '';
      const data = type.includes('application/json')
        ? await response.json().catch(() => null)
        : await response.text().catch(() => '');
      const message =
        (data && data.error && data.error.message) ||
        (typeof data === 'string' && data) ||
        `请求失败（${response.status}）`;
      const error = new Error(message);
      error.status = response.status;
      throw error;
    });
  }

  async function download(responsePromise, fallbackName) {
    const response = await responsePromise;
    const blob = await response.blob();
    const disposition = response.headers.get('content-disposition') || '';
    let filename = fallbackName;
    const encoded = disposition.match(/filename\*=UTF-8''([^;]+)/i);
    if (encoded) {
      try {
        filename = decodeURIComponent(encoded[1]);
      } catch {
        filename = fallbackName;
      }
    } else {
      const plain = disposition.match(/filename="([^"]+)"/i);
      if (plain) filename = plain[1];
    }
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    document.body.append(anchor);
    anchor.click();
    anchor.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  function renderView() {
    if (disposed) return;
    root.querySelectorAll('[data-tab]').forEach((button) => {
      button.classList.toggle('is-active', button.dataset.tab === tab);
    });
    if (tab === 'admin') renderAdmin();
    else if (tab === 'mine') renderMine();
    else renderSquare();
  }

  // ================================================================ 活动广场

  async function renderSquare() {
    view.innerHTML = `
      <div class="acv-toolbar">
        <div class="filter-chips">
          ${['', 'OPEN', 'CLOSED']
            .map(
              (value) =>
                `<button class="chip ${square.status === value ? 'is-active' : ''}" data-square-status="${value}">${
                  value ? STATUS_LABELS[value] : '全部活动'
                }</button>`
            )
            .join('')}
        </div>
        <div class="acv-toolbar-right">
          <label class="search-box"><input type="search" data-square-search placeholder="搜索活动名称" value="${esc(
            square.keyword
          )}" /></label>
        </div>
      </div>
      <div data-square-list><div class="plugin-loading">正在读取活动…</div></div>
    `;
    await loadSquare();
  }

  async function loadSquare() {
    const host = view.querySelector('[data-square-list]');
    if (!host) return;
    try {
      const data = await api.get(`${base}/activities`);
      if (disposed) return;
      square.items = data.items || [];
      paintSquare();
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>活动读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintSquare() {
    const host = view.querySelector('[data-square-list]');
    if (!host) return;
    const keyword = square.keyword.trim().toLowerCase();
    const items = square.items.filter((item) => {
      if (square.status && item.status !== square.status) return false;
      if (keyword && !String(item.title || '').toLowerCase().includes(keyword)) return false;
      return true;
    });
    if (!items.length) {
      host.innerHTML = `<div class="acv-empty"><h3>暂无活动</h3><p>新的社团活动发布后会出现在这里。</p></div>`;
      return;
    }
    host.innerHTML = `<div class="acv-grid">${items.map(activityCard).join('')}</div>`;
    host.querySelectorAll('[data-open-activity]').forEach((button) => {
      button.addEventListener('click', () => openActivity(button.dataset.openActivity));
    });
    host.querySelectorAll('[data-signup]').forEach((button) => {
      button.addEventListener('click', () => signup(button.dataset.signup));
    });
    host.querySelectorAll('[data-cancel]').forEach((button) => {
      button.addEventListener('click', () => cancelSignup(button.dataset.cancel));
    });
    host.querySelectorAll('[data-login]').forEach((button) => {
      button.addEventListener('click', () => requireLogin());
    });
  }

  function activityCard(item) {
    const mine = item.mine;
    const joined = mine && mine.status === 'JOINED';
    const minPlaytime = Number(item.minPlaytimeMinutes) || 0;
    const scopedServers = Array.isArray(item.playtimeServerIds) && item.playtimeServerIds.length > 0;
    const actions = [
      `<button class="btn btn-ghost btn-sm" data-open-activity="${esc(item.id)}">详情</button>`,
      user
        ? joined
          ? item.cancelOpen === false
            ? '<span class="acv-badge">报名已截止</span>'
            : `<button class="btn btn-ghost btn-sm" data-cancel="${esc(item.id)}">取消报名</button>`
          : item.signupOpen
            ? `<button class="btn btn-primary btn-sm" data-signup="${esc(item.id)}">立即报名</button>`
            : `<span class="acv-badge">报名未开放</span>`
        : `<button class="btn btn-primary btn-sm" data-login>登录后报名</button>`,
    ].join('');
    return `
      <article class="acv-card">
        <div class="acv-card-top">
          ${statusBadge(item.status)}
          <span class="acv-badge">${item.joinedCount || 0} 人报名${
            item.spotsLeft >= 0 ? ` · 余 ${item.spotsLeft}` : ''
          }</span>
        </div>
        <h3>${esc(item.title)}</h3>
        <p>${esc(item.summary || '社团 Minecraft 活动，点击详情查看说明。')}</p>
        <div class="acv-card-meta">
          <span>时间：${esc(timeText(item.startTime))}${item.endTime ? ` – ${esc(timeText(item.endTime))}` : ''}</span>
          <span>地点：${esc(item.location || '线上 / 待通知')}</span>
          ${
            minPlaytime > 0
              ? `<span>核验条件：${scopedServers ? '指定服务器' : '服务器'}累计活跃 ≥ ${esc(
                  minutesText(minPlaytime)
                )}</span>`
              : scopedServers
                ? '<span>核验条件：进入过所选服务器</span>'
                : ''
          }
          ${joined ? `<span>我的状态：${verifyBadge(mine.verify)}</span>` : ''}
        </div>
        <div class="acv-card-actions">${actions}</div>
      </article>`;
  }

  async function openActivity(id) {
    try {
      const data = await api.get(`${base}/activity`, { id });
      if (disposed) return;
      const activity = data.activity;
      const stats = data.stats;
      const mineRow = data.mine;
      const joined = mineRow && mineRow.status === 'JOINED';
      const minPlaytime = Number(activity.minPlaytimeMinutes) || 0;
      const serverNames = Array.isArray(data.playtimeServerNames)
        ? data.playtimeServerNames.filter(Boolean)
        : [];
      const playtimeScope = serverNames.length
        ? `所选服务器（${serverNames.join('、')}）`
        : '服务器';
      const hasServerScope =
        serverNames.length > 0 ||
        (Array.isArray(activity.playtimeServerIds) && activity.playtimeServerIds.length > 0);
      let body = `
        <div class="acv-detail-meta">
          <div>状态：${statusBadge(activity.status)}</div>
          <div>报名：<strong>${stats.joined}</strong> 人 · 已核验 <strong>${stats.passed}</strong> 人</div>
          <div>时间：<strong>${esc(timeText(activity.startTime))} – ${esc(timeText(activity.endTime))}</strong></div>
          <div>地点：<strong>${esc(activity.location || '线上 / 待通知')}</strong></div>
          <div>报名截止：<strong>${activity.signupEnd ? esc(timeText(activity.signupEnd)) : '活动开始前'}</strong></div>
          <div>名额：<strong>${activity.capacity > 0 ? activity.capacity : '不限'}</strong></div>
          ${
            minPlaytime > 0
              ? `<div>核验条件：<strong>${esc(playtimeScope)}累计活跃时长 ≥ ${esc(
                  minutesText(minPlaytime)
                )}</strong></div>`
              : hasServerScope
                ? '<div>核验条件：<strong>进入过所选服务器</strong></div>'
                : ''
          }
        </div>
        <div class="acv-detail-desc">${esc(activity.description || activity.summary || '暂无详细说明。')}</div>
        ${
          joined
            ? `<div class="acv-elig">你已报名，核验状态：${verifyBadge(mineRow.verify)}</div>`
            : ''
        }`;
      const actions = [];
      if (!user) {
        actions.push({
          label: '登录后报名',
          className: 'btn-primary',
          onClick: (close) => {
            close();
            requireLogin();
          },
        });
      } else if (joined) {
        if (mineRow.cancelOpen === false) {
          body += '<div class="acv-elig">报名已截止，不可取消</div>';
        } else {
          actions.push({
            label: '取消报名',
            className: 'btn-ghost',
            onClick: async (close) => {
              if (await cancelSignup(activity.id)) close();
            },
          });
        }
      } else if (activity.signupOpen) {
        actions.push({
          label: '立即报名',
          className: 'btn-primary',
          onClick: async (close) => {
            if (await signup(activity.id)) close();
          },
        });
      } else {
        body += '<div class="acv-elig">报名未开放</div>';
      }
      openModal({
        title: activity.title,
        subtitle: '活动详情',
        body,
        actions,
      });
    } catch (error) {
      toast(error.message || '活动详情读取失败', 'error');
    }
  }

  async function signup(activityId) {
    if (!user) {
      requireLogin();
      return false;
    }
    if (!(await checkIdentityBeforeSignup())) return false;
    try {
      await api.post(`${base}/signup`, { activityId });
      toast('报名成功，等待管理员核验', 'success');
      await loadSquare();
      if (tab === 'mine') await renderMine();
      return true;
    } catch (error) {
      toast(error.message || '报名失败', 'error');
      return false;
    }
  }

  async function cancelSignup(activityId) {
    if (!user) {
      requireLogin();
      return false;
    }
    try {
      await api.post(`${base}/cancel`, { activityId });
      toast('已取消报名', 'success');
      await loadSquare();
      if (tab === 'mine') await renderMine();
      return true;
    } catch (error) {
      toast(error.message || '取消报名失败', 'error');
      return false;
    }
  }

  // ================================================================ 我的活动

  async function renderMine() {
    if (!user) {
      tab = 'square';
      return renderView();
    }
    view.innerHTML = '<div class="plugin-loading">正在读取我的活动…</div>';
    try {
      const [me, stamped, serverMine] = await Promise.all([
        api.get(`${base}/me`),
        api.get(`${base}/my/stamped`).catch(() => ({ items: [] })),
        api.get('/plugins/minecraft-server/me').catch(() => null),
      ]);
      mine.data = me;
      mine.stamped = stamped;
      mine.serverPlaytime = serverMine && Array.isArray(serverMine.servers) ? serverMine : null;
      if (disposed || tab !== 'mine') return;
      paintMine();
    } catch (error) {
      view.innerHTML = `<div class="acv-empty"><h3>读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintMine() {
    const data = mine.data;
    const identity = data.identity || {};
    const eligibility = eligibilityOf(identity.studentNo, identity.graduationYear);
    const expired = eligibility.status === 'SENIOR' || eligibility.status === 'GRADUATED';
    mine.continueSelected = Boolean(identity.continueParticipate);
    const nonStudent = isNonStudent(identity);
    const effectiveAllowed =
      !nonStudent &&
      Boolean(identity.proofOptIn) &&
      (eligibility.allowed || (expired && mine.continueSelected));
    const activities = data.activities || [];
    const proofable = activities.filter((row) => row.verify === 'PASSED' && effectiveAllowed);
    view.innerHTML = `
      <div class="acv-subtabs">
        ${[
          ['identity', '身份与参与'],
          ['activities', `我的参与${activities.length ? ` ${activities.length}` : ''}`],
          ['proofs', '活动证明'],
        ]
          .map(
            ([key, label]) =>
              `<button class="chip ${mine.sub === key ? 'is-active' : ''}" data-mine-tab="${key}">${label}</button>`
          )
          .join('')}
      </div>
      <div data-mine-view></div>
    `;
    view.querySelectorAll('[data-mine-tab]').forEach((button) => {
      button.addEventListener('click', () => {
        mine.sub = button.dataset.mineTab;
        paintMine();
      });
    });
    const host = view.querySelector('[data-mine-view]');
    if (mine.sub === 'activities') {
      host.innerHTML = activitiesPanelHtml(activities, proofable);
      bindMineActivities();
    } else if (mine.sub === 'proofs') {
      host.innerHTML = proofsPanelHtml();
      bindMineProofs();
    } else {
      host.innerHTML = identityPanelHtml(identity, eligibility, expired, effectiveAllowed)
          + playtimePanelHtml(data.playtime || {}, mine.serverPlaytime);
      if (!isNonStudent(identity)) bindMineIdentity();
    }
  }

  function identityPanelHtml(identity, eligibility, expired, effectiveAllowed) {
    const nonStudent = isNonStudent(identity);
    const profileMissing = !nonStudent && identityIncomplete(identity);
    const editProfileLink = '<a class="btn btn-ghost btn-sm" href="#/profile">修改个人信息</a>';
    if (nonStudent) {
      return `
        <section class="acv-panel" data-non-student-panel>
          <div class="acv-panel-head">
            <div><h2>身份与参与设置</h2></div>
            <div class="acv-panel-head-actions">${editProfileLink}</div>
          </div>
          <div class="acv-elig" data-non-student-hint>已选择「非本校学生 / 已毕业学生」，不进入活动证明名单。</div>
        </section>`;
    }
    return `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div>
            <h2>身份与参与设置</h2>
            <p>默认参与至大三结束，大四及已毕业可手动继续参与。</p>
          </div>
          <div class="acv-panel-head-actions">
            <span class="acv-badge ${profileMissing ? 'is-rejected' : 'is-passed'}">
              ${profileMissing ? '资料待完善' : '资料已完善'}
            </span>
            ${editProfileLink}
          </div>
        </div>
        <div class="acv-profile-grid">
          ${profileItem('姓名', identity.realName)}
          ${profileItem('学号', identity.studentNo)}
          ${profileItem('学校', identity.school)}
          ${profileItem('学院', identity.college)}
          ${profileItem('专业', identity.major)}
          ${profileItem('班级', identity.className)}
        </div>
        ${
          profileMissing
            ? `<div class="acv-elig is-warn" data-profile-warning style="margin-top:12px" ${
                identity.proofOptIn ? '' : 'hidden'
              }>资料不完整或学号格式不正确，请先前往 <a href="#/profile">个人资料</a> 填写姓名、51 开头的 10 位学号和班级，之后才能生成活动证明。</div>`
            : ''
        }
        <div class="acv-identity-footer">
          <label class="acv-switch"><input type="checkbox" data-proof-optin ${
            identity.proofOptIn ? 'checked' : ''
          } /> 参与活动证明</label>
          <div class="acv-elig ${
            expired ? (mine.continueSelected ? 'is-ok' : 'is-warn') : effectiveAllowed ? 'is-ok' : ''
          }" data-eligibility>
            ${esc(identityHint(identity.proofOptIn, eligibility, mine.continueSelected))}
          </div>
          <div class="acv-row-actions">
            <button class="btn btn-ghost" data-continue-proof ${
              expired && !mine.continueSelected ? '' : 'hidden'
            }>继续参与</button>
            <button class="btn btn-primary" data-save-identity>保存参与设置</button>
          </div>
        </div>
      </section>`;
  }

  function groupedServerPlaytimes(servers) {
    const list = Array.isArray(servers) ? servers : [];
    const visible = list.filter((server) => server.visible !== false);
    const hidden = list.filter((server) => server.visible === false);
    if (!hidden.length) return visible;
    let totalMillis = 0;
    let activeMillis = 0;
    let afkMillis = 0;
    let lastSeenAt = null;
    for (const server of hidden) {
      totalMillis += Number(server.totalMillis || 0);
      activeMillis += Number(server.activeMillis || 0);
      afkMillis += Number(server.afkMillis || 0);
      if (server.lastSeenAt && (!lastSeenAt || server.lastSeenAt > lastSeenAt)) lastSeenAt = server.lastSeenAt;
    }
    return [
      ...visible,
      {
        id: 'hidden-servers',
        name: '已关闭的服务器',
        totalMillis,
        activeMillis,
        afkMillis,
        lastSeenAt,
        closed: true,
      },
    ];
  }

  function playtimePanelHtml(playtime, serverMine) {
    const source = serverMine && Array.isArray(serverMine.servers) ? serverMine : null;
    const available = source ? true : Boolean(playtime.available);
    const totals = source || playtime;
    const servers = source ? groupedServerPlaytimes(source.servers) : [];
    return `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div>
            <h2>服务器活跃时长</h2>
            <p>挂机时间不计入活动参与校验。</p>
          </div>
        </div>
        <div class="acv-playtime">
          ${profileItem('累计活跃', available ? millisText(totals.activeMillis) : '—')}
          ${profileItem('总在线', available ? millisText(totals.totalMillis) : '—')}
          ${profileItem('挂机', available ? millisText(totals.afkMillis) : '—')}
        </div>
        ${
          servers.length
            ? `<div class="acv-table-wrap" style="margin-top:12px">
                 <table class="acv-table">
                   <thead><tr><th>服务器</th><th>总在线</th><th>活跃</th><th>挂机</th><th>最后在线</th></tr></thead>
                   <tbody>${servers
                     .map(
                       (server) => `
                     <tr>
                       <td><strong>${esc(server.name || server.id)}</strong> ${
                         server.closed
                           ? '<span class="acv-badge">已关闭</span>'
                           : server.online
                             ? '<span class="acv-badge is-passed">在线</span>'
                             : ''
                       }</td>
                       <td>${esc(millisText(server.totalMillis))}</td>
                       <td>${esc(millisText(server.activeMillis))}</td>
                       <td>${esc(millisText(server.afkMillis))}</td>
                       <td>${server.lastSeenAt ? esc(formatDate(server.lastSeenAt, { time: true })) : '—'}</td>
                     </tr>`
                     )
                     .join('')}</tbody>
                 </table>
               </div>`
            : ''
        }
        ${
          source && !servers.length
            ? '<p class="acv-note">还没有匹配到你的游戏角色在线记录。</p>'
            : ''
        }
        ${
          source
            ? ''
            : `<p class="acv-note" style="margin-top:10px">${
                available
                  ? `服务器插件页面暂不可用，以上为活动插件读取的汇总${
                      playtime.lastSeenAt
                        ? `（最近上报：${esc(formatDate(playtime.lastSeenAt, { time: true }))}）`
                        : ''
                    }。`
                  : '服务器插件尚未上报在线时长，或统计数据库暂不可用。'
              }</p>`
        }
      </section>`;
  }

  function activitiesPanelHtml(activities, proofable) {
    return `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div><h2>我的参与</h2><p>核验通过后可生成参与证明。</p></div>
          ${
            proofable.length > 1
              ? `<button class="btn btn-ghost" data-proof-all>生成综合证明（${proofable.length} 项）</button>`
              : ''
          }
        </div>
        ${
          activities.length
            ? `<div class="acv-table-wrap"><table class="acv-table">
                 <thead><tr><th>活动</th><th>时间</th><th>报名时间</th><th>核验状态</th><th>操作</th></tr></thead>
                 <tbody>${activities.map(mineRowHtml).join('')}</tbody>
               </table></div>`
            : `<div class="acv-empty"><h3>还没有报名活动</h3><p>去「活动广场」看看最近有什么活动吧。</p></div>`
        }
      </section>`;
  }

  function proofsPanelHtml() {
    return `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div><h2>活动证明</h2><p>管理员上传盖章文件后可在此下载。</p></div>
        </div>
        ${
          mine.stamped?.items?.length
            ? `<div class="acv-table-wrap"><table class="acv-table">
                 <thead><tr><th>证明</th><th>来源</th><th>上传时间</th><th>操作</th></tr></thead>
                 <tbody>${mine.stamped.items
                   .map(
                     (row) => `
                   <tr>
                     <td><strong>${esc(row.title || row.filename)}</strong><br /><span class="acv-note">${esc(
                       row.filename || ''
                     )}</span></td>
                     <td>${row.source === 'EXPORT' ? '活动导出' : '管理员上传'}</td>
                     <td>${row.uploadedAt ? esc(formatDate(row.uploadedAt, { time: true })) : '—'}</td>
                     <td><button class="btn btn-primary btn-sm" data-download-stamped="${esc(
                       row.id
                     )}" data-download-name="${esc(row.filename || '盖章证明.pdf')}">下载盖章证明</button></td>
                   </tr>`
                   )
                   .join('')}</tbody>
               </table></div>`
            : '<p class="acv-note">暂无可下载的已盖章证明。</p>'
        }
      </section>`;
  }

  function mineRowHtml(row) {
    const identity = mine.data.identity || {};
    const nonStudent = isNonStudent(identity);
    const eligibility = eligibilityOf(identity.studentNo, identity.graduationYear);
    const expired = eligibility.status === 'SENIOR' || eligibility.status === 'GRADUATED';
    const canProof =
      !nonStudent &&
      row.verify === 'PASSED' &&
      identity.proofOptIn &&
      (eligibility.allowed || (expired && mine.continueSelected));
    return `
      <tr>
        <td><strong>${esc(row.title)}</strong><br /><span class="acv-note">${esc(row.location || '')}</span></td>
        <td>${esc(timeText(row.startTime))}</td>
        <td>${row.joinedAt ? esc(formatDate(row.joinedAt, { time: true })) : '—'}</td>
        <td>${verifyBadge(row.verify)}${row.verifyNote ? `<br /><span class="acv-note">${esc(row.verifyNote)}</span>` : ''}</td>
        <td><div class="acv-row-actions">
          ${
            canProof
              ? `<button class="btn btn-primary btn-sm" data-proof-one="${esc(row.activityId)}">生成证明</button>`
              : row.verify === 'PASSED'
                ? `<span class="acv-note">${nonStudent ? '不进入活动证明名单' : '需开启证明并填写有效学号'}</span>`
                : ''
          }
          ${
            row.cancelOpen === false
              ? '<span class="acv-note">报名已截止，不可取消</span>'
              : `<button class="btn btn-ghost btn-sm" data-mine-cancel="${esc(row.activityId)}">取消报名</button>`
          }
        </div></td>
      </tr>`;
  }

  function bindMineIdentity() {
    const host = view;
    const optIn = host.querySelector('[data-proof-optin]');
    const eligibilityHost = host.querySelector('[data-eligibility]');
    const continueButton = host.querySelector('[data-continue-proof]');
    const profileWarning = host.querySelector('[data-profile-warning]');
    const identity = mine.data?.identity || {};
    const profileMissing = identityIncomplete(identity);
    const refreshEligibility = () => {
      const eligibility = eligibilityOf(identity.studentNo, identity.graduationYear);
      const expired = eligibility.status === 'SENIOR' || eligibility.status === 'GRADUATED';
      const effectiveAllowed = optIn.checked && (eligibility.allowed || (expired && mine.continueSelected));
      if (continueButton) continueButton.hidden = !(expired && !mine.continueSelected);
      if (profileWarning) profileWarning.hidden = !(optIn.checked && profileMissing);
      eligibilityHost.className = `acv-elig ${
        expired ? (mine.continueSelected ? 'is-ok' : 'is-warn') : effectiveAllowed ? 'is-ok' : ''
      }`;
      eligibilityHost.textContent = identityHint(optIn.checked, eligibility, mine.continueSelected);
    };
    optIn.addEventListener('change', refreshEligibility);
    continueButton?.addEventListener('click', () => {
      mine.continueSelected = true;
      optIn.checked = true;
      refreshEligibility();
      toast('已选择继续参与活动证明，请保存后生效', 'info');
    });
    refreshEligibility();
    host.querySelector('[data-save-identity]').addEventListener('click', async () => {
      try {
        await api.post(`${base}/preferences`, {
          proofOptIn: optIn.checked,
          continueParticipate: Boolean(mine.continueSelected),
        });
        toast('参与设置已保存', 'success');
        await renderMine();
      } catch (error) {
        toast(error.message || '保存失败', 'error');
      }
    });
  }

  function bindMineActivities() {
    const host = view;
    host.querySelectorAll('[data-proof-one]').forEach((button) => {
      button.addEventListener('click', () => generateMyProof([button.dataset.proofOne]));
    });
    host.querySelector('[data-proof-all]')?.addEventListener('click', () => {
      const ids = (mine.data.activities || [])
        .filter((row) => row.verify === 'PASSED')
        .map((row) => row.activityId);
      generateMyProof(ids);
    });
    host.querySelectorAll('[data-mine-cancel]').forEach((button) => {
      button.addEventListener('click', () => cancelSignup(button.dataset.mineCancel));
    });
  }

  function bindMineProofs() {
    view.querySelectorAll('[data-download-stamped]').forEach((button) => {
      button.addEventListener('click', async () => {
        try {
          await download(
            raw(`${base}/my/stamped/download?id=${encodeURIComponent(button.dataset.downloadStamped)}`),
            button.dataset.downloadName || '盖章证明.pdf'
          );
        } catch (error) {
          toast(error.message || '下载失败', 'error');
        }
      });
    });
  }

  async function generateMyProof(activityIds) {
    try {
      const query = activityIds?.length ? `?activityIds=${encodeURIComponent(activityIds.join(','))}` : '';
      const fileName = `${mine.data?.identity?.realName || user?.username || '活动证明'}_活动证明.docx`;
      await download(raw(`${base}/my/proof${query}`), fileName);
      toast('证明文件已开始下载', 'success');
    } catch (error) {
      toast(error.message || '证明生成失败', 'error');
    }
  }

  // ================================================================ 管理端

  async function renderAdmin() {
    if (!isAdmin) {
      tab = 'square';
      return renderView();
    }
    view.innerHTML = `
      <div class="acv-subtabs">
        ${[
          ['activities', '活动管理'],
          ['verify', '参与核验'],
          ['proof', '证明导出'],
          ['identities', '身份名单'],
          ['notifications', '通知模板'],
        ]
          .map(
            ([key, label]) =>
              `<button class="chip ${admin.sub === key ? 'is-active' : ''}" data-admin-tab="${key}">${label}</button>`
          )
          .join('')}
      </div>
      <div data-admin-view></div>
    `;
    view.querySelectorAll('[data-admin-tab]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.sub = button.dataset.adminTab;
        renderAdmin();
      });
    });
    if (admin.sub === 'activities') await renderAdminActivities();
    else if (admin.sub === 'verify') await renderAdminVerify();
    else if (admin.sub === 'proof') await renderAdminProof();
    else if (admin.sub === 'notifications') await renderAdminNotifications();
    else await renderAdminIdentities();
  }

  // ---------------- 活动管理 ----------------

  async function renderAdminActivities() {
    const host = view.querySelector('[data-admin-view]');
    host.innerHTML = `
      <div class="acv-toolbar">
        <div class="filter-chips">
          ${['', 'DRAFT', 'OPEN', 'CLOSED']
            .map(
              (value) =>
                `<button class="chip ${admin.activities.status === value ? 'is-active' : ''}" data-admin-status="${value}">${
                  value ? STATUS_LABELS[value] : '全部状态'
                }</button>`
            )
            .join('')}
        </div>
        <div class="acv-toolbar-right">
          <label class="search-box"><input type="search" data-admin-search placeholder="搜索活动名称" value="${esc(
            admin.activities.keyword
          )}" /></label>
          <button class="btn btn-primary" data-new-activity>新建活动</button>
        </div>
      </div>
      <div data-admin-activity-body><div class="plugin-loading">正在读取活动…</div></div>
    `;
    host.querySelector('[data-new-activity]').addEventListener('click', () => openActivityEditor(null));
    host.querySelectorAll('[data-admin-status]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.activities.status = button.dataset.adminStatus;
        admin.activities.page = 1;
        renderAdminActivities();
      });
    });
    host.querySelector('[data-admin-search]').addEventListener('input', (event) => {
      const input = event.target;
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        admin.activities.keyword = input.value.trim();
        admin.activities.page = 1;
        renderAdminActivities();
      }, 300);
    });
    await loadAdminActivities();
  }

  async function loadAdminActivities() {
    const host = view.querySelector('[data-admin-activity-body]');
    if (!host) return;
    try {
      const data = await api.get(`${base}/admin/activities`, {
        keyword: admin.activities.keyword,
        status: admin.activities.status,
        page: admin.activities.page,
        size: admin.activities.size,
      });
      admin.activities.data = data;
      paintAdminActivities();
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>活动读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintAdminActivities() {
    const host = view.querySelector('[data-admin-activity-body]');
    const data = admin.activities.data;
    if (!host || !data) return;
    const totalPages = Math.max(1, Math.ceil(data.total / data.size));
    host.innerHTML = `
      <div class="acv-table-wrap"><table class="acv-table">
        <thead><tr><th>活动</th><th>状态</th><th>活动时间</th><th>报名 / 通过</th><th>操作</th></tr></thead>
        <tbody>
          ${
            data.records.length
              ? data.records
                  .map(
                    (row) => `
              <tr>
                <td><strong>${esc(row.title)}</strong><br /><span class="acv-note">${esc(row.location || '')}</span></td>
                <td>${statusBadge(row.status)}</td>
                <td>${esc(timeText(row.startTime))}</td>
                <td>${row.stats?.joined || 0} / ${row.stats?.passed || 0}</td>
                <td><div class="acv-row-actions">
                  <button class="btn btn-ghost btn-sm" data-edit-activity="${esc(row.id)}">编辑</button>
                  ${
                    row.status === 'DRAFT'
                      ? `<button class="btn btn-primary btn-sm" data-set-status="${esc(row.id)}" data-status="OPEN" data-activity-title="${esc(
                          row.title
                        )}">发布</button>`
                      : row.status === 'OPEN'
                        ? `<button class="btn btn-ghost btn-sm" data-set-status="${esc(row.id)}" data-status="CLOSED">结束</button>`
                        : `<button class="btn btn-ghost btn-sm" data-set-status="${esc(row.id)}" data-status="OPEN" data-activity-title="${esc(
                            row.title
                          )}">重新开放</button>`
                  }
                  ${
                    row.status === 'OPEN'
                      ? `<button class="btn btn-ghost btn-sm" data-notify-published="${esc(
                          row.id
                        )}" data-activity-title="${esc(row.title)}">发送发布通知</button>`
                      : ''
                  }
                  <button class="btn btn-ghost btn-sm" data-delete-activity="${esc(row.id)}">删除</button>
                </div></td>
              </tr>`
                  )
                  .join('')
              : '<tr><td colspan="5"><span class="acv-note">还没有活动，点击右上角新建。</span></td></tr>'
          }
        </tbody>
      </table></div>
      <div class="acv-pager">
        <button class="btn btn-ghost btn-sm" data-activity-page="${admin.activities.page - 1}" ${
      admin.activities.page <= 1 ? 'disabled' : ''
    }>上一页</button>
        <span>第 ${admin.activities.page} / ${totalPages} 页 · 共 ${data.total} 个活动</span>
        <button class="btn btn-ghost btn-sm" data-activity-page="${admin.activities.page + 1}" ${
      admin.activities.page >= totalPages ? 'disabled' : ''
    }>下一页</button>
      </div>
    `;
    host.querySelectorAll('[data-activity-page]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.activities.page = Number(button.dataset.activityPage);
        loadAdminActivities();
      });
    });
    host.querySelectorAll('[data-edit-activity]').forEach((button) => {
      button.addEventListener('click', () => openActivityEditor(button.dataset.editActivity));
    });
    host.querySelectorAll('[data-set-status]').forEach((button) => {
      button.addEventListener('click', async () => {
        const status = button.dataset.status;
        let notify = false;
        if (status === 'OPEN') {
          const choice = await confirmActivityNotify(
            '发送活动发布通知',
            `活动「${button.dataset.activityTitle || '未命名活动'}」开放报名后，将向订阅了活动发布通知的机器人渠道发送通知，是否发送？`
          );
          if (choice === null) return;
          notify = choice;
        }
        try {
          await api.post(`${base}/admin/activity/status`, {
            id: button.dataset.setStatus,
            status,
            notify,
          });
          toast('活动状态已更新', 'success');
          await loadAdminActivities();
        } catch (error) {
          toast(error.message || '更新失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-notify-published]').forEach((button) => {
      button.addEventListener('click', async () => {
        const choice = await confirmActivityNotify(
          '手动发送活动发布通知',
          `将向订阅了活动发布通知的机器人渠道发送活动「${button.dataset.activityTitle || '未命名活动'}」的发布通知，是否发送？`
        );
        if (!choice) return;
        try {
          await api.post(`${base}/admin/notify/published`, { id: button.dataset.notifyPublished });
          toast('活动发布通知已发送', 'success');
        } catch (error) {
          toast(error.message || '发送失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-delete-activity]').forEach((button) => {
      button.addEventListener('click', async () => {
        const ok = await confirm({
          title: '删除活动',
          message: '删除活动会同时移除所有报名与核验记录，已导出的证明文件不会删除。',
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.post(`${base}/admin/activity/delete`, { id: button.dataset.deleteActivity });
          toast('活动已删除', 'success');
          await loadAdminActivities();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
  }

  async function openActivityEditor(id) {
    let activity = null;
    if (id) {
      try {
        const data = await api.get(`${base}/activity`, { id });
        activity = data.activity;
      } catch (error) {
        toast(error.message || '活动读取失败', 'error');
        return;
      }
    }
    let servers = [];
    let serverSource = null;
    try {
      const data = await api.get(`${base}/admin/playtime/servers`);
      servers = data.items || [];
      serverSource = data.source || null;
    } catch (error) {
      serverSource = { available: false, lastError: error.message || '服务器列表读取失败' };
    }
    const selectedServerIds = new Set((activity?.playtimeServerIds || []).map(String));
    const serverPicker = servers.length
      ? servers
          .map((server) => {
            const serverId = String(server.id);
            const hidden = server.visible === false ? ' · 隐藏（仍统计）' : '';
            return `<label class="acv-check-row">
              <input type="checkbox" data-server-id="${esc(serverId)}" ${
                selectedServerIds.has(serverId) ? 'checked' : ''
              } />
              <span>${esc(server.name || serverId)}<br /><span class="acv-note">${esc(
                server.address || ''
              )}${hidden}</span></span>
            </label>`;
          })
          .join('')
      : `<p class="acv-note">${
          serverSource?.lastError
            ? `服务器列表读取失败：${esc(serverSource.lastError)}`
            : '尚未在 Minecraft 服务器插件中添加服务器。'
        }</p>`;
    const value = (key) => esc(activity?.[key] ?? '');
    const timeParts = (key) => {
      const raw = String(activity?.[key] ?? '').replace(' ', 'T');
      const [date = '', clock = ''] = raw.split('T');
      return { date, clock: (clock || '00:00').slice(0, 5) };
    };
    const timeDateValue = (key) => esc(displayDate(timeParts(key).date));
    const timeClockValue = (key) => esc(timeParts(key).clock);
    const calendarSvg =
      '<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="4" width="18" height="18" rx="2"></rect><path d="M16 2v4M8 2v4M3 10h18"></path></svg>';
    const dateTimeField = (key, title, dateLabel, clockLabel) => `
        <div class="acv-field"><span>${title}</span>
          <div class="acv-time-pair">
            <div class="acv-date-wrap">
              <input type="text" inputmode="numeric" autocomplete="off" maxlength="10" data-time-date="${key}" value="${timeDateValue(
                key
              )}" placeholder="yyyy/mm/dd" aria-label="${dateLabel}" />
              <button type="button" class="acv-date-pick" data-time-pick="${key}" aria-label="${dateLabel}" title="选择日期">${calendarSvg}</button>
              <input class="acv-date-native" type="date" max="9999-12-31" tabindex="-1" aria-hidden="true" data-time-picker="${key}" />
            </div>
            <input type="time" data-time-clock="${key}" value="${timeClockValue(key)}" step="60" aria-label="${clockLabel}" />
          </div>
        </div>`;
    const body = `
      <div class="acv-form-grid">
        <label class="acv-field is-wide"><span>活动名称 *</span><input type="text" data-edit="title" maxlength="80" value="${value(
          'title'
        )}" placeholder="例如 星空社秋季建筑大赛" /></label>
        <label class="acv-field is-wide"><span>一句话简介</span><input type="text" data-edit="summary" maxlength="200" value="${value(
          'summary'
        )}" placeholder="展示在活动卡片上的简介" /></label>
        <label class="acv-field is-wide"><span>详细说明</span><textarea data-edit="description" maxlength="5000" placeholder="活动内容、参与方式、注意事项">${value(
          'description'
        )}</textarea></label>
        <label class="acv-field"><span>地点</span><input type="text" data-edit="location" maxlength="100" value="${value(
          'location'
        )}" placeholder="例如 线上 / 东区机房" /></label>
        <label class="acv-field"><span>名额（0 为不限）</span><input type="number" data-edit="capacity" min="0" max="9999" value="${
          activity?.capacity ?? 0
        }" /></label>
        ${dateTimeField('startTime', '开始时间', '开始日期', '开始时间')}
        ${dateTimeField('endTime', '结束时间', '结束日期', '结束时间')}
        ${dateTimeField('signupStart', '报名开始', '报名开始日期', '报名开始时间')}
        ${dateTimeField('signupEnd', '报名截止', '报名截止日期', '报名截止时间')}
        <p class="acv-note is-wide">时间请分别选择日期和时分；日期支持 6 位年份，只选日期时按 00:00 保存。</p>
        <label class="acv-field"><span>最低服务器活跃时长（分钟，0 为不限）</span><input type="number" data-edit="minPlaytimeMinutes" min="0" max="5256000" value="${
          activity?.minPlaytimeMinutes ?? 0
        }" /></label>
        <div class="acv-field is-wide">
          <span>统计服务器（可多选，设置最低时长时必选）</span>
          <div class="acv-server-picker" data-playtime-servers>${serverPicker}</div>
          <small class="acv-note">只有勾选服务器上的活跃时长会计入最低时长校验；可同时勾选多台。</small>
        </div>
      </div>
      <p class="acv-note">在线时长来自服务器插件统计的累计活跃时间，挂机不计入。</p>
      <label class="acv-check-row"><input type="checkbox" data-edit="proofEnabled" ${
        activity?.proofEnabled === false ? '' : 'checked'
      } /> 允许生成参与证明</label>
    `;
    const dialog = openModal({
      title: id ? '编辑活动' : '新建活动',
      subtitle: '保存后活动处于草稿状态，发布后才会出现在活动广场',
      body,
      wide: true,
      actions: [
        {
          label: id ? '保存修改' : '创建活动',
          className: 'btn-primary',
          onClick: async (close) => {
            const bodyData = {};
            dialog.overlay.querySelectorAll('[data-edit]').forEach((input) => {
              bodyData[input.dataset.edit] =
                input.type === 'checkbox' ? input.checked : input.type === 'number' ? Number(input.value) : input.value;
            });
            let dateError = '';
            ['startTime', 'endTime', 'signupStart', 'signupEnd'].forEach((key) => {
              const dateText = dialog.overlay.querySelector(`[data-time-date="${key}"]`)?.value || '';
              const clock = dialog.overlay.querySelector(`[data-time-clock="${key}"]`)?.value || '';
              const parsed = parseDateText(dateText);
              if (!dateError && parsed.error) {
                dateError = parsed.error === 'year' ? '年份仅支持 4 位' : '日期格式不正确，请使用 yyyy/mm/dd';
              }
              bodyData[key] = parsed.value ? `${parsed.value} ${clock || '00:00'}` : '';
            });
            if (dateError) {
              toast(dateError, 'error');
              return;
            }
            bodyData.playtimeServerIds = [...dialog.overlay.querySelectorAll('[data-server-id]:checked')].map(
              (input) => input.dataset.serverId
            );
            if ((Number(bodyData.minPlaytimeMinutes) || 0) > 0 && !bodyData.playtimeServerIds.length) {
              toast('设置最低在线时长时，请至少选择一台统计服务器', 'error');
              return;
            }
            if (id) bodyData.id = id;
            try {
              await api.post(`${base}/admin/activity/save`, bodyData);
              toast(id ? '活动已更新' : '活动已创建', 'success');
              close();
              await loadAdminActivities();
            } catch (error) {
              toast(error.message || '保存失败', 'error');
            }
          },
        },
      ],
    });
    dialog.overlay.querySelectorAll('[data-time-date]').forEach((input) => {
      const key = input.dataset.timeDate;
      const picker = dialog.overlay.querySelector(`[data-time-picker="${key}"]`);
      const pickButton = dialog.overlay.querySelector(`[data-time-pick="${key}"]`);
      input.addEventListener('input', () => {
        const formatted = formatDateDigits(input.value);
        if (input.value !== formatted) input.value = formatted;
      });
      input.addEventListener('change', () => {
        const parsed = parseDateText(input.value);
        if (!input.value.trim()) return;
        if (parsed.error === 'year') {
          input.value = '';
          toast('年份仅支持 4 位', 'error');
          return;
        }
        if (!parsed.error) input.value = displayDate(parsed.value);
      });
      pickButton?.addEventListener('click', (event) => {
        event.preventDefault();
        if (!picker) return;
        const parsed = parseDateText(input.value);
        picker.value = parsed.value || '';
        try {
          if (typeof picker.showPicker === 'function') picker.showPicker();
          else {
            picker.focus();
            picker.click();
          }
        } catch {
          picker.focus();
          picker.click();
        }
      });
      picker?.addEventListener('change', () => {
        if (!picker.value) return;
        input.value = displayDate(picker.value);
      });
    });
    dialog.overlay.querySelector('[data-edit="title"]')?.focus();
  }

  // ---------------- 参与核验 ----------------

  async function renderAdminVerify() {
    const host = view.querySelector('[data-admin-view]');
    host.innerHTML = '<div class="plugin-loading">正在读取活动与报名…</div>';
    try {
      const data = await api.get(`${base}/admin/activities`, { page: 1, size: 200 });
      admin.verify.options = data.records || [];
      if (!admin.verify.activityId && admin.verify.options.length) {
        admin.verify.activityId = admin.verify.options[0].id;
      }
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>活动读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
      return;
    }
    paintAdminVerify();
  }

  function paintAdminVerify() {
    const host = view.querySelector('[data-admin-view]');
    if (!admin.verify.options.length) {
      host.innerHTML = `<div class="acv-empty"><h3>还没有活动</h3><p>先在「活动管理」中创建并发布活动。</p></div>`;
      return;
    }
    host.innerHTML = `
      <div class="acv-toolbar">
        <div class="acv-toolbar-right">
          <label class="select-box"><select data-verify-activity>${admin.verify.options
            .map(
              (item) =>
                `<option value="${esc(item.id)}" ${item.id === admin.verify.activityId ? 'selected' : ''}>${esc(
                  item.title
                )}（${STATUS_LABELS[item.status] || item.status}）</option>`
            )
            .join('')}</select></label>
          <label class="search-box"><input type="search" data-verify-search placeholder="搜索用户 / 姓名 / 学号" value="${esc(
            admin.verify.keyword
          )}" /></label>
          <label class="select-box"><select data-verify-status>
            ${[
              ['', '全部核验状态'],
              ['PENDING', '待核验'],
              ['PASSED', '已通过'],
              ['REJECTED', '未通过'],
            ]
              .map(
                ([value, label]) =>
                  `<option value="${value}" ${admin.verify.verify === value ? 'selected' : ''}>${label}</option>`
              )
              .join('')}
          </select></label>
        </div>
        <div class="acv-row-actions">
          <button class="btn btn-ghost" data-playtime-verify>按在线时长核验</button>
          <button class="btn btn-ghost" data-bulk="PASSED">批量通过</button>
          <button class="btn btn-ghost" data-bulk="REJECTED">批量拒绝</button>
        </div>
      </div>
      <div data-verify-body><div class="plugin-loading">正在读取报名…</div></div>
    `;
    host.querySelector('[data-verify-activity]').addEventListener('change', (event) => {
      admin.verify.activityId = event.target.value;
      admin.verify.page = 1;
      admin.verify.selected.clear();
      loadAdminVerify();
    });
    host.querySelector('[data-verify-status]').addEventListener('change', (event) => {
      admin.verify.verify = event.target.value;
      admin.verify.page = 1;
      admin.verify.selected.clear();
      loadAdminVerify();
    });
    host.querySelector('[data-verify-search]').addEventListener('input', (event) => {
      const input = event.target;
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        admin.verify.keyword = input.value.trim();
        admin.verify.page = 1;
        loadAdminVerify();
      }, 300);
    });
    host.querySelector('[data-playtime-verify]').addEventListener('click', async () => {
      try {
        const result = await api.post(`${base}/admin/playtime/verify`, {
          activityId: admin.verify.activityId,
        });
        toast(result.message || '已按在线时长核验', 'success');
        admin.verify.selected.clear();
        admin.verify.page = 1;
        admin.verify.verify = '';
        admin.verify.keyword = '';
        const statusSelect = host.querySelector('[data-verify-status]');
        const searchInput = host.querySelector('[data-verify-search]');
        if (statusSelect) statusSelect.value = '';
        if (searchInput) searchInput.value = '';
        await loadAdminVerify();
      } catch (error) {
        toast(error.message || '在线时长核验失败', 'error');
      }
    });
    host.querySelectorAll('[data-bulk]').forEach((button) => {
      button.addEventListener('click', () => {
        const ids = [...admin.verify.selected];
        if (!ids.length) {
          toast('请先勾选参与者', 'info');
          return;
        }
        verifyUsers(ids, button.dataset.bulk);
      });
    });
    loadAdminVerify();
  }

  async function loadAdminVerify() {
    const host = view.querySelector('[data-verify-body]');
    if (!host || !admin.verify.activityId) return;
    try {
      const data = await api.get(`${base}/admin/activity`, {
        id: admin.verify.activityId,
        keyword: admin.verify.keyword,
        verify: admin.verify.verify,
        page: admin.verify.page,
        size: 100,
      });
      admin.verify.data = data;
      paintAdminVerifyBody();
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>报名读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintAdminVerifyBody() {
    const host = view.querySelector('[data-verify-body]');
    const data = admin.verify.data;
    if (!host || !data) return;
    const stats = data.stats || {};
    const minPlaytime = Number(data.minPlaytimeMinutes) || 0;
    const source = data.playtimeSource || {};
    const serverIds = Array.isArray(data.playtimeServerIds) ? data.playtimeServerIds : [];
    const serverNames = (data.playtimeServers || []).map((server) => server.name).filter(Boolean);
    const playtimeScope = serverNames.length ? `所选服务器（${serverNames.join('、')}）` : '服务器';
    const playtimeMode = minPlaytime > 0 ? 'DURATION' : serverIds.length ? 'ENTERED' : 'NONE';
    const playtimeButton = view.querySelector('[data-playtime-verify]');
    if (playtimeButton) {
      playtimeButton.disabled = playtimeMode === 'NONE' || source.available === false;
      playtimeButton.title =
        playtimeMode === 'NONE'
          ? '请先设置最低在线时长或勾选统计服务器'
          : source.available === false
            ? '服务器在线时长数据暂不可用'
            : '';
    }
    const totalPages = Math.max(1, Math.ceil(data.total / data.size));
    host.innerHTML = `
      <div class="acv-stats">
        <div class="acv-stat"><span>已报名</span><strong>${stats.joined || 0}</strong></div>
        <div class="acv-stat"><span>待核验</span><strong>${stats.pending || 0}</strong></div>
        <div class="acv-stat"><span>已通过</span><strong>${stats.passed || 0}</strong></div>
        <div class="acv-stat"><span>未通过</span><strong>${stats.rejected || 0}</strong></div>
      </div>
      <p class="acv-note" style="margin-bottom:12px">${
        playtimeMode === 'DURATION'
          ? `本活动要求${esc(playtimeScope)}累计活跃时长 ≥ ${esc(minutesText(minPlaytime))}；${
              source.available
                ? '在线时长数据已就绪，核验时会自动加入所有达标玩家。'
                : '在线时长数据暂不可用，请确认服务器插件已收到上报。'
            }`
          : playtimeMode === 'ENTERED'
            ? `本活动未设置最低时长，但会校验玩家是否进入过${esc(playtimeScope)}；核验时会自动加入所有进入过服务器的玩家。`
            : '本活动未设置在线时长要求；设置最低时长或勾选统计服务器后即可核验。'
      }</p>
      <div class="acv-table-wrap"><table class="acv-table">
        <thead><tr>
          <th><input type="checkbox" data-check-all /></th>
          <th>用户</th><th>姓名 / 学号</th><th>活跃时长 / 进入</th><th>报名时间</th><th>来源</th><th>核验</th><th>操作</th>
        </tr></thead>
        <tbody>
          ${
            data.records.length
              ? data.records.map(verifyRowHtml).join('')
              : '<tr><td colspan="8"><span class="acv-note">没有匹配的报名记录。</span></td></tr>'
          }
        </tbody>
      </table></div>
      <div class="acv-pager">
        <button class="btn btn-ghost btn-sm" data-verify-page="${admin.verify.page - 1}" ${
      admin.verify.page <= 1 ? 'disabled' : ''
    }>上一页</button>
        <span>第 ${admin.verify.page} / ${totalPages} 页 · 共 ${data.total} 人</span>
        <button class="btn btn-ghost btn-sm" data-verify-page="${admin.verify.page + 1}" ${
      admin.verify.page >= totalPages ? 'disabled' : ''
    }>下一页</button>
      </div>
      ${serverPlayersPanelHtml(data)}
    `;
    host.querySelectorAll('[data-check-user]').forEach((input) => {
      input.checked = admin.verify.selected.has(input.dataset.checkUser);
      input.addEventListener('change', () => {
        if (input.checked) admin.verify.selected.add(input.dataset.checkUser);
        else admin.verify.selected.delete(input.dataset.checkUser);
      });
    });
    host.querySelector('[data-check-all]')?.addEventListener('change', (event) => {
      const checked = event.target.checked;
      host.querySelectorAll('[data-check-user]').forEach((input) => {
        input.checked = checked;
        if (checked) admin.verify.selected.add(input.dataset.checkUser);
        else admin.verify.selected.delete(input.dataset.checkUser);
      });
    });
    host.querySelectorAll('[data-verify-user]').forEach((button) => {
      button.addEventListener('click', () => verifyUsers([button.dataset.verifyUser], button.dataset.verifyValue));
    });
    host.querySelectorAll('[data-verify-page]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.verify.page = Number(button.dataset.verifyPage);
        loadAdminVerify();
      });
    });
    host.querySelectorAll('[data-bind-player]').forEach((button) => {
      button.addEventListener('click', () => openBindPlayerDialog({
        serverId: button.dataset.serverId,
        serverName: button.dataset.serverName,
        uuid: button.dataset.playerUuid,
        playerName: button.dataset.playerName,
      }));
    });
  }

  function serverPlayersPanelHtml(data) {
    const players = Array.isArray(data.playtimePlayers) ? data.playtimePlayers : [];
    const serverIds = Array.isArray(data.playtimeServerIds) ? data.playtimeServerIds : [];
    if (!serverIds.length) return '';
    const mode = Number(data.minPlaytimeMinutes) > 0 ? 'DURATION' : 'ENTERED';
    const showStatus = true;
    const rows = players
      .map((player) => {
        const bindButton = `<button type="button" class="btn btn-ghost btn-sm"
          data-bind-player
          data-server-id="${esc(player.serverId)}"
          data-server-name="${esc(player.serverName || '')}"
          data-player-uuid="${esc(player.uuid)}"
          data-player-name="${esc(player.playerName || player.sitePlayerName || '')}">
          ${player.siteUsername ? '改绑' : '绑定'}
        </button>`;
        const siteAccount = player.siteUsername
          ? `@${esc(player.siteUsername)} ${bindButton}`
          : `未绑定 ${bindButton}`;
        const status = !player.siteUsername
          ? '<span class="acv-badge">未绑定，不自动加入</span>'
          : player.siteUserStatus && player.siteUserStatus !== 'ACTIVE'
            ? '<span class="acv-badge is-rejected">账号已停用</span>'
            : mode === 'DURATION'
              ? player.playtimeEligible
                ? '<span class="acv-badge is-passed">达标</span>'
                : '<span class="acv-badge is-rejected">未达标</span>'
              : '<span class="acv-badge is-passed">已进入</span>';
        return `
          <tr>
            <td>${esc(player.serverName || player.serverId)}</td>
            <td><strong>${esc(player.playerName || player.sitePlayerName || player.uuid)}</strong></td>
            <td>${siteAccount}</td>
            <td>${esc(millisText(player.activeMillis))}</td>
            <td>${esc(millisText(player.totalMillis))}</td>
            <td>${esc(millisText(player.afkMillis))}</td>
            <td>${player.lastSeenAt ? esc(formatDate(player.lastSeenAt, { time: true })) : '—'}</td>
            ${showStatus ? `<td>${status}</td>` : ''}
          </tr>`;
      })
      .join('');
    return `
      <section class="acv-panel" style="margin-top:16px">
        <div class="acv-panel-head">
          <div>
            <h2>所选服务器玩家在线时长</h2>
            <p>未绑定站点账号或账号已停用的玩家不会自动加入报名。</p>
          </div>
          <span class="acv-badge">${players.length} 人</span>
        </div>
        ${
          players.length
            ? `<div class="acv-table-wrap" style="max-height:360px">
                 <table class="acv-table">
                   <thead><tr>
                     <th>服务器</th><th>玩家</th><th>站点账号</th><th>活跃</th><th>总在线</th><th>挂机</th><th>最后在线</th>
                     ${showStatus ? '<th>状态</th>' : ''}
                   </tr></thead>
                   <tbody>${rows}</tbody>
                 </table>
               </div>`
            : '<p class="acv-note">所选服务器暂无玩家上报记录。</p>'
        }
      </section>`;
  }

  function openBindPlayerDialog(player) {
    const body = `
      <p class="acv-note">服务器玩家：<strong>${esc(player.playerName)}</strong> · ${esc(
        player.serverName || player.serverId
      )}</p>
      <label class="search-box" style="width:100%;max-width:none;margin-top:12px">
        <input type="search" data-bind-search placeholder="搜索用户名 / 昵称 / 姓名 / 学号" />
      </label>
      <div class="acv-bind-results" data-bind-list style="margin-top:12px"><div class="plugin-loading">正在读取用户…</div></div>
      <div class="acv-bind-footer">
        <span data-bind-total></span>
        <div class="acv-row-actions">
          <button type="button" class="btn btn-ghost btn-sm" data-bind-prev>上一页</button>
          <span data-bind-page></span>
          <button type="button" class="btn btn-ghost btn-sm" data-bind-next>下一页</button>
        </div>
      </div>`;
    const dialog = openModal({
      title: '手动绑定站点账号',
      subtitle: '将该服务器玩家绑定到选中的站点账号',
      body,
      wide: true,
    });
    const listHost = dialog.overlay.querySelector('[data-bind-list]');
    const search = dialog.overlay.querySelector('[data-bind-search]');
    const totalEl = dialog.overlay.querySelector('[data-bind-total]');
    const pageEl = dialog.overlay.querySelector('[data-bind-page]');
    const prev = dialog.overlay.querySelector('[data-bind-prev]');
    const next = dialog.overlay.querySelector('[data-bind-next]');
    const state = { keyword: '', page: 1, size: 20, total: 0, pages: 1 };
    let timer = null;
    let requestId = 0;
    const render = (data) => {
      const items = data.items || [];
      state.total = Number(data.total) || 0;
      state.page = Number(data.page) || state.page;
      state.size = Number(data.size) || state.size;
      state.pages = Math.max(1, Math.ceil(state.total / state.size));
      totalEl.textContent = `共 ${state.total} 个账号`;
      pageEl.textContent = `第 ${state.page} / ${state.pages} 页`;
      prev.disabled = state.page <= 1;
      next.disabled = state.page >= state.pages;
      if (!items.length) {
        listHost.innerHTML = '<div class="acv-bind-empty">没有匹配的站点账号。</div>';
        return;
      }
      listHost.innerHTML = `<table class="acv-table" style="min-width:0">
        <thead><tr><th>账号</th><th>姓名 / 学号</th><th>操作</th></tr></thead>
        <tbody>${items
          .map(
            (row) => `
          <tr>
            <td><strong>@${esc(row.username)}</strong><br /><span class="acv-note">${esc(row.nickname || '')}</span></td>
            <td>${esc(row.realName || '—')}<br /><span class="acv-note">${esc(row.studentNo || '')}</span></td>
            <td><button class="btn btn-primary btn-sm" data-bind-user="${esc(row.id)}">绑定</button></td>
          </tr>`
          )
          .join('')}</tbody>
      </table>`;
      listHost.querySelectorAll('[data-bind-user]').forEach((button) => {
        button.addEventListener('click', async () => {
          try {
            await api.post(`${base}/admin/playtime/bind`, {
              serverId: player.serverId,
              uuid: player.uuid,
              userId: button.dataset.bindUser,
            });
            toast('已绑定站点账号', 'success');
            dialog.close();
            await loadAdminVerify();
          } catch (error) {
            toast(error.message || '绑定失败', 'error');
          }
        });
      });
    };
    const load = async () => {
      const current = ++requestId;
      listHost.classList.add('is-loading');
      try {
        const data = await api.get(`${base}/admin/playtime/users`, {
          keyword: state.keyword,
          page: state.page,
          size: state.size,
        });
        if (current !== requestId) return;
        render(data);
      } catch (error) {
        if (current !== requestId) return;
        listHost.innerHTML = `<div class="acv-bind-empty">用户读取失败：${esc(error.message || '未知错误')}</div>`;
      } finally {
        if (current === requestId) listHost.classList.remove('is-loading');
      }
    };
    search.addEventListener('input', () => {
      state.keyword = search.value.trim();
      state.page = 1;
      clearTimeout(timer);
      timer = setTimeout(load, 300);
    });
    prev.addEventListener('click', () => {
      if (state.page <= 1) return;
      state.page -= 1;
      load();
    });
    next.addEventListener('click', () => {
      if (state.page >= state.pages) return;
      state.page += 1;
      load();
    });
    load();
  }

  function verifyRowHtml(row) {
    const check = row.playtimeCheck;
    const playtimeAvailable = row.playtimeAvailable !== false;
    const playtimeText = playtimeAvailable ? millisText(row.playtimeActiveMillis) : '数据不可用';
    const playtimeState =
      !playtimeAvailable || check === 'NONE'
        ? ''
        : check === 'ENTERED'
          ? row.playtimeEligible
            ? '<span class="acv-badge is-passed">已进入</span>'
            : '<span class="acv-badge is-rejected">未进入</span>'
          : row.playtimeEligible
            ? '<span class="acv-badge is-passed">达标</span>'
            : '<span class="acv-badge is-rejected">未达标</span>';
    return `
      <tr>
        <td><input type="checkbox" data-check-user="${esc(row.userId)}" /></td>
        <td><strong>${esc(row.nickname || row.username)}</strong><br /><span class="acv-note">@${esc(
          row.username
        )}</span><br /><span class="acv-note">角色：${esc(
          (Array.isArray(row.playerNames) && row.playerNames.length ? row.playerNames.join('、') : '—')
        )}</span></td>
        <td>${esc(row.realName || '—')}<br /><span class="acv-note">${esc(row.studentNo || '未填写学号')}</span></td>
        <td>${esc(playtimeText)}<br /><span class="acv-note">${playtimeState}</span></td>
        <td>${row.joinedAt ? esc(formatDate(row.joinedAt, { time: true })) : '—'}</td>
        <td>${esc(SOURCE_LABELS[row.source] || row.source || '自助报名')}</td>
        <td>${verifyBadge(row.verify)}${row.verifyNote ? `<br /><span class="acv-note">${esc(row.verifyNote)}</span>` : ''}</td>
        <td><div class="acv-row-actions">
          <button class="btn btn-primary btn-sm" data-verify-user="${esc(row.userId)}" data-verify-value="PASSED">通过</button>
          <button class="btn btn-ghost btn-sm" data-verify-user="${esc(row.userId)}" data-verify-value="REJECTED">拒绝</button>
          <button class="btn btn-ghost btn-sm" data-verify-user="${esc(row.userId)}" data-verify-value="PENDING">待定</button>
        </div></td>
      </tr>`;
  }

  async function verifyUsers(userIds, verify) {
    try {
      const result = await api.post(`${base}/admin/verify`, {
        activityId: admin.verify.activityId,
        userIds,
        verify,
      });
      toast(`已更新 ${result.count || userIds.length} 条核验记录`, 'success');
      admin.verify.selected.clear();
      await loadAdminVerify();
    } catch (error) {
      toast(error.message || '核验失败', 'error');
    }
  }

  // ---------------- 证明导出 ----------------

  async function renderAdminProof() {
    const host = view.querySelector('[data-admin-view]');
    host.innerHTML = '<div class="plugin-loading">正在读取模板与导出记录…</div>';
    try {
      const [settings, exportsData, activities, fixed, stamped] = await Promise.all([
        api.get(`${base}/admin/settings`),
        api.get(`${base}/admin/exports`),
        api.get(`${base}/admin/activities`, { page: 1, size: 200 }),
        api.get(`${base}/admin/fixed`),
        api.get(`${base}/admin/stamped`),
      ]);
      admin.proof.settings = settings;
      admin.proof.exports = exportsData;
      admin.proof.activities = activities.records || [];
      admin.proof.fixed = fixed.items || [];
      admin.proof.fixedGroups = fixed.groups || [];
      admin.proof.stamped = stamped.items || [];
      admin.proof.templatePreview = '';
      if (settings.templateUploaded) {
        try {
          const templatePreview = await api.get(`${base}/admin/template/preview`);
          admin.proof.templatePreview = templatePreview.html || '';
        } catch {
          admin.proof.templatePreview = '';
        }
      }
      if (!admin.proof.selected.size) {
        admin.proof.activities
          .filter((item) => item.stats?.passed > 0)
          .forEach((item) => admin.proof.selected.add(item.id));
      }
      paintAdminProof();
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintAdminProof() {
    const host = view.querySelector('[data-admin-view]');
    const settings = admin.proof.settings || {};
    const exportsData = admin.proof.exports || { items: [] };
    const activities = admin.proof.activities || [];
    const fixed = admin.proof.fixed || [];
    const fixedGroups = admin.proof.fixedGroups || [];
    const templatePreview = admin.proof.templatePreview || '';
    host.innerHTML = `
      <div class="acv-subtabs">
        ${[
          ['generate', '生成证明'],
          ['fixed', `固定人员${fixed.length ? ` ${fixed.length}` : ''}`],
          ['exports', `导出记录${exportsData.items?.length ? ` ${exportsData.items.length}` : ''}`],
          ['stamped', `已盖章 PDF${admin.proof.stamped?.length ? ` ${admin.proof.stamped.length}` : ''}`],
        ]
          .map(
            ([key, label]) =>
              `<button type="button" class="chip ${admin.proof.sub === key ? 'is-active' : ''}" data-proof-tab="${key}">${label}</button>`
          )
          .join('')}
      </div>
      ${admin.proof.sub === 'generate' ? `
      <section class="acv-panel" data-section="generate-template">
        <div class="acv-panel-head">
          <div><h2>证明模板</h2></div>
          <div class="acv-row-actions">
            ${
              settings.templateUploaded
                ? `<button class="btn btn-ghost" data-edit-template>在线编辑模板</button>
                   <button class="btn btn-ghost" data-download-template>下载当前模板</button>`
                : ''
            }
            <button class="btn btn-primary" data-upload-template>上传模板</button>
            <input type="file" accept=".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document" data-template-file hidden />
          </div>
        </div>
        <div class="acv-template">
          <span>${
            settings.templateUploaded
              ? `当前模板：<strong>${esc(settings.templateName)}</strong> · ${(
                  Number(settings.templateSize || 0) / 1024
                ).toFixed(0)} KB · ${esc(formatDate(settings.templateUploadedAt, { time: true }))}`
              : '尚未上传模板，请先上传活动证明 DOCX。'
          }</span>
          <span class="acv-note">当前模板在线预览（占位符保留原样）</span>
        </div>
        ${
          settings.templateUploaded
            ? `<div class="acv-template-preview"><div class="doc-preview">${
                templatePreview || '<p class="preview-empty">模板预览读取失败</p>'
              }</div></div>`
            : ''
        }
      </section>

      <section class="acv-panel">
        <div class="acv-panel-head"><div><h2>导出设置</h2></div></div>
        <div class="acv-form-grid">
          <label class="acv-field is-wide"><span>默认签发单位（支持换行，导出时按最长一行居中）</span><textarea data-setting="defaultIssuer" maxlength="300" rows="2" style="min-height:64px" placeholder="例如 共青团西南科技大学&#10;计算机科学与技术学院分委员会">${esc(
            settings.defaultIssuer || ''
          )}</textarea></label>
          <label class="acv-field"><span>默认编号前缀</span><input type="text" data-setting="defaultProofPrefix" maxlength="30" value="${esc(
            settings.defaultProofPrefix || 'CS'
          )}" /></label>
          <label class="acv-field"><span>默认挂靠单位</span><input type="text" data-setting="defaultAffiliatedUnit" maxlength="80" value="${esc(
            settings.defaultAffiliatedUnit || '计算机科学与技术学院'
          )}" placeholder="例如 计算机科学与技术学院" /></label>
        </div>
        <div class="acv-panel-actions" style="margin-top:18px"><button class="btn btn-ghost" data-save-settings>保存设置</button></div>
      </section>
      ` : ''}
      ${admin.proof.sub === 'fixed' ? `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div><h2>固定参与人员</h2><p>不通过网站报名、但需要出现在证明名单中的人员（如工作人员、外校同学），会随每次导出加入；按部门 / 角色添加的成员会随平台成员增减自动同步。</p></div>
          <div class="acv-row-actions">
            <button class="btn btn-ghost" data-add-fixed-dept>按部门添加</button>
            <button class="btn btn-ghost" data-add-fixed-role>按角色添加</button>
            <button class="btn btn-ghost" data-import-fixed>从现有用户导入</button>
            <button class="btn btn-primary" data-add-fixed>添加固定人员</button>
          </div>
        </div>
        ${
          fixedGroups.length
            ? `<div class="acv-template" style="margin-bottom:12px;align-items:flex-start">
                <div class="filter-chips" style="gap:8px">
                  ${fixedGroups
                    .map(
                      (group) => `
                    <span class="acv-picker-row" style="min-height:34px;padding:4px 8px;gap:8px;width:auto">
                      <span><strong>${esc(group.typeLabel || '分组')}：${esc(group.name || group.targetId)}</strong>
                        <span class="acv-note">${group.memberCount || 0} 人</span></span>
                      <button type="button" class="btn btn-ghost btn-sm" data-delete-fixed-group="${esc(group.id)}">移除</button>
                    </span>`
                    )
                    .join('')}
                </div>
              </div>`
            : ''
        }
        ${
          fixed.length
            ? `<div class="acv-table-wrap"><table class="acv-table" style="min-width:0">
                <thead><tr><th>姓名</th><th>专业班级</th><th>学号</th><th>预计毕业</th><th>操作</th></tr></thead>
                <tbody>${fixed
                  .map(
                    (row) => `
                  <tr>
                    <td>${esc(row.name || row.username || '—')}${
                      row.source === 'GROUP'
                        ? `<br /><span class="acv-note">${esc(row.groupLabel || '部门 / 角色同步')}</span>`
                        : ''
                    }</td>
                    <td>${esc(row.className || '—')}</td>
                    <td><code>${esc(row.studentNo || '—')}</code></td>
                    <td>${esc(row.graduationYear || '—')}</td>
                    <td><div class="acv-row-actions">
                      ${
                        row.source === 'GROUP'
                          ? '<span class="acv-note">随部门 / 角色同步</span>'
                          : `<button class="btn btn-ghost btn-sm" data-edit-fixed="${esc(row.id)}">编辑</button>
                             <button class="btn btn-ghost btn-sm" data-delete-fixed="${esc(row.id)}">删除</button>`
                      }
                    </div></td>
                  </tr>`
                  )
                  .join('')}</tbody>
              </table></div>`
            : '<p class="acv-note">还没有固定参与人员。</p>'
        }
      </section>
      ` : ''}
      ${admin.proof.sub === 'generate' ? `
      <section class="acv-panel" data-section="generate-activity">
        <div class="acv-panel-head">
          <div><h2>生成活动证明</h2><p>可在生成前手动修改人员与正文信息。</p></div>
          <button class="btn btn-primary" data-preview-proof>预览并生成</button>
        </div>
        <div class="acv-form-grid">
          <div class="acv-field is-wide">
            <span>活动（可多选，联动生成）</span>
            <div class="acv-activity-picker">
              ${
                activities.length
                  ? activities
                      .map(
                        (item) => `
                <label class="acv-check-row">
                  <input type="checkbox" data-proof-activity="${esc(item.id)}" ${
                          admin.proof.selected.has(item.id) ? 'checked' : ''
                        } />
                  <span>${esc(item.title)} <span class="acv-note">· ${STATUS_LABELS[item.status] || item.status} · 通过 ${
                          item.stats?.passed || 0
                        } 人</span></span>
                </label>`
                      )
                      .join('')
                  : '<span class="acv-note">还没有活动。</span>'
              }
            </div>
          </div>
          <label class="acv-field"><span>多活动匹配方式</span>
            <select data-proof-mode>
              <option value="any" ${admin.proof.mode === 'any' ? 'selected' : ''}>任一活动通过即可</option>
              <option value="all" ${admin.proof.mode === 'all' ? 'selected' : ''}>需全部活动通过</option>
            </select>
          </label>
        </div>
      </section>
      ` : ''}
      ${admin.proof.sub === 'exports' ? `
      <section class="acv-panel">
        <div class="acv-panel-head"><div><h2>导出记录</h2></div></div>
        ${
          exportsData.items?.length
            ? `<div class="acv-table-wrap"><table class="acv-table">
                <thead><tr><th>时间</th><th>活动</th><th>人数</th><th>文件</th><th>操作</th></tr></thead>
                <tbody>${exportsData.items
                  .map(
                    (row) => `
                  <tr>
                    <td>${esc(formatDate(row.createdAt, { time: true }))}</td>
                    <td>${esc((row.activityTitles || []).join('、'))}</td>
                    <td>${row.count}${row.excludedCount ? ` <span class="acv-note">（排除 ${row.excludedCount}）</span>` : ''}</td>
                    <td><code>${esc(row.filename)}</code></td>
                    <td><div class="acv-row-actions">
                      <button class="btn btn-ghost btn-sm" data-download-export="${esc(row.id)}" data-download-name="${esc(row.filename)}">下载</button>
                      <button class="btn btn-ghost btn-sm" data-notify-export="${esc(row.id)}">发送核对通知</button>
                      <button class="btn btn-ghost btn-sm" data-delete-export="${esc(row.id)}">删除</button>
                    </div></td>
                  </tr>`
                  )
                  .join('')}</tbody>
              </table></div>`
            : '<p class="acv-note">还没有导出记录。</p>'
        }
      </section>
      ` : ''}
      ${admin.proof.sub === 'stamped' ? `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div><h2>已盖章 PDF</h2><p>未选择参与名单时向全体登录用户公开。</p></div>
          <button class="btn btn-primary" data-upload-stamped>上传盖章 PDF</button>
        </div>
        ${
          admin.proof.stamped?.length
            ? `<div class="acv-table-wrap"><table class="acv-table">
                <thead><tr><th>证明</th><th>来源</th><th>人数</th><th>上传时间</th><th>操作</th></tr></thead>
                <tbody>${admin.proof.stamped
                  .map(
                    (row) => `
                  <tr>
                    <td><strong>${esc(row.title || row.filename)}</strong><br /><span class="acv-note">${esc(
                      row.filename || ''
                    )}</span></td>
                    <td>${row.source === 'EXPORT' ? '导出记录' : '手动选择'}</td>
                    <td>${row.publicAll ? '<span class="acv-badge is-passed">全体用户公开</span>' : row.participantCount || 0}</td>
                    <td>${row.uploadedAt ? esc(formatDate(row.uploadedAt, { time: true })) : '—'}</td>
                    <td><div class="acv-row-actions">
                      <button class="btn btn-ghost btn-sm" data-download-stamped-admin="${esc(row.id)}" data-download-name="${esc(row.filename || '盖章证明.pdf')}">下载</button>
                      <button class="btn btn-ghost btn-sm" data-edit-stamped="${esc(row.id)}">编辑</button>
                      <button class="btn btn-ghost btn-sm" data-notify-stamped="${esc(row.id)}">发送发放通知</button>
                      <button class="btn btn-ghost btn-sm" data-delete-stamped="${esc(row.id)}">删除</button>
                    </div></td>
                  </tr>`
                  )
                  .join('')}</tbody>
              </table></div>`
            : '<p class="acv-note">还没有上传盖章文件。</p>'
        }
      </section>
      ` : ''}
    `;
    const generateActivity = host.querySelector('[data-section="generate-activity"]');
    const generateTemplate = host.querySelector('[data-section="generate-template"]');
    if (generateActivity && generateTemplate) {
      generateTemplate.parentNode.insertBefore(generateActivity, generateTemplate);
    }
    host.querySelectorAll('[data-proof-tab]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.proof.sub = button.dataset.proofTab;
        paintAdminProof();
      });
    });
    bindAdminProof();
  }

  function bindAdminProof() {
    const host = view.querySelector('[data-admin-view]');
    const fileInput = host.querySelector('[data-template-file]');
    host.querySelector('[data-upload-template]')?.addEventListener('click', () => fileInput?.click());
    fileInput?.addEventListener('change', async () => {
      const file = fileInput.files?.[0];
      if (!file) return;
      try {
        await api.upload(
          `${base}/admin/template?name=${encodeURIComponent(file.name)}`,
          file,
          'application/octet-stream'
        );
        toast('模板已上传', 'success');
        await renderAdminProof();
      } catch (error) {
        toast(error.message || '模板上传失败', 'error');
      } finally {
        fileInput.value = '';
      }
    });
    host.querySelector('[data-download-template]')?.addEventListener('click', async () => {
      try {
        const name = admin.proof.settings?.templateName || 'template.docx';
        await download(raw(`${base}/admin/template/download`), name);
      } catch (error) {
        toast(error.message || '模板下载失败', 'error');
      }
    });
    host.querySelector('[data-edit-template]')?.addEventListener('click', () => openTemplateEditor());
    host.querySelector('[data-save-settings]')?.addEventListener('click', async () => {
      const body = {};
      host.querySelectorAll('[data-setting]').forEach((input) => {
        body[input.dataset.setting] = input.value.trim();
      });
      try {
        await api.post(`${base}/admin/settings`, body);
        toast('设置已保存', 'success');
        admin.proof.settings = await api.get(`${base}/admin/settings`);
      } catch (error) {
        toast(error.message || '保存失败', 'error');
      }
    });
    host.querySelector('[data-add-fixed]')?.addEventListener('click', () => openFixedEditor(null));
    host.querySelector('[data-add-fixed-dept]')?.addEventListener('click', () => openFixedGroupPicker('DEPT'));
    host.querySelector('[data-add-fixed-role]')?.addEventListener('click', () => openFixedGroupPicker('ROLE'));
    host.querySelectorAll('[data-delete-fixed-group]').forEach((button) => {
      button.addEventListener('click', async () => {
        const ok = await confirm({
          title: '移除固定分组',
          message: '移除后该部门 / 角色的成员将不再自动加入固定参与人员名单。',
          confirmText: '移除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.post(`${base}/admin/fixed/groups/delete`, { id: button.dataset.deleteFixedGroup });
          toast('固定分组已移除', 'success');
          await renderAdminProof();
        } catch (error) {
          toast(error.message || '移除失败', 'error');
        }
      });
    });
    host.querySelector('[data-upload-stamped]')?.addEventListener('click', () => openStampedUpload());
    host.querySelectorAll('[data-download-stamped-admin]').forEach((button) => {
      button.addEventListener('click', async () => {
        try {
          await download(
            raw(`${base}/admin/stamped/download?id=${encodeURIComponent(button.dataset.downloadStampedAdmin)}`),
            button.dataset.downloadName || '盖章证明.pdf'
          );
        } catch (error) {
          toast(error.message || '下载失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-edit-stamped]').forEach((button) => {
      button.addEventListener('click', () => {
        const row = (admin.proof.stamped || []).find((item) => item.id === button.dataset.editStamped);
        if (row) openStampedUpload(row);
      });
    });
    host.querySelectorAll('[data-notify-export]').forEach((button) => {
      button.addEventListener('click', async () => {
        const choice = await confirmActivityNotify(
          '手动发送活动证明信息核对通知',
          '将向该导出名单内的站点成员发送活动证明信息核对通知，并附带本次生成的活动证明文件，是否发送？'
        );
        if (!choice) return;
        try {
          const result = await api.post(`${base}/admin/notify/proof-info`, {
            exportId: button.dataset.notifyExport,
          });
          toast(
            result?.recipients
              ? `活动证明信息核对通知已发送给 ${result.recipients} 位成员`
              : '活动证明信息核对通知已发送',
            'success'
          );
        } catch (error) {
          toast(error.message || '发送失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-notify-stamped]').forEach((button) => {
      button.addEventListener('click', async () => {
        const choice = await confirmActivityNotify(
          '手动发送活动证明发放通知',
          '将向该证明名单内的站点成员发送活动证明发放通知，并附带已盖章证明文件，是否发送？'
        );
        if (!choice) return;
        try {
          const result = await api.post(`${base}/admin/notify/proof-issued`, {
            stampedId: button.dataset.notifyStamped,
          });
          toast(
            result?.recipients
              ? `活动证明发放通知已发送给 ${result.recipients} 位成员`
              : '活动证明发放通知已发送',
            'success'
          );
        } catch (error) {
          toast(error.message || '发送失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-delete-stamped]').forEach((button) => {
      button.addEventListener('click', async () => {
        const ok = await confirm({
          title: '删除盖章文件',
          message: '删除后参与者将无法再下载，操作不可撤销。',
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.post(`${base}/admin/stamped/delete`, { id: button.dataset.deleteStamped });
          toast('盖章文件已删除', 'success');
          await renderAdminProof();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
    host.querySelector('[data-import-fixed]')?.addEventListener('click', () => openFixedImport());
    host.querySelectorAll('[data-edit-fixed]').forEach((button) => {
      button.addEventListener('click', () => {
        const row = (admin.proof.fixed || []).find((item) => item.id === button.dataset.editFixed);
        openFixedEditor(row || null);
      });
    });
    host.querySelectorAll('[data-delete-fixed]').forEach((button) => {
      button.addEventListener('click', async () => {
        const ok = await confirm({
          title: '删除固定参与人员',
          message: '删除后此人将不再出现在后续导出的证明名单中。',
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.post(`${base}/admin/fixed/delete`, { id: button.dataset.deleteFixed });
          toast('已删除', 'success');
          await renderAdminProof();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-proof-activity]').forEach((input) => {
      input.addEventListener('change', () => {
        if (input.checked) admin.proof.selected.add(input.dataset.proofActivity);
        else admin.proof.selected.delete(input.dataset.proofActivity);
      });
    });
    host.querySelector('[data-proof-mode]')?.addEventListener('change', (event) => {
      admin.proof.mode = event.target.value;
    });
    host.querySelector('[data-preview-proof]')?.addEventListener('click', async () => {
      const ids = [...admin.proof.selected];
      if (!ids.length) return toast('请先选择活动', 'info');
      if (!admin.proof.settings?.templateUploaded) return toast('请先上传证明模板', 'error');
      try {
        const preview = await api.get(`${base}/admin/export/preview`, {
          activityIds: ids.join(','),
          mode: admin.proof.mode,
        });
        if (Array.isArray(preview.verifiedActivities) && preview.verifiedActivities.length) {
          toast(`已先完成在线时长核验：${preview.verifiedActivities.join('、')}`, 'info');
        }
        openProofEditor(preview);
      } catch (error) {
        toast(error.message || '预览失败', 'error');
      }
    });
    host.querySelectorAll('[data-delete-export]').forEach((button) => {
      button.addEventListener('click', async () => {
        const ok = await confirm({
          title: '删除导出记录',
          message: '将同时删除服务器上的证明文件，操作不可撤销。',
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.post(`${base}/admin/export/delete`, { id: button.dataset.deleteExport });
          toast('导出记录已删除', 'success');
          await renderAdminProof();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
    host.querySelectorAll('[data-download-export]').forEach((button) => {
      button.addEventListener('click', async () => {
        try {
          await download(
            raw(`${base}/admin/export/download?id=${encodeURIComponent(button.dataset.downloadExport)}`),
            button.dataset.downloadName || '活动证明.docx'
          );
        } catch (error) {
          toast(error.message || '下载失败', 'error');
        }
      });
    });
  }

  // ---------------- 在线模板编辑 ----------------

  async function openTemplateEditor() {
    let paragraphs = [];
    try {
      paragraphs = await api.get(`${base}/admin/template/paragraphs`);
    } catch (error) {
      toast(error.message || '模板读取失败', 'error');
      return;
    }
    const body = `
      <p class="acv-note">占位符保留原样即可在导出时替换。</p>
      <div class="acv-paragraphs">
        ${paragraphs
          .map(
            (row) => `
          <label class="acv-field">
            <span>段落 ${row.index + 1}</span>
            <textarea data-paragraph="${row.index}" rows="2">${esc(row.text)}</textarea>
          </label>`
          )
          .join('')}
      </div>
    `;
    const dialog = openModal({
      title: '在线编辑模板',
      subtitle: '保存后会立即替换当前模板的正文文字',
      body,
      wide: true,
      actions: [
        {
          label: '保存模板',
          className: 'btn-primary',
          onClick: async (close) => {
            const rows = [...dialog.overlay.querySelectorAll('[data-paragraph]')].map((input) => ({
              index: Number(input.dataset.paragraph),
              text: input.value,
            }));
            try {
              await api.post(`${base}/admin/template/paragraphs`, { paragraphs: rows });
              toast('模板已更新', 'success');
              close();
            } catch (error) {
              toast(error.message || '模板保存失败', 'error');
            }
          },
        },
      ],
    });
  }

  // ---------------- 固定参与人员编辑 ----------------

  async function openFixedGroupPicker(type) {
    const isRole = type === 'ROLE';
    let data;
    try {
      data = await api.get(`${base}/admin/fixed/groups/options`);
    } catch (error) {
      toast(error.message || '读取部门 / 角色失败', 'error');
      return;
    }
    const items = isRole ? data.roles || [] : data.departments || [];
    const selected = new Set();
    const body = `
      <p class="acv-note">${
        isRole
          ? '选择平台角色后，当前及后续加入该角色的成员会自动加入固定参与人员名单；成员移出角色时同步移除。'
          : '选择平台部门后，当前及后续加入该部门的成员会自动加入固定参与人员名单；成员移出部门时同步移除。'
      }</p>
      <label class="search-box" style="width:100%;max-width:none;margin-bottom:10px">
        <input type="search" data-group-search placeholder="搜索${isRole ? '角色' : '部门'}名称" />
      </label>
      <div data-group-list style="max-height:360px;overflow:auto"></div>
    `;
    const dialog = openModal({
      title: isRole ? '按角色添加固定人员' : '按部门添加固定人员',
      subtitle: '可多选，添加后名单会随平台成员增减自动同步',
      body,
      wide: true,
      actions: [
        {
          label: '添加所选',
          className: 'btn-primary',
          onClick: async (close) => {
            if (!selected.size) {
              toast(`请选择要添加的${isRole ? '角色' : '部门'}`, 'info');
              return;
            }
            try {
              for (const targetId of selected) {
                await api.post(`${base}/admin/fixed/groups/save`, { type, targetId });
              }
              toast(`已添加 ${selected.size} 个${isRole ? '角色' : '部门'}分组`, 'success');
              close();
              await renderAdminProof();
            } catch (error) {
              toast(error.message || '添加失败', 'error');
            }
          },
        },
      ],
    });
    const listHost = dialog.overlay.querySelector('[data-group-list]');
    const search = dialog.overlay.querySelector('[data-group-search]');
    const paint = () => {
      const keyword = search.value.trim().toLowerCase();
      const filtered = items.filter((item) =>
        !keyword
          ? true
          : `${item.name || ''} ${item.code || ''} ${item.id || ''}`.toLowerCase().includes(keyword)
      );
      listHost.innerHTML = filtered.length
        ? filtered
            .map(
              (item) => `
            <label class="acv-check-row" style="margin-bottom:6px;${
              item.added ? 'opacity:.65;cursor:not-allowed' : 'cursor:pointer'
            }">
              <input type="checkbox" data-fixed-group-option="${esc(item.id)}" ${
                selected.has(String(item.id)) ? 'checked' : ''
              } ${item.added ? 'disabled' : ''} />
              <span><strong>${esc(item.name || item.id)}</strong>
                <span class="acv-note">${item.memberCount || 0} 人${
                  item.code ? ` · ${esc(item.code)}` : ''
                }</span>
                ${item.added ? '<span class="acv-badge is-passed">已添加</span>' : ''}</span>
            </label>`
            )
            .join('')
        : `<p class="acv-note">没有匹配的${isRole ? '角色' : '部门'}。</p>`;
      listHost.querySelectorAll('[data-fixed-group-option]').forEach((input) => {
        input.addEventListener('change', () => {
          if (input.checked) selected.add(input.dataset.fixedGroupOption);
          else selected.delete(input.dataset.fixedGroupOption);
        });
      });
    };
    search.addEventListener('input', paint);
    paint();
  }

  function openFixedEditor(row) {
    const value = (key) => esc(row?.[key] ?? '');
    const body = `
      <div class="acv-form-grid">
        <label class="acv-field"><span>姓名 *</span><input type="text" data-fixed="name" maxlength="40" value="${value(
          'name'
        )}" /></label>
        <label class="acv-field"><span>专业班级 *</span><input type="text" data-fixed="className" maxlength="80" value="${value(
          'className'
        )}" placeholder="例如 计科2301" /></label>
        <label class="acv-field"><span>学号 *（51 + 4 位入学年份 + 4 位数字）</span><input type="text" data-fixed="studentNo" maxlength="10" value="${value(
          'studentNo'
        )}" placeholder="例如 5120241234" /></label>
        <label class="acv-field"><span>预计毕业年份</span><input type="number" data-fixed="graduationYear" min="2000" max="2100" value="${value(
          'graduationYear'
        )}" /></label>
        <label class="acv-field"><span>学院</span><input type="text" data-fixed="college" maxlength="80" value="${value(
          'college'
        )}" /></label>
        <label class="acv-field"><span>专业</span><input type="text" data-fixed="major" maxlength="80" value="${value(
          'major'
        )}" /></label>
      </div>
      <p class="acv-note">大四及已毕业同学会被自动排除。</p>
    `;
    const dialog = openModal({
      title: row ? '编辑固定参与人员' : '添加固定参与人员',
      body,
      wide: true,
      actions: [
        {
          label: '保存',
          className: 'btn-primary',
          onClick: async (close) => {
            const data = {};
            dialog.overlay.querySelectorAll('[data-fixed]').forEach((input) => {
              data[input.dataset.fixed] =
                input.type === 'number' ? Number(input.value) : input.value.trim();
            });
            if (row) data.id = row.id;
            try {
              await api.post(`${base}/admin/fixed/save`, data);
              toast('固定人员已保存', 'success');
              close();
              await renderAdminProof();
            } catch (error) {
              toast(error.message || '保存失败', 'error');
            }
          },
        },
      ],
    });
  }

  function openStampedUpload(existing = null) {
    const editing = Boolean(existing);
    const exportsItems = admin.proof.exports?.items || [];
    let users = [];
    const selectedUsers = new Set(
      Array.isArray(existing?.participantIds) ? existing.participantIds.map(String) : []
    );
    const body = `
      <div class="acv-form-grid">
        <label class="acv-field is-wide"><span>匹配方式</span>
          <select data-stamped-source>
            <option value="EXPORT" ${existing?.source !== 'MANUAL' ? 'selected' : ''}>根据导出记录，自动匹配参与名单</option>
            <option value="MANUAL" ${existing?.source === 'MANUAL' ? 'selected' : ''}>独立上传，手动选择参与名单</option>
          </select>
        </label>
        <label class="acv-field is-wide" data-stamped-export-box><span>导出记录</span>
          <select data-stamped-export>
            ${
              exportsItems.length
                ? exportsItems
                    .map(
                      (row) =>
                        `<option value="${esc(row.id)}" ${existing?.exportId === row.id ? 'selected' : ''}>${esc(
                          (row.activityTitles || []).join('、') || row.filename
                        )} · ${row.count} 人 · ${esc(formatDate(row.createdAt, { time: true }))}</option>`
                    )
                    .join('')
                : '<option value="">还没有导出记录</option>'
            }
          </select>
        </label>
        <div class="acv-field is-wide" data-stamped-manual-box hidden>
          <span>参与名单</span>
          <div class="acv-picker-row">
            <span data-stamped-selection>尚未选择参与人员</span>
            <button type="button" class="btn btn-ghost btn-sm" data-pick-users>选择参与名单</button>
          </div>
        </div>
        <label class="acv-field"><span>证明标题（可选）</span><input type="text" data-stamped-title maxlength="100" value="${esc(
          existing?.title || ''
        )}" placeholder="例如：星空社秋季建筑大赛活动证明" /></label>
        <div class="acv-field"><span>盖章 PDF ${editing ? '（可选替换）' : '*'}</span>
          <span class="acv-file-picker" data-file-picker>
            <button type="button" class="btn btn-ghost btn-sm" data-pick-file>${
              editing ? '选择新 PDF' : '选择 PDF'
            }</button>
            <span class="acv-file-name" data-file-name>${esc(
              editing ? existing?.filename || '未选择文件' : '未选择文件'
            )}</span>
            <input type="file" accept=".pdf,application/pdf" data-stamped-file hidden />
          </span>
        </div>
      </div>
      <p class="acv-note">${
        editing
          ? '不选择新 PDF 时保留原文件，选择新 PDF 将直接替换盖章文件。'
          : '参与名单内的用户登录后在「我的活动 → 已盖章证明」中下载。'
      }</p>
    `;
    const dialog = openModal({
      title: editing ? '编辑盖章 PDF' : '上传盖章 PDF',
      subtitle: editing ? '修改证明信息、参与名单或替换已上传的 PDF 文件' : '按导出记录自动匹配，或手动选择参与名单',
      body,
      wide: true,
      actions: [
        {
          label: editing ? '保存修改' : '上传',
          className: 'btn-primary',
          onClick: async (close) => {
            const fileInput = dialog.overlay.querySelector('[data-stamped-file]');
            const file = fileInput.files?.[0];
            if (!editing && !file) return toast('请选择 PDF 文件', 'error');
            const source = dialog.overlay.querySelector('[data-stamped-source]').value;
            const title = dialog.overlay.querySelector('[data-stamped-title]').value.trim();
            const payload = { source, title };
            if (source === 'EXPORT') {
              const exportId = dialog.overlay.querySelector('[data-stamped-export]').value;
              if (!exportId) return toast('请选择导出记录', 'error');
              payload.exportId = exportId;
            } else {
              payload.userIds = [...selectedUsers];
            }
            if (editing) {
              try {
                await api.post(`${base}/admin/stamped/update`, { id: existing.id, ...payload });
                if (file) {
                  await api.upload(
                    `${base}/admin/stamped/replace?id=${encodeURIComponent(existing.id)}&name=${encodeURIComponent(
                      file.name
                    )}`,
                    file,
                    'application/pdf'
                  );
                }
                toast(file ? '盖章文件与信息已更新' : '盖章文件信息已更新', 'success');
                close();
                await renderAdminProof();
              } catch (error) {
                toast(error.message || '保存失败', 'error');
              }
              return;
            }
            const notifyChoice = await confirmActivityNotify(
              '发送活动证明发放通知',
              '盖章活动证明将上传并发放，是否向名单内的站点成员发送活动证明发放通知？'
            );
            if (notifyChoice === null) return;
            const notify = notifyChoice;
            try {
              const prepared = await api.post(`${base}/admin/stamped/prepare`, payload);
              await api.upload(
                `${base}/admin/stamped/upload?id=${encodeURIComponent(prepared.id)}&name=${encodeURIComponent(
                  file.name
                )}&notify=${notify ? '1' : '0'}`,
                file,
                'application/pdf'
              );
              toast('盖章文件已上传', 'success');
              close();
              await renderAdminProof();
            } catch (error) {
              toast(error.message || '上传失败', 'error');
            }
          },
        },
      ],
    });
    const sourceSelect = dialog.overlay.querySelector('[data-stamped-source]');
    const exportBox = dialog.overlay.querySelector('[data-stamped-export-box]');
    const manualBox = dialog.overlay.querySelector('[data-stamped-manual-box]');
    const selectionText = dialog.overlay.querySelector('[data-stamped-selection]');
    const fileInput = dialog.overlay.querySelector('[data-stamped-file]');
    const filePicker = dialog.overlay.querySelector('[data-file-picker]');
    const fileName = dialog.overlay.querySelector('[data-file-name]');

    const updateSelection = () => {
      const chosen = users.filter((row) => selectedUsers.has(row.userId));
      selectionText.textContent = chosen.length
        ? `已选择 ${chosen.length} 人：${chosen
            .slice(0, 3)
            .map((row) => row.realName || row.username)
            .join('、')}${chosen.length > 3 ? ' 等' : ''}`
        : sourceSelect.value === 'MANUAL'
          ? '未选择参与名单（全体用户公开）'
          : '尚未选择参与人员';
    };
    const loadUsers = async () => {
      if (users.length) return;
      const data = await api.get(`${base}/admin/identities`, { page: 1, size: 200 });
      users = (data.records || []).filter((row) => row.studentNo && row.realName);
    };
    const openUserPicker = async () => {
      try {
        await loadUsers();
      } catch (error) {
        toast(error.message || '用户读取失败', 'error');
        return;
      }
      const temp = new Set(selectedUsers);
      const pickerBody = `
        <label class="search-box" style="width:100%;max-width:none;margin-bottom:10px">
          <input type="search" data-picker-search placeholder="搜索姓名 / 用户名 / 学号" />
        </label>
        <div data-picker-list style="max-height:320px;overflow:auto"></div>
      `;
      const picker = openModal({
        title: '选择参与名单',
        subtitle: '可多选，确定后返回上传窗口',
        body: pickerBody,
        wide: true,
        actions: [
          {
            label: '确定',
            className: 'btn-primary',
            onClick: (close) => {
              selectedUsers.clear();
              temp.forEach((id) => selectedUsers.add(id));
              updateSelection();
              close();
            },
          },
        ],
      });
      const listHost = picker.overlay.querySelector('[data-picker-list]');
      const search = picker.overlay.querySelector('[data-picker-search]');
      const paint = () => {
        const keyword = search.value.trim().toLowerCase();
        const filtered = users.filter((row) =>
          !keyword
            ? true
            : `${row.realName} ${row.username} ${row.studentNo} ${row.className}`
                .toLowerCase()
                .includes(keyword)
        );
        listHost.innerHTML = filtered.length
          ? filtered
              .map(
                (row) => `
            <label class="acv-check-row" style="margin-bottom:6px">
              <input type="checkbox" data-picker-user="${esc(row.userId)}" ${
                  temp.has(row.userId) ? 'checked' : ''
                } />
              <span>${esc(row.realName)} · ${esc(row.className || '—')} · ${esc(
                  row.studentNo
                )} <span class="acv-note">@${esc(row.username)}</span></span>
            </label>`
              )
              .join('')
          : '<p class="acv-note">没有匹配的用户。</p>';
        listHost.querySelectorAll('[data-picker-user]').forEach((input) => {
          input.addEventListener('change', () => {
            if (input.checked) temp.add(input.dataset.pickerUser);
            else temp.delete(input.dataset.pickerUser);
          });
        });
      };
      search.addEventListener('input', paint);
      paint();
    };

    const syncSource = () => {
      const manual = sourceSelect.value === 'MANUAL';
      exportBox.hidden = manual;
      manualBox.hidden = !manual;
      if (manual && !users.length) {
        loadUsers()
          .then(updateSelection)
          .catch((error) => toast(error.message || '用户读取失败', 'error'));
      } else {
        updateSelection();
      }
    };
    sourceSelect.addEventListener('change', syncSource);
    syncSource();
    manualBox.querySelector('[data-pick-users]').addEventListener('click', openUserPicker);
    filePicker.addEventListener('click', () => fileInput.click());
    fileInput.addEventListener('change', () => {
      const file = fileInput.files?.[0];
      fileName.textContent = file ? file.name : editing ? existing?.filename || '未选择文件' : '未选择文件';
    });
  }

  async function openFixedImport() {
    const body = `
      <p class="acv-note">仅列出已填写姓名与学号的用户。</p>
      <label class="search-box" style="width:100%;max-width:none;margin-bottom:10px">
        <input type="search" data-import-search placeholder="搜索用户名 / 姓名 / 学号 / 班级" />
      </label>
      <div data-import-list><div class="plugin-loading">正在读取用户…</div></div>
    `;
    const dialog = openModal({
      title: '从现有用户导入',
      subtitle: '仅列出已填写姓名与学号的用户',
      body,
      wide: true,
    });
    const listHost = dialog.overlay.querySelector('[data-import-list]');
    const search = dialog.overlay.querySelector('[data-import-search]');
    let timer = null;
    const load = async () => {
      listHost.innerHTML = '<div class="plugin-loading">正在读取用户…</div>';
      try {
        const data = await api.get(`${base}/admin/fixed/candidates`, { keyword: search.value.trim() });
        if (!data.items.length) {
          listHost.innerHTML = '<p class="acv-note">没有可导入的用户（可能已全部加入固定名单）。</p>';
          return;
        }
        listHost.innerHTML = `<div class="acv-table-wrap"><table class="acv-table" style="min-width:0">
          <thead><tr><th>用户</th><th>姓名</th><th>专业班级</th><th>学号</th><th>操作</th></tr></thead>
          <tbody>${data.items
            .map(
              (row) => `
            <tr>
              <td>@${esc(row.username)}</td>
              <td>${esc(row.realName)}</td>
              <td>${esc(row.className || '—')}</td>
              <td><code>${esc(row.studentNo)}</code></td>
              <td><button class="btn btn-primary btn-sm" data-import-user="${esc(row.studentNo)}">导入</button></td>
            </tr>`
            )
            .join('')}</tbody>
        </table></div>`;
        listHost.querySelectorAll('[data-import-user]').forEach((button) => {
          button.addEventListener('click', async () => {
            const row = data.items.find((item) => item.studentNo === button.dataset.importUser);
            if (!row) return;
            try {
              await api.post(`${base}/admin/fixed/save`, {
                name: row.realName,
                className: row.className,
                studentNo: row.studentNo,
                college: row.college,
                major: row.major,
                graduationYear: row.graduationYear,
              });
              toast('已加入固定参与人员', 'success');
              dialog.close();
              await renderAdminProof();
            } catch (error) {
              toast(error.message || '导入失败', 'error');
            }
          });
        });
      } catch (error) {
        listHost.innerHTML = `<p class="acv-note">用户读取失败：${esc(error.message || '未知错误')}</p>`;
      }
    };
    search.addEventListener('input', () => {
      clearTimeout(timer);
      timer = setTimeout(load, 300);
    });
    await load();
  }

  // ---------------- 证明预览与手动修改 ----------------

  function parseProofDateInput(raw) {
    const text = String(raw || '').trim();
    if (!text) return { error: 'empty' };
    const match = text.match(/^(\d{4})\s*(?:年|[-/.])\s*(\d{1,2})\s*(?:月|[-/.])\s*(\d{1,2})\s*日?$/);
    if (!match) return { error: 'format' };
    const year = Number(match[1]);
    const month = Number(match[2]);
    const day = Number(match[3]);
    const date = new Date(year, month - 1, day);
    if (date.getFullYear() !== year || date.getMonth() !== month - 1 || date.getDate() !== day) {
      return { error: 'invalid' };
    }
    return {
      value: `${String(year).padStart(4, '0')}年${String(month).padStart(2, '0')}月${String(day).padStart(2, '0')}日`,
      date,
    };
  }

  function normalizeProofEditorDates(doc) {
    const issueDate = parseProofDateInput(doc.issueDate);
    if (issueDate.error) {
      return issueDate.error === 'empty'
        ? '请填写签发日期'
        : '签发日期格式不正确，请使用 YYYY年MM月DD日';
    }
    doc.issueDate = issueDate.value;
    if (doc.dateMode === 'range') {
      const start = parseProofDateInput(doc.activityDateStart);
      const end = parseProofDateInput(doc.activityDateEnd);
      if (start.error || end.error) {
        return '正文日期范围格式不正确，请使用 YYYY年MM月DD日';
      }
      if (end.date < start.date) {
        return '正文日期范围的开始日期不能晚于结束日期';
      }
      doc.activityDateStart = start.value;
      doc.activityDateEnd = end.value;
    } else {
      const single = parseProofDateInput(doc.activityDateSingle);
      if (single.error) {
        return '正文日期格式不正确，请使用 YYYY年MM月DD日';
      }
      doc.activityDateSingle = single.value;
    }
    return '';
  }

  function openProofEditor(preview) {
    const defaults = preview.defaults || {};
    const rows = (preview.eligible || []).map((row) => ({
      userId: row.userId || '',
      realName: row.realName || '',
      className: row.className || '',
      studentNo: row.studentNo || '',
      college: row.college || '',
      major: row.major || '',
      graduationYear: row.graduationYear || '',
    }));
    const body = `
      <div class="acv-form-grid">
        <label class="acv-field"><span>证明编号</span><input type="text" data-doc="proofNo" maxlength="40" value="${esc(
          defaults.proofNo || ''
        )}" /></label>
        <label class="acv-field"><span>签发日期</span><input type="text" data-doc="issueDate" maxlength="30" value="${esc(
          defaults.issueDate || ''
        )}" /></label>
        <label class="acv-field is-wide"><span>正文活动日期方式</span>
          <select data-doc="dateMode">
            <option value="single" ${
              (defaults.dateMode || 'single') === 'single' ? 'selected' : ''
            }>单日期（于XXXX年XX月XX日）</option>
            <option value="range" ${
              defaults.dateMode === 'range' ? 'selected' : ''
            }>日期范围（于XXXX年XX月XX日 至 XXXX年XX月XX日）</option>
          </select>
        </label>
        <div class="acv-field is-wide" data-date-single>
          <span>正文日期（单日期，默认读取活动日期，可自定义）</span>
          <input type="text" data-doc="activityDateSingle" maxlength="80" value="${esc(
            defaults.activityDateSingle || ''
          )}" placeholder="例如 2026年12月05日" />
        </div>
        <div class="acv-field is-wide" data-date-range hidden>
          <span>正文日期范围（默认读取活动日期，可自定义）</span>
          <div class="acv-time-pair">
            <input type="text" data-doc="activityDateStart" maxlength="80" value="${esc(
              defaults.activityDateStart || defaults.activityDateSingle || ''
            )}" placeholder="开始日期，例如 2026年12月05日" />
            <span style="color:var(--muted);flex:0 0 auto">至</span>
            <input type="text" data-doc="activityDateEnd" maxlength="80" value="${esc(
              defaults.activityDateEnd || ''
            )}" placeholder="结束日期，例如 2026年12月06日" />
          </div>
        </div>
        <label class="acv-field is-wide"><span>签发单位（支持换行，导出时按最长一行居中）</span><textarea data-doc="issuer" maxlength="300" rows="3" style="min-height:78px">${esc(
          defaults.issuer || ''
        )}</textarea></label>
        <label class="acv-field is-wide"><span>挂靠单位</span><input type="text" data-doc="affiliatedUnit" maxlength="80" value="${esc(
          defaults.affiliatedUnit || ''
        )}" placeholder="例如 计算机科学与技术学院" /></label>
        <label class="acv-field is-wide"><span>正文中的活动名称（多活动用顿号分隔）</span><input type="text" data-doc="activityText" maxlength="300" value="${esc(
          defaults.activityText || ''
        )}" /></label>
      </div>
      <div class="acv-panel-head" style="margin:6px 0 8px">
        <div><h3 class="acv-note">参与者名单（可直接修改、删除或在末尾添加）</h3></div>
        <div class="acv-row-actions">
          <span class="acv-note">共 ${rows.length} 人</span>
          <button class="btn btn-ghost btn-sm" data-add-proof-row>添加一行</button>
        </div>
      </div>
      <div class="acv-table-wrap"><table class="acv-table" style="min-width:0">
        <thead><tr><th>姓名</th><th>专业班级</th><th>学号</th><th>操作</th></tr></thead>
        <tbody data-proof-rows>${rows.map(proofRowEditor).join('')}</tbody>
      </table></div>
      ${
        preview.excluded?.length
          ? `<p class="acv-note">已自动排除 ${preview.excluded.length} 人：${preview.excluded
              .map((row) => `${esc(row.realName || row.username)}（${esc(row.reason)}）`)
              .join('、')}</p>`
          : ''
      }
    `;
    const dialog = openModal({
      title: '预览并修改证明',
      subtitle: '确认后生成一份包含全部参与者的 DOCX',
      body,
      wide: true,
      actions: [
        {
          label: '确认生成并下载',
          className: 'btn-primary',
          onClick: async (close) => {
            const doc = {};
            dialog.overlay.querySelectorAll('[data-doc]').forEach((input) => {
              doc[input.dataset.doc] = input.value.trim();
            });
            const dateError = normalizeProofEditorDates(doc);
            if (dateError) {
              toast(dateError, 'error');
              return;
            }
            const editedRows = [...dialog.overlay.querySelectorAll('[data-proof-row]')].map((tr) => ({
              userId: tr.dataset.userId || '',
              realName: tr.querySelector('[data-row-field="realName"]').value.trim(),
              className: tr.querySelector('[data-row-field="className"]').value.trim(),
              studentNo: tr.querySelector('[data-row-field="studentNo"]').value.trim(),
            }));
            if (!editedRows.length) {
              toast('名单不能为空', 'error');
              return;
            }
            const notifyCount = editedRows.filter(
              (row) => row.userId && !row.userId.startsWith('fixed:')
            ).length;
            let notify = false;
            if (notifyCount > 0) {
              const choice = await confirmActivityNotify(
                '发送活动证明信息核对通知',
                `活动证明将生成，是否向名单内 ${notifyCount} 位站点成员发送活动证明信息核对通知？`
              );
              if (choice === null) return;
              notify = choice;
            }
            try {
              const result = await api.post(`${base}/admin/export`, {
                activityIds: [...admin.proof.selected],
                mode: admin.proof.mode,
                issuer: doc.issuer,
                issueDate: doc.issueDate,
                proofNo: doc.proofNo,
                dateMode: doc.dateMode || 'single',
                activityDateSingle: doc.activityDateSingle,
                activityDateStart: doc.activityDateStart,
                activityDateEnd: doc.activityDateEnd,
                affiliatedUnit: doc.affiliatedUnit,
                activityText: doc.activityText,
                rows: editedRows,
                notify,
              });
              toast(`已生成包含 ${result.count} 人的证明`, 'success');
              close();
              await download(raw(`${base}/admin/export/download?id=${encodeURIComponent(result.id)}`), result.filename);
              await renderAdminProof();
            } catch (error) {
              toast(error.message || '生成失败', 'error');
            }
          },
        },
      ],
    });
    const dateModeSelect = dialog.overlay.querySelector('[data-doc="dateMode"]');
    const singleDateBox = dialog.overlay.querySelector('[data-date-single]');
    const rangeDateBox = dialog.overlay.querySelector('[data-date-range]');
    const syncDateMode = () => {
      const range = dateModeSelect.value === 'range';
      singleDateBox.hidden = range;
      rangeDateBox.hidden = !range;
    };
    dateModeSelect.addEventListener('change', syncDateMode);
    syncDateMode();
    const rowsHost = dialog.overlay.querySelector('[data-proof-rows]');
    dialog.overlay.querySelector('[data-add-proof-row]').addEventListener('click', () => {
      const wrapper = document.createElement('tbody');
      wrapper.innerHTML = proofRowEditor({ realName: '', className: '', studentNo: '' });
      rowsHost.append(wrapper.firstElementChild);
    });
    rowsHost.addEventListener('click', (event) => {
      const button = event.target.closest('[data-remove-proof-row]');
      if (button) button.closest('[data-proof-row]')?.remove();
    });
  }

  function proofRowEditor(row) {
    return `
      <tr data-proof-row data-user-id="${esc(row.userId || '')}">
        <td><input class="acv-inline-input" data-row-field="realName" maxlength="40" value="${esc(row.realName || '')}" /></td>
        <td><input class="acv-inline-input" data-row-field="className" maxlength="80" value="${esc(
          row.className || ''
        )}" /></td>
        <td><input class="acv-inline-input" data-row-field="studentNo" maxlength="10" value="${esc(
          row.studentNo || ''
        )}" /></td>
        <td><button class="btn btn-ghost btn-sm" data-remove-proof-row>移除</button></td>
      </tr>`;
  }

  // ---------------- 通知模板 ----------------

  async function renderAdminNotifications() {
    const host = view.querySelector('[data-admin-view]');
    host.innerHTML = '<div class="plugin-loading">正在读取通知模板…</div>';
    try {
      const data = await api.get(`${base}/admin/notify/templates`);
      admin.notifications.data = data;
      paintAdminNotifications();
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>通知模板读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintAdminNotifications() {
    const host = view.querySelector('[data-admin-view]');
    const data = admin.notifications.data || {};
    const events = data.events || [];
    if (!events.some((item) => item.key === admin.notifications.sub)) {
      admin.notifications.sub = events[0]?.key || '';
    }
    const active = events.find((item) => item.key === admin.notifications.sub) || null;
    host.innerHTML = `
      <section class="acv-panel">
        <div class="acv-panel-head">
          <div>
            <h2>通知模板</h2>
            <p>各通知模板独立保存；标题或正文留空保存会恢复内置默认模板，正文支持 Markdown。</p>
          </div>
          <div class="acv-panel-head-actions">
            <a class="btn btn-ghost btn-sm" href="${esc(data.platformPath || '#/admin/notifications?tab=bots')}">前往平台机器人通知</a>
          </div>
        </div>
        ${
          data.capabilityEnabled === false
            ? '<div class="acv-elig is-warn" style="margin-bottom:12px">平台已在「通知管理 → 业务通知」中停用社团活动通知能力；模板仍可保存，启用后生效。</div>'
            : ''
        }
        <div class="acv-subtabs" style="margin-bottom:0">
          ${events
            .map(
              (item) => `
            <button type="button" class="chip ${admin.notifications.sub === item.key ? 'is-active' : ''}" data-notify-template-tab="${esc(
              item.key
            )}">${esc(item.label)}${item.customized ? ' · 已自定义' : ''}</button>`
            )
            .join('')}
        </div>
      </section>
      ${
        active
          ? `
      <section class="acv-panel" data-notify-template="${esc(active.key)}">
        <div class="acv-panel-head">
          <div><h2>${esc(active.label)}</h2><p>${esc(active.description || '')}</p></div>
          ${
            active.customized
              ? '<span class="acv-badge is-passed">已自定义</span>'
              : '<span class="acv-badge">内置默认</span>'
          }
        </div>
        <label class="acv-field"><span>标题模板</span>
          <input type="text" data-notify-title maxlength="200" value="${esc(active.title || '')}" placeholder="${esc(
            active.defaultTitle || ''
          )}" />
        </label>
        <label class="acv-field" style="margin-top:12px"><span>正文模板（支持 Markdown）</span>
          <textarea data-notify-content maxlength="8000" style="min-height:240px;font-family:var(--font-mono);font-size:12px;line-height:1.75">${esc(
            active.content || ''
          )}</textarea>
        </label>
        <div style="margin-top:12px">
          <span class="acv-note">可用变量（点击插入到当前聚焦的标题或正文输入框）：</span>
          <div class="filter-chips" style="gap:6px;margin-top:6px">
            ${(active.variables || [])
              .map(
                (variable) =>
                  `<button type="button" class="chip" data-insert-notify-var="{{${esc(
                    variable.name
                  )}}}" title="${esc(variable.description || '')}">{{${esc(variable.name)}}}<span class="acv-note" style="margin-left:4px">${esc(
                    variable.description || ''
                  )}</span></button>`
              )
              .join('')}
          </div>
        </div>
        <div class="acv-row-actions" style="margin-top:14px;justify-content:space-between">
          <button type="button" class="btn btn-ghost btn-sm" data-reset-notify-template>恢复默认内容</button>
          <button type="button" class="btn btn-primary" data-save-notify-template="${esc(active.key)}">保存此通知模板</button>
        </div>
      </section>`
          : '<section class="acv-panel"><p class="acv-note">没有可配置的通知事件。</p></section>'
      }`;
    bindAdminNotifications();
  }

  function bindAdminNotifications() {
    const host = view.querySelector('[data-admin-view]');
    host.querySelectorAll('[data-notify-template-tab]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.notifications.sub = button.dataset.notifyTemplateTab;
        paintAdminNotifications();
      });
    });
    host.querySelectorAll('[data-notify-template]').forEach((card) => {
      const titleInput = card.querySelector('[data-notify-title]');
      const contentArea = card.querySelector('[data-notify-content]');
      let activeField = contentArea;
      titleInput.addEventListener('focus', () => {
        activeField = titleInput;
      });
      contentArea.addEventListener('focus', () => {
        activeField = contentArea;
      });
      card.querySelectorAll('[data-insert-notify-var]').forEach((button) => {
        button.addEventListener('click', () => {
          const field = activeField || contentArea;
          const token = button.dataset.insertNotifyVar || '';
          const start = field.selectionStart ?? field.value.length;
          const end = field.selectionEnd ?? field.value.length;
          field.value = field.value.slice(0, start) + token + field.value.slice(end);
          field.focus();
          const position = start + token.length;
          if (typeof field.setSelectionRange === 'function') field.setSelectionRange(position, position);
        });
      });
      card.querySelector('[data-reset-notify-template]').addEventListener('click', () => {
        const key = card.dataset.notifyTemplate;
        const item = (admin.notifications.data?.events || []).find((event) => event.key === key);
        if (!item) return;
        titleInput.value = item.defaultTitle || '';
        contentArea.value = item.defaultContent || '';
        toast('已填入默认模板，点击保存后生效', 'info');
      });
    });
    host.querySelectorAll('[data-save-notify-template]').forEach((button) => {
      button.addEventListener('click', async () => {
        const key = button.dataset.saveNotifyTemplate;
        const card = host.querySelector(`[data-notify-template="${CSS.escape(key)}"]`);
        if (!card) return;
        const active = (admin.notifications.data?.events || []).find((event) => event.key === key);
        try {
          const saved = await api.post(`${base}/admin/notify/templates`, {
            templates: {
              [key]: {
                title: card.querySelector('[data-notify-title]').value.trim(),
                content: card.querySelector('[data-notify-content]').value.trim(),
              },
            },
          });
          admin.notifications.data = saved;
          admin.notifications.sub = key;
          toast(`${active?.label || '通知'}模板已保存`, 'success');
          paintAdminNotifications();
        } catch (error) {
          toast(error.message || '保存失败', 'error');
        }
      });
    });
  }

  // ---------------- 身份名单 ----------------

  async function renderAdminIdentities() {
    const host = view.querySelector('[data-admin-view]');
    host.innerHTML = `
      <div class="acv-toolbar">
        <div class="filter-chips"><span class="acv-note">大四及已毕业同学不默认进入证明名单。</span></div>
        <div class="acv-toolbar-right">
          <label class="search-box"><input type="search" data-identity-search placeholder="搜索用户名 / 姓名 / 学号" value="${esc(
            admin.identities.keyword
          )}" /></label>
          <label class="select-box"><select data-identity-eligibility>${[
            ['', '全部状态'],
            ['ELIGIBLE', '可生成证明'],
            ['SENIOR', '大四'],
            ['GRADUATED', '已毕业'],
            ['INVALID', '学号无效'],
            ['NONE', '未填写'],
          ]
            .map(
              ([value, label]) =>
                `<option value="${value}" ${admin.identities.eligibility === value ? 'selected' : ''}>${label}</option>`
            )
            .join('')}</select></label>
        </div>
      </div>
      <div data-identity-body><div class="plugin-loading">正在读取身份名单…</div></div>
    `;
    host.querySelector('[data-identity-search]').addEventListener('input', (event) => {
      const input = event.target;
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => {
        admin.identities.keyword = input.value.trim();
        admin.identities.page = 1;
        loadAdminIdentities();
      }, 300);
    });
    host.querySelector('[data-identity-eligibility]').addEventListener('change', (event) => {
      admin.identities.eligibility = event.target.value;
      admin.identities.page = 1;
      loadAdminIdentities();
    });
    await loadAdminIdentities();
  }

  async function loadAdminIdentities() {
    const host = view.querySelector('[data-identity-body]');
    if (!host) return;
    try {
      const data = await api.get(`${base}/admin/identities`, {
        keyword: admin.identities.keyword,
        eligibility: admin.identities.eligibility,
        page: admin.identities.page,
        size: 20,
      });
      admin.identities.data = data;
      paintAdminIdentities();
    } catch (error) {
      host.innerHTML = `<div class="acv-empty"><h3>身份名单读取失败</h3><p>${esc(error.message || '未知错误')}</p></div>`;
    }
  }

  function paintAdminIdentities() {
    const host = view.querySelector('[data-identity-body]');
    const data = admin.identities.data;
    if (!host || !data) return;
    const totalPages = Math.max(1, Math.ceil(data.total / data.size));
    host.innerHTML = `
      <div class="acv-table-wrap"><table class="acv-table">
        <thead><tr><th>用户</th><th>姓名</th><th>学号</th><th>学院 / 班级</th><th>年级</th><th>证明状态</th><th>更新时间</th></tr></thead>
        <tbody>${
          data.records.length
            ? data.records
                .map(
                  (row) => `
              <tr>
                <td>@${esc(row.username)}<br /><span class="acv-note">角色：${esc(
                  (Array.isArray(row.playerNames) && row.playerNames.length ? row.playerNames.join('、') : '—')
                )}</span></td>
                <td>${esc(row.realName || '—')}</td>
                <td>${esc(row.studentNo || '—')}</td>
                <td>${esc(row.college || '—')}<br /><span class="acv-note">${esc(row.className || '')}</span></td>
                <td>${esc(row.gradeLabel)}</td>
                <td>${
                  row.proofOptIn
                    ? row.proofAllowed
                      ? '<span class="acv-badge is-passed">可生成</span>'
                      : `<span class="acv-badge is-rejected">${esc(ELIGIBILITY_LABELS[row.eligibility] || row.gradeLabel)}</span>`
                    : '<span class="acv-badge">未开启</span>'
                }</td>
                <td>${row.updatedAt ? esc(formatDate(row.updatedAt, { time: true })) : '—'}</td>
              </tr>`
                )
                .join('')
            : '<tr><td colspan="7"><span class="acv-note">还没有社员在个人资料中填写学籍信息。</span></td></tr>'
        }</tbody>
      </table></div>
      <div class="acv-pager">
        <button class="btn btn-ghost btn-sm" data-identity-page="${admin.identities.page - 1}" ${
      admin.identities.page <= 1 ? 'disabled' : ''
    }>上一页</button>
        <span>第 ${admin.identities.page} / ${totalPages} 页 · 共 ${data.total} 人</span>
        <button class="btn btn-ghost btn-sm" data-identity-page="${admin.identities.page + 1}" ${
      admin.identities.page >= totalPages ? 'disabled' : ''
    }>下一页</button>
      </div>
    `;
    host.querySelectorAll('[data-identity-page]').forEach((button) => {
      button.addEventListener('click', () => {
        admin.identities.page = Number(button.dataset.identityPage);
        loadAdminIdentities();
      });
    });
  }

  // ================================================================ 事件

  root.addEventListener('click', (event) => {
    const tabButton = event.target.closest('[data-tab]');
    if (tabButton) {
      tab = tabButton.dataset.tab;
      renderView();
      return;
    }
    const statusButton = event.target.closest('[data-square-status]');
    if (statusButton) {
      square.status = statusButton.dataset.squareStatus;
      renderSquare();
    }
  });

  view.addEventListener('input', (event) => {
    if (!event.target.matches('[data-square-search]')) return;
    const input = event.target;
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      square.keyword = input.value.trim();
      paintSquare();
    }, 250);
  });

  renderView();

  return () => {
    disposed = true;
    clearTimeout(searchTimer);
  };
}
