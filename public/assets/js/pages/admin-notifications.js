import { api } from '../api.js';
import { can } from '../authz-client.js';
import { bindPager, pagerHtml } from '../admin-pagination.js';
import { icon } from '../icons.js';
import * as ui from '../ui.js';

const esc = ui.escapeHtml;
const TABS = ['email', 'bots', 'business', 'templates', 'logs'];
const TAB_HINTS = {
  email: 'SMTP 配置对验证码、插件邮件与测试邮件统一生效',
  bots: '仅保留梦璃（QQ 机器人）渠道，凭据读取梦璃 qqbot.env 或环境变量',
  business: '整合反馈插件与故障邮件通知的配置、状态和测试发送',
  templates: '消息模板仅用于梦璃（QQ 机器人）通知',
  logs: '平台对外发送的邮件记录，最多保留最近 1000 条',
};
const BOT_ICONS = {
  qqbot: 'bot-message-square',
};
const FEEDBACK_VARS = [
  ['title', '反馈标题'],
  ['id', '反馈编号'],
  ['author', '提交人'],
  ['category', '分类'],
  ['type', '反馈类型'],
  ['severity', '严重程度'],
  ['status', '当前状态'],
  ['assignees', '处理人'],
  ['url', '查看详情链接'],
  ['recipient', '收件人'],
  ['message', '提醒说明'],
  ['siteName', '站点简称'],
];
function emptyTable(text, iconName = 'moon') {
  return `<div class="empty-state compact"><span class="empty-icon">${icon(iconName)}</span><p>${esc(text)}</p></div>`;
}

function statusPill(active, activeText, inactiveText) {
  return `<span class="status-pill ${active ? 'online' : 'offline'}"><span class="status-dot"></span>${
    active ? activeText : inactiveText
  }</span>`;
}

function permissionNotice(permission) {
  return `<div class="notify-permission-note">${icon('shield')}<span>当前账号缺少 <code>${esc(
    permission
  )}</code> 权限，只能查看配置。</span></div>`;
}

function eventLabel(key, events = []) {
  const found = events.find((event) => event.key === key);
  return found ? found.label : key;
}

function eventChips(events, eventDefs = []) {
  if (!Array.isArray(events) || !events.length) {
    return '<span class="notify-bot-event-chip is-muted">未订阅事件</span>';
  }
  if (events.includes('*')) {
    return '<span class="notify-bot-event-chip is-all">全部事件</span>';
  }
  const labels = new Map(eventDefs.map((event) => [event.key, event.label]));
  return (
    events
      .slice(0, 4)
      .map(
        (key) =>
          `<span class="notify-bot-event-chip" title="${esc(key)}">${esc(labels.get(key) || key)}</span>`
      )
      .join('') + (events.length > 4 ? `<span class="notify-bot-event-chip">+${events.length - 4}</span>` : '')
  );
}

function groupEventDefinitions(events) {
  const groups = new Map();
  (events || []).forEach((event) => {
    const isPlugin = event.source === 'plugin';
    const pluginId = isPlugin ? event.pluginId || 'unknown' : '';
    const key = isPlugin ? `plugin:${pluginId}` : 'builtin';
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        pluginId,
        label: isPlugin ? event.pluginName || pluginId : '平台内置',
        events: [],
      });
    }
    groups.get(key).events.push(event);
  });
  return [...groups.values()];
}

function renderEventPicker(events, selected, disabled, extraAttrs = '') {
  const selectedSet = new Set(Array.isArray(selected) ? selected : []);
  const allSelected = selectedSet.has('*');
  const groups = groupEventDefinitions(events);
  return `
    <div class="notify-event-picker" data-event-picker data-disabled="${disabled ? 'true' : 'false'}" ${extraAttrs}>
      <label class="notify-event-option notify-event-option-all">
        <input type="checkbox" data-event-all ${allSelected ? 'checked' : ''} ${disabled ? 'disabled' : ''} />
        <span>
          <strong>全部事件</strong>
          <small>订阅所有平台事件与插件注册的通知事件，后续新增事件也会自动接收（<code>*</code>）。</small>
        </span>
      </label>
      <div class="notify-event-groups">
        ${groups
          .map(
            (group) => `
          <section class="notify-event-group is-collapsed" data-event-group data-event-group-key="${esc(group.key)}">
            <header class="notify-event-group-head">
              <label class="notify-event-group-check" title="全选 / 取消该分组下的事件">
                <input type="checkbox" data-event-group-all ${
                  allSelected ? 'checked' : ''
                } ${disabled || allSelected ? 'disabled' : ''} />
                <span>
                  <strong>${esc(group.label)}${
                    group.pluginId ? ' <span class="type-pill muted">插件</span>' : ''
                  }</strong>
                  <small>${
                    group.pluginId
                      ? `插件 ID：${esc(group.pluginId)} · ${group.events.length} 个事件`
                      : `皮肤站平台事件 · ${group.events.length} 个事件`
                  }</small>
                </span>
              </label>
              <div class="notify-event-group-controls">
                <span class="notify-event-group-state" data-event-group-state></span>
                <button class="notify-event-group-toggle" type="button" data-event-group-toggle aria-expanded="false" title="展开事件">${icon(
                  'chevron'
                )}</button>
              </div>
            </header>
            <div class="notify-event-group-body" data-event-group-body hidden>
            <div class="notify-event-grid">
              ${group.events
                .map(
                  (event) => `
                <label class="notify-event-option">
                  <input type="checkbox" data-event-key value="${esc(event.key)}" ${
                    selectedSet.has(event.key) ? 'checked' : ''
                  } ${disabled || allSelected ? 'disabled' : ''} />
                  <span>
                    <strong>${esc(event.label)}</strong>
                    <small>${esc(event.description)}</small>
                    <code>${esc(event.key)}</code>
                  </span>
                </label>
              `
                )
                .join('')}
            </div>
            </div>
          </section>
        `
          )
          .join('')}
      </div>
      <p class="field-hint" data-event-empty hidden>未选择任何事件，该渠道不会自动发送通知。</p>
    </div>
  `;
}

function bindEventPicker(container) {
  if (!container) return;
  const allBox = container.querySelector('[data-event-all]');
  const groupBoxes = [...container.querySelectorAll('[data-event-group-all]')];
  const boxes = [...container.querySelectorAll('[data-event-key]')];
  const disabled = container.dataset.disabled === 'true';
  const emptyHint = container.querySelector('[data-event-empty]');
  const sync = () => {
    const all = Boolean(allBox?.checked);
    boxes.forEach((box) => {
      box.disabled = disabled || all;
      box.closest('.notify-event-option')?.classList.toggle('is-disabled', disabled || all);
    });
    allBox?.closest('.notify-event-option')?.classList.toggle('is-disabled', disabled);
    groupBoxes.forEach((groupBox) => {
      const group = groupBox.closest('[data-event-group]');
      const groupEvents = group ? [...group.querySelectorAll('[data-event-key]')] : [];
      const total = groupEvents.length;
      const checkedCount = all ? total : groupEvents.filter((box) => box.checked).length;
      groupBox.disabled = disabled || all || total === 0;
      groupBox.checked = total > 0 && checkedCount === total;
      groupBox.indeterminate = !all && checkedCount > 0 && checkedCount < total;
      groupBox.closest('.notify-event-group-check')?.classList.toggle('is-disabled', disabled || all || total === 0);
      group?.classList.toggle('is-disabled', disabled || all);
      const state = group?.querySelector('[data-event-group-state]');
      if (state) state.textContent = total ? `${checkedCount}/${total}` : '';
    });
    if (emptyHint) emptyHint.hidden = all || boxes.some((box) => box.checked);
  };
  allBox?.addEventListener('change', sync);
  groupBoxes.forEach((groupBox) => {
    groupBox.addEventListener('change', () => {
      const group = groupBox.closest('[data-event-group]');
      const groupEvents = group ? [...group.querySelectorAll('[data-event-key]')] : [];
      groupEvents.forEach((box) => {
        box.checked = groupBox.checked;
      });
      sync();
    });
  });
  boxes.forEach((box) => box.addEventListener('change', sync));
  container.querySelectorAll('[data-event-group-toggle]').forEach((button) => {
    button.addEventListener('click', () => {
      const group = button.closest('[data-event-group]');
      if (!group) return;
      const collapsed = group.classList.toggle('is-collapsed');
      const body = group.querySelector('[data-event-group-body]');
      if (body) body.hidden = collapsed;
      button.setAttribute('aria-expanded', String(!collapsed));
      button.title = collapsed ? '展开事件' : '折叠事件';
    });
  });
  sync();
}

function selectedEvents(container) {
  if (!container) return [];
  if (container.querySelector('[data-event-all]')?.checked) return ['*'];
  return [...container.querySelectorAll('[data-event-key]:checked')].map((box) => box.value);
}

function renderTemplateVars(variables) {
  return (variables || [])
    .map(
      (variable) =>
        `<button type="button" class="notify-var-btn" data-var="${esc(variable.key)}" title="${esc(
          variable.label
        )}">{${esc(variable.key)}}</button>`
    )
    .join('');
}

export async function renderNotifications(main, ctx) {
  const canEdit = can(ctx.user, 'system:notification:edit');
  const canTest = can(ctx.user, 'system:notification:test');
  const initialTab = TABS.includes(ctx.query?.tab) ? ctx.query.tab : 'email';
  const state = {
    tab: initialTab,
    overview: null,
    canEdit,
    canTest,
    logFilters: { failedOnly: false, keyword: '', page: 1, perPage: 10 },
    logs: { items: [], total: 0, page: 1, perPage: 10, pages: 1 },
  };

  function botTabAvailable() {
    return Boolean(state.overview?.botAvailable);
  }

  async function init() {
    main.innerHTML = ui.loadingBlock('正在读取通知配置…');
    try {
      state.overview = await api.get('/admin/notifications');
    } catch (error) {
      main.innerHTML = ui.emptyState(
        '通知管理加载失败',
        error.message,
        '<button class="btn btn-primary" data-retry>重试</button>'
      );
      main.querySelector('[data-retry]')?.addEventListener('click', init);
      return;
    }
    if (state.tab === 'bots' && !botTabAvailable()) state.tab = 'email';
    renderShell();
    renderStats();
    renderActiveTab();
  }

  function renderShell() {
    state.renderedBotAvailable = botTabAvailable();
    main.innerHTML = `
      <section class="admin-page-head">
        <div>
          <p class="eyebrow">NOTIFICATIONS</p>
          <h2>通知管理</h2>
          <p>统一管理平台邮件服务与梦璃（QQ 机器人）通知，配置 SMTP、编辑消息模板并查看平台对外发送的邮件记录。</p>
        </div>
        <div class="admin-head-actions">
          <button class="btn btn-ghost" type="button" data-action="refresh-notifications">${icon('refresh')}刷新配置</button>
        </div>
      </section>
      <section class="stat-grid" data-notify-stats></section>
      <div class="notify-tabs-row">
        <div class="segmented notify-tabs" role="tablist" aria-label="通知管理分类">
          <button type="button" data-tab="email" role="tab">${icon('mail')}<span>邮件服务</span></button>
          ${
            botTabAvailable()
              ? `<button type="button" data-tab="bots" role="tab">${icon('bot')}<span>机器人通知</span><span class="notify-tab-count" data-bot-count>0</span></button>`
              : ''
          }
          <button type="button" data-tab="business" role="tab">${icon('layers')}<span>业务通知</span></button>
          <button type="button" data-tab="templates" role="tab">${icon('file-text')}<span>消息模板</span></button>
          <button type="button" data-tab="logs" role="tab">${icon('history')}<span>通知记录</span></button>
        </div>
        <span class="notify-tabs-hint" data-tab-hint></span>
      </div>
      <div data-notify-view></div>
    `;
    main.querySelector('[data-action="refresh-notifications"]')?.addEventListener('click', async (event) => {
      const button = event.currentTarget;
      if (button.disabled) return;
      button.disabled = true;
      try {
        await reloadOverview();
        ui.toast('通知配置已刷新', 'success');
      } catch (error) {
        ui.toast(error.message, 'error');
      } finally {
        button.disabled = false;
      }
    });
    main.querySelectorAll('[data-tab]').forEach((button) => {
      button.addEventListener('click', () => {
        if (state.tab === button.dataset.tab) return;
        state.tab = button.dataset.tab;
        renderActiveTab();
      });
    });
  }

  function renderStats() {
    const host = main.querySelector('[data-notify-stats]');
    if (!host || !state.overview) return;
    const summary = state.overview.summary || {};
    const botAvailable = botTabAvailable();
    host.classList.toggle('no-bot-stat', !botAvailable);
    const mailText = summary.mailReady ? '已启用' : summary.mailEnabled ? '未就绪' : '未启用';
    const mailHint = summary.mailReady
      ? '用于验证码、插件与测试邮件'
      : summary.mailEnabled
        ? 'SMTP 配置尚未完整'
        : '请在「邮件服务」中启用并配置 SMTP';
    host.innerHTML = `
      <article class="stat-card">
        <span class="stat-icon">${icon('mail')}</span>
        <div><strong>${esc(mailText)}</strong><span>平台邮件服务</span></div>
        <small>${esc(mailHint)}</small>
      </article>
      ${
        botAvailable
          ? `<article class="stat-card">
        <span class="stat-icon">${icon('bot')}</span>
        <div><strong>${summary.enabledBots ?? 0}/${summary.bots ?? 0}</strong><span>梦璃机器人渠道启用</span></div>
        <small>梦璃（QQ 机器人）</small>
      </article>`
          : ''
      }
      <article class="stat-card">
        <span class="stat-icon">${icon('circle-check')}</span>
        <div><strong>${summary.sentToday ?? 0}</strong><span>今日邮件发送成功</span></div>
        <small>平台外发邮件与测试邮件</small>
      </article>
      <article class="stat-card">
        <span class="stat-icon">${icon('circle-alert')}</span>
        <div><strong>${summary.failedToday ?? 0}</strong><span>今日邮件发送失败</span></div>
        <small>累计 ${summary.totalLogs ?? 0} 条邮件发送记录</small>
      </article>
    `;
    const count = main.querySelector('[data-bot-count]');
    if (count) count.textContent = String(summary.bots ?? 0);
  }

  function renderActiveTab() {
    const view = main.querySelector('[data-notify-view]');
    if (!view) return;
    if (state.tab === 'bots' && !botTabAvailable()) state.tab = 'email';
    view.onclick = null;
    view.onsubmit = null;
    main.querySelectorAll('[data-tab]').forEach((button) => {
      const active = button.dataset.tab === state.tab;
      button.classList.toggle('is-active', active);
      button.setAttribute('aria-selected', String(active));
    });
    const hint = main.querySelector('[data-tab-hint]');
    if (hint) hint.textContent = TAB_HINTS[state.tab] || '';
    const count = main.querySelector('[data-bot-count]');
    if (count) count.textContent = String(state.overview?.summary?.bots ?? 0);

    if (state.tab === 'bots') {
      view.innerHTML = renderBotsTab();
      bindBotsTab(view);
      return;
    }
    if (state.tab === 'business') {
      view.innerHTML = renderBusinessTab();
      bindBusinessTab(view);
      return;
    }
    if (state.tab === 'templates') {
      view.innerHTML = renderTemplatesTab();
      bindTemplatesTab(view);
      return;
    }
    if (state.tab === 'logs') {
      view.innerHTML = renderLogsTab();
      bindLogsTab(view);
      return;
    }
    view.innerHTML = renderEmailTab();
    bindEmailTab(view);
  }

  async function reloadOverview() {
    const previousBotAvailability = state.renderedBotAvailable;
    state.overview = await api.get('/admin/notifications');
    if (state.tab === 'bots' && !botTabAvailable()) state.tab = 'email';
    if (previousBotAvailability !== botTabAvailable()) {
      renderShell();
      renderStats();
      renderActiveTab();
      return;
    }
    renderStats();
    renderActiveTab();
  }

  async function refreshSummaryQuiet() {
    try {
      const data = await api.get('/admin/notifications');
      state.overview.summary = data.summary;
      state.overview.bots = data.bots;
      state.overview.botAvailable = Boolean(data.botAvailable);
      state.overview.email = { ...state.overview.email, ...data.email };
      if (data.business) state.overview.business = data.business;
      renderStats();
    } catch {
      // 刷新摘要失败不影响当前表单
    }
  }

  // ---------------------------------------------------------------- 邮件通知

  function renderEmailTab() {
    const { email, testEmail } = state.overview;
    const disabled = canEdit ? '' : 'disabled';
    const serviceReady = Boolean(email.serviceEnabled && email.smtpReady);
    return `
      <div class="notify-layout">
        <form class="panel form-stack" data-email-form>
          <div class="panel-head">
            <div><p class="eyebrow">MAIL SERVICE</p><h3>邮件服务</h3></div>
            ${statusPill(serviceReady, '可用', email.serviceEnabled ? '未就绪' : '已停用')}
          </div>
          ${canEdit ? '' : permissionNotice('system:notification:edit')}
          <label class="switch-field">
            <span><strong>启用平台邮件服务</strong><small>统一控制全部外发邮件；关闭后注册、找回密码、修改密码、更换邮箱等验证码邮件、插件邮件与测试邮件都无法发送。</small></span>
            <input type="checkbox" name="serviceEnabled" ${email.serviceEnabled ? 'checked' : ''} ${disabled} />
          </label>

          <div class="notify-section-title">${icon('server-cog')}<span>SMTP 发信配置</span></div>
          <div class="notify-config-grid">
            <label class="field notify-span-2">
              <span>SMTP 服务器</span>
              <input name="host" maxlength="200" value="${esc(email.host)}" placeholder="smtpdm.aliyun.com" autocomplete="off" spellcheck="false" ${disabled} />
            </label>
            <label class="field">
              <span>端口</span>
              <input name="port" type="number" min="1" max="65535" required value="${esc(email.port)}" ${disabled} />
            </label>
            <label class="field">
              <span>加密方式</span>
              <select name="ssl" ${disabled}>
                <option value="1" ${email.ssl ? 'selected' : ''}>SSL / TLS 直连（通常 465）</option>
                <option value="0" ${!email.ssl ? 'selected' : ''}>无加密（内网中继或明文服务）</option>
              </select>
              <small class="field-hint">当前支持 SSL/TLS 直连或明文 SMTP，不含 STARTTLS。</small>
            </label>
            <label class="field">
              <span>SMTP 用户名</span>
              <input name="username" maxlength="200" value="${esc(email.username)}" placeholder="通常是完整发信地址" autocomplete="off" spellcheck="false" ${disabled} />
            </label>
            <label class="field">
              <span>SMTP 密码 / 授权码</span>
              <input name="password" type="password" maxlength="500" autocomplete="new-password" placeholder="${
                email.passwordConfigured ? '已配置，留空保持不变' : '请输入 SMTP 密码或授权码'
              }" ${disabled} />
              ${
                email.passwordConfigured
                  ? `<span class="notify-inline-check"><input type="checkbox" name="clearPassword" ${disabled} />清除已保存的 SMTP 密码</span>`
                  : ''
              }
            </label>
            <label class="field">
              <span>发件地址</span>
              <input name="from" type="email" maxlength="200" value="${esc(email.from)}" placeholder="留空时使用 SMTP 用户名" ${disabled} />
            </label>
            <label class="field">
              <span>发件人名称</span>
              <input name="fromName" maxlength="60" value="${esc(email.fromName)}" placeholder="星空社皮肤站" ${disabled} />
            </label>
          </div>
          <div class="notify-section-title">${icon('send')}<span>发送限额</span></div>
          <div class="notify-config-grid">
            <label class="field">
              <span>单用户单日发送上限</span>
              <input name="userSendLimit" type="number" min="1" max="1000" step="1" required value="${
                Number(email.userSendLimit) || 10
              }" ${disabled} />
              <small class="field-hint">同一用户（或同一请求身份）每天最多触发的平台外发邮件数量（1–1000）；测试邮件不计入限额。</small>
            </label>
            <label class="field">
              <span>单邮箱单日接收上限</span>
              <input name="receiveLimit" type="number" min="1" max="1000" step="1" required value="${
                Number(email.receiveLimit) || 10
              }" ${disabled} />
              <small class="field-hint">同一收件邮箱每天最多收到的平台邮件数量（1–1000）；测试邮件不计入限额。</small>
            </label>
            <label class="field notify-span-2">
              <span>平台单日发送上限</span>
              <input name="platformSendLimit" type="number" min="1" max="1000" step="1" required value="${
                Number(email.platformSendLimit) || 10
              }" ${disabled} />
              <small class="field-hint">全平台每天最多发送的邮件总数（1–1000），今日已发送 ${
                Number(email.sentToday) || 0
              } 封；测试邮件不计入限额。</small>
            </label>
          </div>
          <div class="form-error" data-email-error hidden></div>
          ${
            canEdit
              ? `<div class="notify-form-actions"><button class="btn btn-primary" type="submit">${icon('save')}保存邮件服务配置</button></div>`
              : ''
          }
        </form>

        <div class="notify-side">
          <div class="panel">
            <div class="panel-head">
              <div><p class="eyebrow">STATUS</p><h3>服务状态</h3></div>
              ${statusPill(serviceReady, '可用', '未就绪')}
            </div>
            <dl class="runtime-list">
              <div><dt>平台邮件服务</dt><dd>${email.serviceEnabled ? '已启用' : '已关闭'}</dd></div>
              <div><dt>SMTP 配置</dt><dd>${email.smtpReady ? '完整可用' : '未就绪'}</dd></div>
              <div><dt>发信服务器</dt><dd><code>${email.host ? `${esc(email.host)}:${email.port}${email.ssl ? ' / SSL' : ''}` : '未填写'}</code></dd></div>
              <div><dt>发件人</dt><dd>${email.from ? `${esc(email.fromName || '')} &lt;${esc(email.from)}&gt;` : '未配置'}</dd></div>
              <div><dt>今日平台已发送</dt><dd>${Number(email.sentToday) || 0} / ${Number(email.platformSendLimit) || 10}</dd></div>
            </dl>
            <div class="panel-divider"></div>
            <form class="form-stack notify-test-box" data-email-test-form>
              <div>
                <h4 class="panel-subtitle">发送测试邮件</h4>
                <p class="field-hint">测试会使用最近保存的 SMTP 配置向该邮箱发送一封测试邮件，成功或失败都会记入「通知记录」。</p>
              </div>
              <label class="field">
                <span>测试收件邮箱</span>
                <input type="email" name="to" maxlength="200" required value="${esc(testEmail || '')}" ${
                  canTest ? '' : 'disabled'
                } />
              </label>
              <button class="btn btn-ghost" type="submit" ${
                canTest ? '' : 'disabled title="缺少 system:notification:test 权限"'
              }>${icon('send')}发送测试邮件</button>
            </form>
            <div class="notify-note">${icon('shield-check')}<span>SMTP 密码仅保存在服务端，页面不会回显。保存后立即生效，无需重启服务。验证码、插件邮件与测试邮件都会记入「通知记录」。</span></div>
          </div>
        </div>
      </div>
    `;
  }

  function bindEmailTab(view) {
    const form = view.querySelector('[data-email-form]');
    const errorBox = form?.querySelector('[data-email-error]');
    const clearPassword = form?.elements?.clearPassword;
    const passwordInput = form?.elements?.password;
    clearPassword?.addEventListener('change', () => {
      if (!passwordInput) return;
      if (clearPassword.checked) {
        passwordInput.value = '';
        passwordInput.disabled = true;
      } else {
        passwordInput.disabled = !canEdit;
      }
    });
    form?.addEventListener('submit', async (event) => {
      event.preventDefault();
      if (!canEdit) return;
      if (errorBox) errorBox.hidden = true;
      const limitFields = [
        ['userSendLimit', '单用户单日发送上限'],
        ['receiveLimit', '单邮箱单日接收上限'],
        ['platformSendLimit', '平台单日发送上限'],
      ];
      const limits = {};
      for (const [name, label] of limitFields) {
        const value = Number(form.elements[name]?.value);
        if (!Number.isInteger(value) || value < 1 || value > 1000) {
          if (errorBox) {
            errorBox.hidden = false;
            errorBox.textContent = `${label}需为 1–1000 的整数`;
          }
          return;
        }
        limits[name] = value;
      }
      const button = form.querySelector('button[type="submit"]');
      const portRaw = form.elements.port.value.trim();
      ui.setButtonLoading(button, true, '保存中…');
      const payload = {
        serviceEnabled: form.elements.serviceEnabled.checked,
        host: form.elements.host.value.trim(),
        port: portRaw === '' ? 465 : Number(portRaw),
        ssl: form.elements.ssl.value === '1',
        username: form.elements.username.value.trim(),
        password: form.elements.password.value,
        clearPassword: Boolean(form.elements.clearPassword?.checked),
        from: form.elements.from.value.trim(),
        fromName: form.elements.fromName.value.trim(),
        ...limits,
      };
      try {
        const result = await api.put('/admin/notifications/email', payload);
        state.overview.email = result.email;
        state.overview.summary = result.summary;
        renderStats();
        renderActiveTab();
        ui.toast('邮件服务配置已保存并生效', 'success');
      } catch (error) {
        ui.setButtonLoading(button, false);
        if (errorBox) {
          errorBox.hidden = false;
          errorBox.textContent = error.message;
        }
      }
    });

    const testForm = view.querySelector('[data-email-test-form]');
    testForm?.addEventListener('submit', async (event) => {
      event.preventDefault();
      if (!canTest) return;
      const button = testForm.querySelector('button[type="submit"]');
      const to = testForm.elements.to.value.trim();
      if (!to) {
        ui.toast('请填写测试收件邮箱', 'error');
        return;
      }
      ui.setButtonLoading(button, true, '发送中…');
      try {
        const result = await api.post('/admin/notifications/email/test', { to });
        ui.toast(result.message || '测试邮件已发送', 'success');
      } catch (error) {
        ui.toast(error.message, 'error');
      } finally {
        ui.setButtonLoading(button, false);
        await refreshSummaryQuiet();
      }
    });
  }

  // ---------------------------------------------------------------- 机器人通知

  function botCardHtml(bot) {
    const events = Array.isArray(bot.events) ? bot.events : [];
    let lastHtml = `<span class="notify-bot-last is-muted">${icon('clock')}尚未发送过消息</span>`;
    if (bot.lastSentAt) {
      lastHtml =
        bot.lastStatus === 'SUCCESS'
          ? `<span class="notify-bot-last">${icon('circle-check')}最近发送成功 · ${ui.timeAgo(
              bot.lastSentAt
            )} · ${Number(bot.lastDurationMs) || 0}ms</span>`
          : `<span class="notify-bot-last is-failed" title="${esc(bot.lastError || '')}">${icon(
              'circle-alert'
            )}最近发送失败：${esc(bot.lastError || '未知错误')}</span>`;
    }
    return `
      <article class="notify-bot-card${bot.enabled ? '' : ' is-disabled'}" data-bot-id="${esc(bot.id)}">
        <div class="notify-bot-head">
          <div class="notify-bot-title">
            <span class="notify-bot-icon">${icon(BOT_ICONS[bot.type] || 'bot')}</span>
            <div>
              <strong>${esc(bot.name)}</strong>
              <small>${esc(bot.typeLabel)}${bot.appSecretConfigured ? ' · 已配置 AppSecret' : ''}</small>
            </div>
          </div>
          ${statusPill(Boolean(bot.enabled), '已启用', '已停用')}
        </div>
        <div class="notify-bot-url" title="${esc(bot.webhookUrlMasked || '')}"><code>${esc(
          bot.webhookUrlMasked || ''
        )}</code></div>
        <div class="notify-bot-events">${eventChips(events, state.overview.events)}</div>
        ${bot.remark ? `<p class="notify-bot-remark">${esc(bot.remark)}</p>` : ''}
        ${lastHtml}
        <div class="notify-bot-actions">
          <button class="btn btn-ghost btn-sm" type="button" data-action="test-bot" data-id="${esc(bot.id)}" ${
            canTest ? '' : 'disabled title="缺少 system:notification:test 权限"'
          }>${icon('send')}发送测试</button>
          ${
            canEdit
              ? `<button class="btn btn-ghost btn-sm" type="button" data-action="toggle-bot" data-id="${esc(
                  bot.id
                )}" data-enabled="${bot.enabled}">${icon('power')}${bot.enabled ? '停用' : '启用'}</button>`
              : ''
          }
          <span class="push-right"></span>
          ${
            canEdit
              ? `<button class="btn btn-ghost btn-sm" type="button" data-action="edit-bot" data-id="${esc(bot.id)}">${icon(
                  'edit'
                )}编辑</button>
                 <button class="btn btn-ghost btn-sm danger-text" type="button" data-action="delete-bot" data-id="${esc(
                   bot.id
                 )}">${icon('trash')}删除</button>`
              : ''
          }
        </div>
      </article>
    `;
  }

  function renderBotsTab() {
    const { bots, events, botCredentials } = state.overview;
    const creds = botCredentials || {};
    const credsReady = Boolean(creds.configured);
    const sourceText = creds.sourceLabel || (creds.source === 'env' ? '环境变量' : creds.source === 'mengli' ? '梦璃插件专用字段' : '未配置');
    const credsText = credsReady
      ? `已从「${sourceText}」读取凭据：AppID ${creds.appId}，AppSecret 已配置（不显示明文）`
      : creds.message || '未找到可用的 QQ 机器人 AppID / AppSecret';
    return `
      <div class="notify-mengli-bar">
        ${icon('bot')}
        <span>机器人通知仅支持「梦璃」（QQ 机器人），仅当梦璃插件启用时显示并发送；AppID / AppSecret 依次读取梦璃桥接 qqbot.env、环境变量与梦璃插件专用字段，可直接读取梦璃最近会话作为推送目标。</span>
        <a class="notify-inline-link" href="#/plugin/mengli?tab=settings">打开梦璃设置</a>
      </div>
      <div class="notify-tab-head">
        <p class="panel-lead">通知渠道固定使用梦璃（QQ 机器人），新建时无需填写 AppID / AppSecret，凭据按「梦璃桥接 qqbot.env → 环境变量 → 梦璃插件专用字段」顺序实时读取；每个渠道可单独订阅平台与插件注册的通知事件。</p>
        ${
          canEdit
            ? `<button class="btn btn-primary" type="button" data-action="create-bot">${icon('plus')}新建通知渠道</button>`
            : ''
        }
      </div>
      <div class="notify-type-hint">${icon('shield-check')}<span>${esc(credsText)}</span></div>
      ${
        bots.length
          ? `<div class="notify-bot-grid">${bots.map(botCardHtml).join('')}</div>`
          : `<div class="panel">${ui.emptyState(
              '还没有梦璃机器人通知渠道',
              '添加梦璃通知渠道，把平台事件与插件注册的通知事件推送到 QQ 群聊或私聊。',
              canEdit ? `<button class="btn btn-primary" type="button" data-action="create-bot">${icon('plus')}新建通知渠道</button>` : ''
            )}</div>`
      }
      <div class="panel notify-events-panel">
        <div class="panel-head"><div><p class="eyebrow">NOTIFICATION EVENTS</p><h3>已接入通知事件</h3></div></div>
        <div class="notify-event-legend">
          ${(events || [])
            .map(
              (event) => `
            <div>
              <strong>${esc(event.label)}${event.source === 'plugin' ? ` <span class="type-pill muted">插件 · ${esc(event.pluginId || '')}</span>` : ''}</strong>
              <code>${esc(event.key)}</code>
              <small>${esc(event.description)}</small>
            </div>`
            )
            .join('')}
        </div>
        <p class="field-hint">通知渠道按各自订阅的事件接收通知（默认订阅全部事件）；插件可注册自己的通知事件并触发推送。</p>
      </div>
    `;
  }

  function bindBotsTab(view) {
    view.onclick = async (event) => {
      const button = event.target.closest('[data-action]');
      if (!button) return;
      const action = button.dataset.action;
      const id = button.dataset.id || '';
      const bot = state.overview.bots.find((item) => item.id === id);
      if (action === 'create-bot') {
        if (canEdit) openBotModal(null);
        return;
      }
      if (!bot) return;
      if (action === 'edit-bot') {
        if (canEdit) openBotModal(bot);
        return;
      }
      if (action === 'test-bot') {
        if (!canTest) return;
        ui.setButtonLoading(button, true, '发送中…');
        try {
          const result = await api.post(`/admin/notifications/bots/${encodeURIComponent(id)}/test`, {});
          await reloadOverview();
          ui.toast(result.message || '测试消息已发送', 'success');
        } catch (error) {
          ui.toast(error.message, 'error');
          try {
            await reloadOverview();
          } catch {
            // 忽略刷新失败
          }
        }
        return;
      }
      if (action === 'toggle-bot') {
        if (!canEdit) return;
        button.disabled = true;
        try {
          const result = await api.put(`/admin/notifications/bots/${encodeURIComponent(id)}`, {
            enabled: !bot.enabled,
          });
          await reloadOverview();
          ui.toast(result.bot?.enabled ? '机器人渠道已启用' : '机器人渠道已停用', 'success');
        } catch (error) {
          button.disabled = false;
          ui.toast(error.message, 'error');
        }
        return;
      }
      if (action === 'delete-bot') {
        if (!canEdit) return;
        const confirmed = await ui.confirmDialog({
          title: '删除机器人渠道',
          message: `确定删除「${bot.name}」吗？删除后该渠道不再接收通知，历史发送记录会保留。`,
          confirmText: '删除渠道',
          danger: true,
        });
        if (!confirmed) return;
        try {
          await api.del(`/admin/notifications/bots/${encodeURIComponent(id)}`);
          await reloadOverview();
          ui.toast('机器人渠道已删除', 'success');
        } catch (error) {
          ui.toast(error.message, 'error');
        }
      }
    };
  }

  function openBotModal(bot) {
    const { events, botCredentials } = state.overview;
    const creds = botCredentials || {};
    const credsReady = Boolean(creds.configured);
    const draft = bot || {
      name: '',
      type: 'qqbot',
      targetType: 'group',
      targetId: '',
      targetIds: [],
      targetAll: false,
      events: ['*'],
      remark: '',
      enabled: true,
    };
    const content = document.createElement('div');
    content.innerHTML = `
      <form class="form-stack notify-bot-form" data-bot-form>
        <div class="form-grid two">
          <label class="field">
            <span>渠道名称</span>
            <input name="name" maxlength="60" required value="${esc(draft.name || '')}" placeholder="例如 技术组通知群" />
          </label>
          <label class="field">
            <span>机器人类型</span>
            <input value="梦璃（QQ 机器人）" disabled />
            <small class="field-hint">通知渠道固定使用梦璃的 QQ 官方机器人。</small>
          </label>
        </div>
        <p class="notify-type-hint">${icon('bot')}<span>AppID 与 AppSecret 依次读取梦璃桥接 qqbot.env、环境变量（QQBOT_APPID / QQBOT_SECRET，兼容 QQBOT_APP_ID / QQBOT_APP_SECRET）与梦璃插件专用字段，无需在此手动填写；上游凭据修改后会在下一次发送时自动生效。</span></p>

        <div class="form-stack" data-bot-qq-fields>
          ${credsReady ? '' : `<div class="notify-permission-note">${icon('circle-alert')}<span>${esc(creds.message || '未找到可用的 QQ 机器人 AppID / AppSecret')}</span></div>`}
          <div class="form-grid two">
            <label class="field">
              <span>机器人 AppID（自动读取）</span>
              <input value="${esc(creds.appId || '未配置')}" disabled />
            </label>
            <label class="field">
              <span>AppSecret（自动读取）</span>
              <input value="${creds.appSecretConfigured ? '已配置，自动读取' : '未配置'}" disabled />
            </label>
          </div>
          <div class="field notify-target-field">
            <span>推送目标</span>
            <div class="notify-target-box">
              <div class="notify-target-top">
                <label class="field">
                  <span>目标类型</span>
                  <select name="targetType">
                    <option value="group" ${draft.targetType !== 'c2c' ? 'selected' : ''}>群聊（群 OpenID）</option>
                    <option value="c2c" ${draft.targetType === 'c2c' ? 'selected' : ''}>私聊（用户 OpenID）</option>
                  </select>
                </label>
                <label class="field" data-manual-target>
                  <span>目标 OpenID <small class="notify-target-optional">手动填写</small></span>
                  <input name="targetId" maxlength="2000" value="${esc(
                    draft.targetId || ''
                  )}" placeholder="群聊或私聊目标的 OpenID" autocomplete="off" spellcheck="false" />
                </label>
              </div>
              <div class="field notify-group-field" data-target-picker="group">
                <span>梦璃最近群聊会话 <small class="notify-target-optional">可多选，可选</small></span>
                <div class="notify-bound-panel" data-group-panel>
                  <div class="notify-bound-toolbar">
                    <div class="notify-bound-actions">
                      <button class="btn btn-ghost btn-sm" type="button" data-group-action="select-all">全选当前列表</button>
                      <button class="btn btn-ghost btn-sm" type="button" data-group-action="clear">清空选择</button>
                    </div>
                    <span class="notify-bound-summary" data-group-summary></span>
                  </div>
                  <div class="notify-bound-list" data-group-list><div class="notify-bound-empty">正在读取梦璃最近群聊会话…</div></div>
                </div>
              </div>
              <div class="notify-bound-panel" data-target-picker="c2c">
                <label class="notify-bound-all-row">
                  <input type="checkbox" name="boundAll" ${draft.targetAll ? 'checked' : ''} />
                  <span>
                    <strong>全部已绑定用户</strong>
                    <small>包含后续新绑定用户；仅具备私聊/好友关系的绑定用户可接收私聊，事件指定通知用户时只推送命中的用户。</small>
                  </span>
                </label>
                <div class="notify-bound-toolbar">
                  <div class="notify-bound-actions">
                    <button class="btn btn-ghost btn-sm" type="button" data-bound-action="select-all">全选当前列表</button>
                    <button class="btn btn-ghost btn-sm" type="button" data-bound-action="clear">清空选择</button>
                  </div>
                  <span class="notify-bound-summary" data-bound-summary></span>
                </div>
                <div class="notify-bound-list" data-bound-list><div class="notify-bound-empty">正在读取已绑定用户…</div></div>
              </div>
            </div>
            <small class="field-hint">群聊可从最近群聊会话多选，也可在手动框填写多个群 OpenID（逗号、空格或换行分隔）；私聊可从梦璃「绑定QQ」的已绑定用户列表多选或选择全部已绑定用户，仅建立私聊/好友关系的用户可接收主动私聊并支持 <code>notifyUserIds</code> 智能匹配；群聊通知若指定通知用户且该用户在当前群绑定了 QQ，会自动 @ 对应用户。统一使用 QQ 官方正式环境接口，沙箱环境已停用。</small>
          </div>
        </div>

        <label class="field">
          <span>备注</span>
          <input name="remark" maxlength="200" value="${esc(draft.remark || '')}" placeholder="可选，例如 负责接收新用户注册提醒" />
        </label>
        <div class="field">
          <span>订阅事件</span>
          ${renderEventPicker(events, draft.events, false, 'data-bot-event-picker')}
        </div>
        <label class="switch-field">
          <span><strong>启用该渠道</strong><small>停用后保留配置，但不再自动发送事件通知，仍可手动测试。</small></span>
          <input type="checkbox" name="enabled" ${draft.enabled ? 'checked' : ''} />
        </label>
      </form>
    `;
    const form = content.querySelector('[data-bot-form]');
    const picker = content.querySelector('[data-bot-event-picker]');
    bindEventPicker(picker);
    const targetTypeSelect = form.elements.targetType;
    const targetIdInput = form.elements.targetId;
    const boundAllInput = form.elements.boundAll;
    const groupField = content.querySelector('[data-target-picker="group"]');
    const boundField = content.querySelector('[data-target-picker="c2c"]');
    const groupToolbar = content.querySelector('.notify-group-field .notify-bound-toolbar');
    const groupList = content.querySelector('[data-group-list]');
    const groupSummary = content.querySelector('[data-group-summary]');
    const boundToolbar = content.querySelector('[data-target-picker="c2c"] .notify-bound-toolbar');
    const boundList = content.querySelector('[data-bound-list]');
    const boundSummary = content.querySelector('[data-bound-summary]');
    let groupItemsData = [];
    let boundUsersData = [];
    const parseGroupIds = (raw) =>
      [...new Set(String(raw || '').split(/[,，;；\s]+/).map((value) => value.trim()).filter(Boolean))];
    const selectedGroupIds = () =>
      groupList ? [...groupList.querySelectorAll('[data-group-target]:checked')].map((input) => input.value) : [];
    const selectedBoundIds = () =>
      boundList
        ? [...boundList.querySelectorAll('[data-bound-user]:checked:not(:disabled)')].map((input) => input.value)
        : [];
    const privateBoundCount = () =>
      boundUsersData.filter(
        (user) => user.canPrivate !== false && String(user.userId || '').trim()
      ).length;
    const syncTargetState = () => {
      const type = targetTypeSelect.value === 'c2c' ? 'c2c' : 'group';
      if (groupField) groupField.hidden = type !== 'group';
      if (boundField) boundField.hidden = type !== 'c2c';
      targetIdInput.placeholder =
        type === 'c2c' ? '私聊用户的 OpenID' : '群聊 OpenID（多个可用逗号或换行分隔）';
      const boundBoxes = boundList ? [...boundList.querySelectorAll('[data-bound-user]')] : [];
      const allChecked = type === 'c2c' && Boolean(boundAllInput?.checked);
      if (boundField) boundField.classList.toggle('is-empty', boundUsersData.length === 0);
      if (boundToolbar) boundToolbar.hidden = type === 'c2c' && boundUsersData.length === 0 && !allChecked;
      if (type === 'group') {
        if (boundAllInput) boundAllInput.checked = false;
        boundBoxes.forEach((box) => {
          box.disabled = false;
          box.closest('.notify-bound-option')?.classList.remove('is-disabled');
        });
        targetIdInput.disabled = false;
        const selected = selectedGroupIds();
        const manual = parseGroupIds(targetIdInput.value);
        targetIdInput.required = selected.length === 0 && manual.length === 0;
        if (groupToolbar) groupToolbar.hidden = groupItemsData.length === 0;
        if (groupSummary) {
          if (!groupItemsData.length) {
            groupSummary.textContent = '';
          } else if (selected.length) {
            groupSummary.textContent = `已选 ${selected.length} / ${groupItemsData.length} 个最近群${
              manual.length ? `，另有 ${manual.length} 个手动 OpenID` : ''
            }`;
          } else {
            groupSummary.textContent = manual.length
              ? `已手动填写 ${manual.length} 个群 OpenID`
              : '未选择最近群，可手动填写群 OpenID';
          }
        }
        if (boundSummary) boundSummary.textContent = '';
      } else {
        const privateCount = privateBoundCount();
        boundBoxes.forEach((box) => {
          const cantPrivate = box.dataset.canPrivate !== '1';
          box.disabled = allChecked || cantPrivate;
          box.closest('.notify-bound-option')?.classList.toggle('is-disabled', box.disabled);
        });
        const selected = allChecked ? [] : selectedBoundIds();
        const boundActive = allChecked || selected.length > 0;
        targetIdInput.disabled = boundActive;
        targetIdInput.required = !boundActive;
        if (boundActive) targetIdInput.value = '';
        if (boundSummary) {
          if (allChecked) {
            boundSummary.textContent = `已选择全部已绑定用户（可私聊 ${privateCount} 位，含后续新绑定）`;
          } else if (selected.length) {
            boundSummary.textContent = `已选择 ${selected.length} / ${privateCount} 位可私聊绑定用户`;
          } else if (boundUsersData.length && privateCount === 0) {
            boundSummary.textContent = '已绑定用户均仅群聊绑定，需先私聊机器人后才能接收私聊推送';
          } else {
            boundSummary.textContent = privateCount > 0 ? '未选择已绑定用户，可手动填写私聊 OpenID' : '';
          }
        }
        if (groupSummary) groupSummary.textContent = '';
      }
    };
    targetTypeSelect.addEventListener('change', syncTargetState);
    targetIdInput.addEventListener('input', syncTargetState);
    boundAllInput?.addEventListener('change', syncTargetState);
    boundList?.addEventListener('change', syncTargetState);
    groupList?.addEventListener('change', syncTargetState);
    content.querySelector('[data-group-action="select-all"]')?.addEventListener('click', () => {
      if (!groupList) return;
      groupList.querySelectorAll('[data-group-target]').forEach((box) => {
        box.checked = true;
      });
      syncTargetState();
    });
    content.querySelector('[data-group-action="clear"]')?.addEventListener('click', () => {
      groupList?.querySelectorAll('[data-group-target]').forEach((box) => {
        box.checked = false;
      });
      targetIdInput.value = '';
      syncTargetState();
    });
    content.querySelector('[data-bound-action="select-all"]')?.addEventListener('click', () => {
      if (!boundList) return;
      if (boundAllInput) boundAllInput.checked = false;
      boundList.querySelectorAll('[data-bound-user]').forEach((box) => {
        box.checked = box.dataset.canPrivate === '1';
      });
      syncTargetState();
    });
    content.querySelector('[data-bound-action="clear"]')?.addEventListener('click', () => {
      if (boundAllInput) boundAllInput.checked = false;
      boundList?.querySelectorAll('[data-bound-user]').forEach((box) => {
        box.checked = false;
      });
      syncTargetState();
    });
    syncTargetState();
    const loadMengliTargets = async () => {
      if (!groupList || !boundList) return;
      try {
        const data = await api.get('/admin/notifications/bots/mengli-targets');
        groupItemsData = (Array.isArray(data.items) ? data.items : []).filter(
          (item) => item && item.targetType !== 'c2c'
        );
        const existingGroupIds =
          draft.targetType === 'c2c'
            ? []
            : Array.isArray(draft.targetIds) && draft.targetIds.length
              ? draft.targetIds.map(String)
              : draft.targetId
                ? [String(draft.targetId)]
                : [];
        const groupSelected = new Set(existingGroupIds);
        groupList.innerHTML = groupItemsData.length
          ? groupItemsData
              .map((item) => {
                const targetId = String(item.targetId || '').trim();
                return `<label class="notify-bound-option">
                  <input type="checkbox" data-group-target value="${esc(targetId)}" ${
                    groupSelected.has(targetId) ? 'checked' : ''
                  } />
                  <span>
                    <strong>${esc(item.label || targetId || '群聊会话')}</strong>
                    <small>${Number(item.count) || 0} 条近期事件</small>
                  </span>
                </label>`;
              })
              .join('')
          : '<div class="notify-bound-empty">梦璃暂无最近群聊会话，可在上方手动填写群 OpenID（多个可用逗号或换行分隔）。</div>';
        if (draft.targetType !== 'c2c') {
          const known = new Set(groupItemsData.map((item) => String(item.targetId || '').trim()));
          const unmatched = existingGroupIds.filter((id) => !known.has(id));
          targetIdInput.value = unmatched.join(', ');
        }
        boundUsersData = (Array.isArray(data.boundUsers) ? data.boundUsers : []).filter(
          (user) => user && String(user.siteUserId || '').trim()
        );
        const selected = new Set(Array.isArray(draft.targetIds) ? draft.targetIds.map(String) : []);
        boundList.innerHTML = boundUsersData.length
          ? boundUsersData
              .map((user) => {
                const siteId = String(user.siteUserId || '').trim();
                const boundDate = user.boundAt ? String(user.boundAt).slice(0, 10) : '';
                const canPrivate = user.canPrivate !== false && Boolean(String(user.userId || '').trim());
                const smallText = canPrivate
                  ? `${user.siteUsername ? `站点账号 @${user.siteUsername}` : '已绑定站点账号'}${
                      boundDate ? ` · 绑定于 ${boundDate}` : ''
                    }`
                  : '需先在 QQ 私聊梦璃机器人（建立好友/私聊关系）后才能接收私聊推送';
                return `<label class="notify-bound-option${canPrivate ? '' : ' is-disabled'}" ${
                  canPrivate ? '' : 'title="仅在群聊中绑定，无法接收私聊主动消息"'
                }>
                  <input type="checkbox" data-bound-user data-can-private="${canPrivate ? '1' : '0'}" value="${esc(
                    siteId
                  )}" ${canPrivate && selected.has(siteId) ? 'checked' : ''} ${canPrivate ? '' : 'disabled'} />
                  <span>
                    <strong>${esc(user.label || user.siteUsername || '已绑定用户')}</strong>
                    <small>${esc(smallText)}</small>
                  </span>
                </label>`;
              })
              .join('')
          : '<div class="notify-bound-empty">梦璃暂无已绑定用户，可在上方手动填写私聊目标 OpenID。</div>';
      } catch (error) {
        groupItemsData = [];
        groupList.dataset.items = '[]';
        groupList.innerHTML = '<div class="notify-bound-empty">暂无法读取梦璃最近群聊会话，可在上方手动填写群 OpenID。</div>';
        boundUsersData = [];
        boundList.innerHTML = `<div class="notify-bound-empty">${esc(
          error.message || '读取梦璃已绑定用户失败'
        )}</div>`;
      }
      syncTargetState();
    };
    loadMengliTargets();

    const collectPayload = () => {
      const targetType = targetTypeSelect.value === 'c2c' ? 'c2c' : 'group';
      let targetIds = [];
      let targetId = '';
      let targetAll = false;
      if (targetType === 'group') {
        const groupIds = [...new Set([...selectedGroupIds(), ...parseGroupIds(targetIdInput.value)])];
        targetIds = groupIds;
        targetId = groupIds.length === 1 ? groupIds[0] : '';
      } else {
        targetAll = Boolean(boundAllInput?.checked);
        targetIds = targetAll ? [] : selectedBoundIds();
        const boundActive = targetAll || targetIds.length > 0;
        targetId = boundActive ? '' : targetIdInput.value.trim();
      }
      return {
        name: form.elements.name.value.trim(),
        type: 'qqbot',
        events: selectedEvents(picker),
        remark: form.elements.remark.value.trim(),
        enabled: form.elements.enabled.checked,
        targetType,
        targetId,
        targetIds,
        targetAll,
      };
    };

    const actions = [{ label: '取消', className: 'btn-ghost' }];
    if (canTest) {
      actions.push({
        label: '发送测试',
        className: 'btn-ghost',
        onClick: async ({ button }) => {
          if (!form.reportValidity()) return false;
          const payload = collectPayload();
          const endpoint = bot
            ? `/admin/notifications/bots/${encodeURIComponent(bot.id)}/test`
            : '/admin/notifications/bots/test';
          ui.setButtonLoading(button, true, '发送中…');
          try {
            const result = await api.post(endpoint, payload);
            ui.toast(result.message || '测试消息已发送', 'success');
            if (state.tab === 'bots') {
              try {
                await reloadOverview();
              } catch {
                // 忽略刷新失败
              }
            }
          } catch (error) {
            ui.toast(error.message, 'error');
            if (state.tab === 'bots') {
              try {
                await reloadOverview();
              } catch {
                // 忽略刷新失败
              }
            }
          } finally {
            ui.setButtonLoading(button, false);
          }
          return false;
        },
      });
    }

    actions.push({
      label: bot ? '保存修改' : '创建渠道',
      className: 'btn-primary',
      onClick: async ({ close, button }) => {
        if (!form.reportValidity()) return false;
        const payload = collectPayload();
        ui.setButtonLoading(button, true, bot ? '保存中…' : '创建中…');
        try {
          if (bot) {
            await api.put(`/admin/notifications/bots/${encodeURIComponent(bot.id)}`, payload);
          } else {
            await api.post('/admin/notifications/bots', payload);
          }
        } catch (error) {
          ui.setButtonLoading(button, false);
          ui.toast(error.message, 'error');
          return false;
        }
        ui.setButtonLoading(button, false);
        close();
        try {
          await reloadOverview();
        } catch (error) {
          ui.toast(error.message, 'error');
        }
        ui.toast(bot ? '通知渠道已更新' : '通知渠道已创建', 'success');
        return true;
      },
    });

    ui.openModal({
      title: bot ? '编辑通知渠道' : '新建通知渠道',
      content,
      size: 'lg',
      actions,
    });
  }

  // ---------------------------------------------------------------- 业务通知

  function businessPill(item) {
    if (!item.available) return statusPill(false, '', item.pluginEnabled ? '插件未就绪' : '插件已停用');
    return item.enabled ? statusPill(true, '通知能力已启用', '') : statusPill(false, '', '通知能力已停用');
  }

  function businessCardHtml(item) {
    const toggleDisabled = !item.available || !canEdit;
    return `
      <article class="notify-business-card${item.available ? '' : ' is-disabled'}" data-plugin-id="${esc(item.pluginId)}">
        <div class="notify-business-head">
          <span class="notify-business-icon">${icon(item.icon || 'bell')}</span>
          <div class="notify-business-title">
            <strong>${esc(item.capabilityTitle || item.pluginName)}</strong>
            <small>${esc(item.pluginName)} · v${esc(item.pluginVersion || '1.0.0')}</small>
          </div>
          ${businessPill(item)}
        </div>
        <p class="notify-business-desc">${esc(
          item.capabilityDescription || item.pluginDescription || '该插件提供通知能力。'
        )}</p>
        <div class="notify-business-meta">
          <span>${icon('puzzle')}插件 ID：<code>${esc(item.pluginId)}</code></span>
          ${item.pluginAuthor ? `<span>${icon('user')}作者：${esc(item.pluginAuthor)}</span>` : ''}
        </div>
        ${
          item.available
            ? ''
            : `<div class="notify-permission-note">${icon('circle-alert')}<span>${
                item.pluginEnabled
                  ? '插件尚未成功加载，暂时无法切换通知能力。'
                  : '插件已停用，请先在插件管理中启用后再开启通知能力。'
              } <a class="notify-inline-link" href="#/admin/plugins">前往插件管理</a></span></div>`
        }
        <label class="switch-field notify-business-switch">
          <span><strong>启用通知能力</strong><small>${
            item.available
              ? '关闭后该插件将停止发送通知，包括自动提醒与测试消息。'
              : '插件不可用时无法修改通知能力状态。'
          }</small></span>
          <input type="checkbox" data-business-toggle="${esc(item.pluginId)}" ${
            item.enabled ? 'checked' : ''
          } ${toggleDisabled ? 'disabled' : ''} />
        </label>
        <div class="notify-business-actions">
          ${
            item.available && item.managerPath
              ? `<a class="btn btn-primary" href="${esc(item.managerPath)}">${icon('arrow')}前往通知管理</a>`
              : `<button class="btn btn-primary" type="button" disabled>${icon('arrow')}前往通知管理</button>`
          }
        </div>
      </article>
    `;
  }

  function renderBusinessTab() {
    const business = state.overview.business || {};
    const items = Array.isArray(business.items) ? business.items : [];
    const smtpHint = business.smtpReady
      ? ''
      : `<div class="notify-permission-note">${icon('circle-alert')}<span>平台邮件服务尚未就绪，依赖邮件的通知插件可能无法实际发送。<button type="button" class="notify-inline-link" data-goto-tab="email">前往「邮件通知」配置 SMTP</button></span></div>`;
    return `
      <div class="notify-business-intro">
        <p class="panel-lead">这里自动展示在插件清单中声明了通知能力的插件。可在此统一启用或停用插件的通知能力；具体通知配置、收件人和测试发送请前往各插件的通知管理页。</p>
      </div>
      ${smtpHint}
      ${
        items.length
          ? `<div class="notify-business-grid">${items.map(businessCardHtml).join('')}</div>`
          : `<div class="panel">${ui.emptyState(
              '暂无可用的通知插件',
              '插件在 plugin.json 中声明 notification 能力后会自动出现在这里。',
              ''
            )}</div>`
      }
    `;
  }

  function bindBusinessTab(view) {
    view.onclick = (event) => {
      const goto = event.target.closest('[data-goto-tab]');
      if (!goto) return;
      state.tab = goto.dataset.gotoTab;
      renderActiveTab();
    };
    view.querySelectorAll('[data-business-toggle]').forEach((input) => {
      input.addEventListener('change', async () => {
        if (!canEdit || input.disabled) return;
        const pluginId = input.dataset.businessToggle;
        const enabled = input.checked;
        input.disabled = true;
        try {
          const result = await api.put(`/admin/notifications/business/${encodeURIComponent(pluginId)}`, {
            enabled,
          });
          state.overview.business = result.business;
          renderActiveTab();
          ui.toast(enabled ? '已启用该插件的通知能力' : '已停用该插件的通知能力', 'success');
        } catch (error) {
          input.checked = !enabled;
          input.disabled = false;
          ui.toast(error.message, 'error');
        }
      });
    });
  }

  // ---------------------------------------------------------------- 消息模板

  const PREVIEW_VARS = {
    siteName: '星空社',
    title: '新用户注册',
    content: '星河（@xinghe）已完成注册。\n邮箱：xinghe@example.com\n用户 ID：10001',
    event: 'user.registered',
    eventLabel: '新用户注册',
    time: '2026-12-18 20:30:00',
    url: `${location.origin}/#/admin/users`,
    username: 'xinghe',
    nickname: '星河',
    email: 'xinghe@example.com',
    userId: '10001',
    textureName: '星空披风',
    textureType: '披风',
    textureVisibility: '公开',
    playerName: 'XingHe',
    ownerName: '星河',
  };

  function renderPreviewText(template) {
    let text = template || '';
    for (const [key, value] of Object.entries(PREVIEW_VARS)) {
      text = text.replaceAll(`{${key}}`, value);
    }
    return text;
  }

  function renderTemplatesTab() {
    const { templates, templateVariables, siteName } = state.overview;
    const disabled = canEdit ? '' : 'disabled';
    const title = renderPreviewText(templates.titleTemplate)
      .replace(/[\r\n]+/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 240);
    const body = renderPreviewText(templates.bodyTemplate).trim();
    return `
      <div class="notify-layout">
        <form class="panel form-stack" data-template-form>
          <div class="panel-head">
            <div><p class="eyebrow">MESSAGE TEMPLATE</p><h3>消息模板</h3></div>
            <span class="type-pill muted">仅用于机器人通知</span>
          </div>
          ${canEdit ? '' : permissionNotice('system:notification:edit')}
          <p class="panel-lead">同一套模板用于梦璃（QQ 机器人）通知消息。留空保存会恢复默认模板；修改后立即对后续机器人通知生效。</p>
          <label class="field">
            <span>标题模板</span>
            <input name="titleTemplate" maxlength="240" value="${esc(templates.titleTemplate)}" data-template-input ${disabled} />
            <small class="field-hint">用于机器人消息标题；换行会替换为空格，最长 240 个字符。</small>
          </label>
          <label class="field">
            <span>正文模板</span>
            <textarea name="bodyTemplate" rows="9" maxlength="10000" data-template-input ${disabled}>${esc(
              templates.bodyTemplate
            )}</textarea>
            <small class="field-hint">用于机器人消息内容；最长 10000 个字符。</small>
          </label>
          <div class="form-error" data-template-error hidden></div>
          ${
            canEdit
              ? `<div class="notify-form-actions"><button class="btn btn-primary" type="submit">${icon('save')}保存消息模板</button></div>`
              : ''
          }
        </form>
        <div class="notify-side">
          <div class="panel">
            <div class="panel-head"><div><p class="eyebrow">PREVIEW</p><h3>实时预览</h3></div></div>
            <div class="notify-preview">
              <div class="notify-preview-subject" data-preview-title>${esc(title || '（标题为空）')}</div>
              <pre class="notify-code-block" data-preview-body>${esc(body || '（正文为空）')}</pre>
            </div>
            <p class="field-hint">预览使用「新用户注册」示例事件数据，实际发送时会替换为真实事件内容。</p>
          </div>
          <div class="panel">
            <div class="panel-head"><div><p class="eyebrow">VARIABLES</p><h3>可用变量</h3></div></div>
            <p class="field-hint">点击变量可插入到最近编辑的标题或正文输入框；不适用于当前事件的变量会渲染为空字符串。</p>
            <div class="notify-vars">${renderTemplateVars(templateVariables)}</div>
          </div>
        </div>
      </div>
    `;
  }

  function insertAtCursor(input, text) {
    const start = input.selectionStart ?? input.value.length;
    const end = input.selectionEnd ?? input.value.length;
    input.value = input.value.slice(0, start) + text + input.value.slice(end);
    const position = start + text.length;
    input.focus();
    input.setSelectionRange?.(position, position);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  }

  function bindTemplatesTab(view) {
    const form = view.querySelector('[data-template-form]');
    if (!form) return;
    const titleInput = form.elements.titleTemplate;
    const bodyInput = form.elements.bodyTemplate;
    const previewTitle = view.querySelector('[data-preview-title]');
    const previewBody = view.querySelector('[data-preview-body]');
    const errorBox = form.querySelector('[data-template-error]');
    const siteName = state.overview.siteName || PREVIEW_VARS.siteName;
    let lastInput = bodyInput;

    const updatePreview = () => {
      for (const [key, value] of Object.entries({ ...PREVIEW_VARS, siteName })) {
        PREVIEW_VARS[key] = value;
      }
      const title = renderPreviewText(titleInput.value)
        .replace(/[\r\n]+/g, ' ')
        .replace(/\s+/g, ' ')
        .trim()
        .slice(0, 240);
      const body = renderPreviewText(bodyInput.value).trim();
      if (previewTitle) previewTitle.textContent = title || '（标题为空）';
      if (previewBody) previewBody.textContent = body || '（正文为空）';
    };
    titleInput.addEventListener('focus', () => {
      lastInput = titleInput;
    });
    bodyInput.addEventListener('focus', () => {
      lastInput = bodyInput;
    });
    titleInput.addEventListener('input', updatePreview);
    bodyInput.addEventListener('input', updatePreview);
    view.querySelectorAll('[data-var]').forEach((button) => {
      button.addEventListener('click', () => {
        if (!canEdit) return;
        insertAtCursor(lastInput || bodyInput, `{${button.dataset.var}}`);
      });
    });
    form.addEventListener('submit', async (event) => {
      event.preventDefault();
      if (!canEdit) return;
      if (errorBox) errorBox.hidden = true;
      const button = form.querySelector('button[type="submit"]');
      ui.setButtonLoading(button, true, '保存中…');
      try {
        const result = await api.put('/admin/notifications/templates', {
          titleTemplate: titleInput.value,
          bodyTemplate: bodyInput.value,
        });
        state.overview.templates = result.templates;
        renderActiveTab();
        ui.toast('消息模板已保存，后续通知将使用新模板', 'success');
      } catch (error) {
        ui.setButtonLoading(button, false);
        if (errorBox) {
          errorBox.hidden = false;
          errorBox.textContent = error.message;
        }
      }
    });
  }

  // ---------------------------------------------------------------- 通知记录

  function renderLogsTab() {
    const filters = state.logFilters;
    return `
      <div class="panel table-panel notify-log-panel">
        <div class="notify-log-toolbar">
          <div class="filter-chips">
            <span class="notify-log-scope">${icon('mail')}平台外发邮件</span>
            <span class="chip-divider"></span>
            <button class="chip${filters.failedOnly ? ' is-active' : ''}" type="button" data-log-failed>${icon(
              'circle-alert'
            )}仅失败</button>
          </div>
          <div class="notify-log-tools">
            <label class="search-box">
              ${icon('search')}
              <input type="search" placeholder="搜索邮件主题、说明、类型或收件人" data-log-search value="${esc(
                filters.keyword
              )}" />
            </label>
            ${
              canEdit
                ? `<button class="btn btn-ghost btn-sm danger-text" type="button" data-action="clear-logs">${icon(
                    'trash'
                  )}清空记录</button>`
                : ''
            }
          </div>
        </div>
        <div data-log-table>${ui.loadingBlock('正在读取邮件发送记录…')}</div>
      </div>
      <div data-log-pager></div>
    `;
  }

  function logTableHtml(data) {
    const items = data.items || [];
    if (!items.length) {
      return emptyTable('没有符合条件的邮件发送记录', 'history');
    }
    return `
      <table class="data-table notify-log-table" data-table-key="admin-notification-logs">
        <thead>
          <tr>
            <th>时间</th>
            <th>类型</th>
            <th>邮件</th>
            <th>收件人</th>
            <th>结果</th>
            <th class="table-actions-col">操作</th>
          </tr>
        </thead>
        <tbody>
          ${items
            .map(
              (log) => `
            <tr>
              <td data-label="时间"><span class="notify-log-time">${ui.formatDate(log.createdAt, { time: true })}</span></td>
              <td data-label="类型">
                <div class="notify-log-channel">
                  <strong>${esc(log.eventLabel)}</strong>
                  <code>${esc(log.event)}</code>
                </div>
              </td>
              <td data-label="邮件">
                <div class="notify-log-msg">
                  <strong>${esc(log.title)}</strong>
                  <span title="${esc(log.content)}">${esc(log.content)}</span>
                </div>
              </td>
              <td data-label="收件人"><code class="notify-log-target" title="${esc(log.target)}">${esc(log.target)}</code></td>
              <td data-label="结果">
                ${statusPill(log.success, '成功', '失败')}
                ${
                  log.error
                    ? `<div class="notify-log-error" title="${esc(log.error)}">${esc(log.error)}</div>`
                    : ''
                }
                <small class="notify-log-duration">${Number(log.durationMs) || 0} ms</small>
              </td>
              <td data-label="操作" class="table-actions">
                <button class="btn btn-ghost btn-sm" type="button" data-log-view="${log.id}">${icon('search')}详情</button>
              </td>
            </tr>
          `
            )
            .join('')}
        </tbody>
      </table>
    `;
  }

  function openLogDetail(log) {
    const content = document.createElement('div');
    content.innerHTML = `
      <div class="notify-log-detail">
        <dl class="runtime-list">
          <div><dt>状态</dt><dd>${statusPill(log.success, '发送成功', '发送失败')}</dd></div>
          <div><dt>发送时间</dt><dd>${ui.formatDate(log.createdAt, { time: true })}</dd></div>
          <div><dt>邮件类型</dt><dd>${esc(log.eventLabel)} <code>${esc(log.event)}</code></dd></div>
          <div><dt>收件人</dt><dd><code>${esc(log.target)}</code></dd></div>
          <div><dt>耗时</dt><dd>${Number(log.durationMs) || 0} ms</dd></div>
        </dl>
        <div>
          <h4 class="panel-subtitle">邮件主题</h4>
          <div class="notify-detail-box">${esc(log.title)}</div>
        </div>
        <div>
          <h4 class="panel-subtitle">发送说明</h4>
          <pre class="notify-code-block">${esc(log.content)}</pre>
        </div>
        ${
          log.error
            ? `<div><h4 class="panel-subtitle">错误信息</h4><pre class="notify-code-block is-error">${esc(
                log.error
              )}</pre></div>`
            : ''
        }
      </div>
    `;
    ui.openModal({
      title: '邮件发送详情',
      content,
      size: 'md',
      actions: [{ label: '关闭', className: 'btn-primary' }],
    });
  }

  function bindLogsTab(view) {
    const tableHost = view.querySelector('[data-log-table]');
    const pagerHost = view.querySelector('[data-log-pager]');
    const searchInput = view.querySelector('[data-log-search]');
    const request = { seq: 0 };

    async function loadLogs() {
      if (!tableHost) return;
      const seq = ++request.seq;
      tableHost.innerHTML = ui.loadingBlock('正在读取邮件发送记录…');
      const filters = state.logFilters;
      const params = { page: filters.page, perPage: filters.perPage };
      if (filters.failedOnly) params.status = 'FAILED';
      if (filters.keyword) params.q = filters.keyword;
      try {
        const data = await api.get('/admin/notifications/logs', params);
        if (seq !== request.seq) return;
        state.logs = data;
        tableHost.innerHTML = logTableHtml(data);
        if (pagerHost) {
          pagerHost.innerHTML = pagerHtml(data.page, data.pages, data.total, filters.perPage);
          bindPager(
            pagerHost,
            (page) => {
              filters.page = page;
              loadLogs();
            },
            (size) => {
              filters.perPage = size;
              filters.page = 1;
              loadLogs();
            }
          );
        }
      } catch (error) {
        if (seq !== request.seq) return;
        tableHost.innerHTML = emptyTable(error.message, 'circle-alert');
        if (pagerHost) pagerHost.innerHTML = '';
      }
    }

    view.onclick = async (event) => {
      const failedButton = event.target.closest('[data-log-failed]');
      if (failedButton) {
        state.logFilters.failedOnly = !state.logFilters.failedOnly;
        state.logFilters.page = 1;
        failedButton.classList.toggle('is-active', state.logFilters.failedOnly);
        await loadLogs();
        return;
      }
      const viewButton = event.target.closest('[data-log-view]');
      if (viewButton) {
        const id = Number(viewButton.dataset.logView);
        const log = (state.logs.items || []).find((item) => Number(item.id) === id);
        if (log) openLogDetail(log);
        return;
      }
      const actionButton = event.target.closest('[data-action="clear-logs"]');
      if (actionButton) {
        if (!canEdit) return;
        const confirmed = await ui.confirmDialog({
          title: '清空邮件发送记录',
          message: '所有平台外发邮件记录都会被删除，此操作不可撤销，确定继续吗？',
          confirmText: '清空记录',
          danger: true,
        });
        if (!confirmed) return;
        actionButton.disabled = true;
        try {
          await api.del('/admin/notifications/logs');
          state.logFilters.page = 1;
          ui.toast('邮件发送记录已清空', 'success');
          await reloadOverview();
        } catch (error) {
          actionButton.disabled = false;
          ui.toast(error.message, 'error');
        }
      }
    };

    searchInput?.addEventListener(
      'input',
      ui.debounce(() => {
        state.logFilters.keyword = searchInput.value.trim();
        state.logFilters.page = 1;
        loadLogs();
      }, 300)
    );

    loadLogs();
  }

  await init();
}
