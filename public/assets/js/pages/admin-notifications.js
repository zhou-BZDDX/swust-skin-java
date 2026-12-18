import { api } from '../api.js';
import { can } from '../authz-client.js';
import { bindPager, pagerHtml } from '../admin-pagination.js';
import { icon } from '../icons.js';
import * as ui from '../ui.js';

const esc = ui.escapeHtml;
const TABS = ['email', 'bots', 'business', 'templates', 'logs'];
const TAB_HINTS = {
  email: 'SMTP 配置对验证码邮件、插件邮件与通知邮件统一生效',
  bots: '渠道保存后立即生效，签名密钥仅保存在服务端',
  business: '整合反馈插件与故障邮件通知的配置、状态和测试发送',
  templates: '邮件与机器人共用同一套消息模板',
  logs: '最多保留最近 1000 条投递记录',
};
const BOT_ICONS = {
  qqbot: 'bot-message-square',
  dingtalk: 'message-square',
  feishu: 'send',
  wecom: 'messages-square',
  webhook: 'link',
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
const BOT_PLACEHOLDERS = {
  dingtalk: 'https://oapi.dingtalk.com/robot/send?access_token=...',
  feishu: 'https://open.feishu.cn/open-apis/bot/v2/hook/...',
  wecom: 'https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=...',
  webhook: 'https://example.com/hooks/notify',
};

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

function renderEventPicker(events, selected, disabled, extraAttrs = '') {
  const selectedSet = new Set(Array.isArray(selected) ? selected : []);
  const allSelected = selectedSet.has('*');
  return `
    <div class="notify-event-picker" data-event-picker data-disabled="${disabled ? 'true' : 'false'}" ${extraAttrs}>
      <label class="notify-event-option notify-event-option-all">
        <input type="checkbox" data-event-all ${allSelected ? 'checked' : ''} ${disabled ? 'disabled' : ''} />
        <span>
          <strong>全部事件</strong>
          <small>订阅所有平台事件，后续新增事件也会自动接收（<code>*</code>）。</small>
        </span>
      </label>
      <div class="notify-event-grid">
        ${events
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
      <p class="field-hint" data-event-empty hidden>未选择任何事件，该渠道不会自动发送通知。</p>
    </div>
  `;
}

function bindEventPicker(container) {
  if (!container) return;
  const allBox = container.querySelector('[data-event-all]');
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
    if (emptyHint) emptyHint.hidden = all || boxes.some((box) => box.checked);
  };
  allBox?.addEventListener('change', sync);
  boxes.forEach((box) => box.addEventListener('change', sync));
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
    logFilters: { kind: 'all', failedOnly: false, keyword: '', page: 1, perPage: 10 },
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
          <p>统一管理平台邮件与群机器人通知，配置 SMTP、订阅站点事件、编辑消息模板并追踪每次投递。</p>
        </div>
        <div class="admin-head-actions">
          <button class="btn btn-ghost" type="button" data-action="refresh-notifications">${icon('refresh')}刷新配置</button>
        </div>
      </section>
      <section class="stat-grid" data-notify-stats></section>
      <div class="notify-tabs-row">
        <div class="segmented notify-tabs" role="tablist" aria-label="通知管理分类">
          <button type="button" data-tab="email" role="tab">${icon('mail')}<span>邮件通知</span></button>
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
    const emailText = summary.emailReady ? '已启用' : '未启用';
    const emailHint = summary.emailReady
      ? `触发时发送至 ${summary.emailRecipients ?? 0} 个邮箱`
      : summary.mailReady
        ? 'SMTP 已就绪，邮件通知尚未启用'
        : '请完善 SMTP 配置并启用邮件服务';
    host.innerHTML = `
      <article class="stat-card">
        <span class="stat-icon">${icon('mail')}</span>
        <div><strong>${esc(emailText)}</strong><span>邮件通道</span></div>
        <small>${esc(emailHint)}</small>
      </article>
      ${
        botAvailable
          ? `<article class="stat-card">
        <span class="stat-icon">${icon('bot')}</span>
        <div><strong>${summary.enabledBots ?? 0}/${summary.bots ?? 0}</strong><span>机器人通道启用</span></div>
        <small>QQ 机器人 / 钉钉 / 飞书 / 企业微信 / Webhook</small>
      </article>`
          : ''
      }
      <article class="stat-card">
        <span class="stat-icon">${icon('circle-check')}</span>
        <div><strong>${summary.sentToday ?? 0}</strong><span>今日发送成功</span></div>
        <small>包含测试消息与自动通知</small>
      </article>
      <article class="stat-card">
        <span class="stat-icon">${icon('circle-alert')}</span>
        <div><strong>${summary.failedToday ?? 0}</strong><span>今日发送失败</span></div>
        <small>累计 ${summary.totalLogs ?? 0} 条通知记录</small>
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
    const { email, events, testEmail } = state.overview;
    const disabled = canEdit ? '' : 'disabled';
    const channelReady = Boolean(email.enabled && email.smtpReady);
    return `
      <div class="notify-layout">
        <form class="panel form-stack" data-email-form>
          <div class="panel-head">
            <div><p class="eyebrow">EMAIL CHANNEL</p><h3>邮件通知</h3></div>
            ${statusPill(channelReady, '可用', email.enabled ? '未就绪' : '已关闭')}
          </div>
          ${canEdit ? '' : permissionNotice('system:notification:edit')}
          <label class="switch-field">
            <span><strong>启用邮件通知</strong><small>平台事件触发时，向下方接收邮箱发送提醒邮件。</small></span>
            <input type="checkbox" name="enabled" ${email.enabled ? 'checked' : ''} ${disabled} />
          </label>
          <label class="switch-field">
            <span><strong>启用平台邮件服务</strong><small>统一控制全部外发邮件；关闭后注册、找回密码等验证码邮件与通知邮件都无法发送。</small></span>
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

          <div class="notify-section-title">${icon('inbox')}<span>接收与订阅</span></div>
          <div class="notify-config-grid">
            <label class="field">
              <span>单日接收上限（按收件邮箱）</span>
              <input name="receiveLimit" type="number" min="1" max="1000" step="1" required value="${
                Number(email.receiveLimit) || 10
              }" ${disabled} />
              <small class="field-hint">同一邮箱每天最多收到的平台通知邮件数量（1–1000）；测试邮件不计入。</small>
            </label>
            <label class="field">
              <span>单日发送上限（平台总计）</span>
              <input name="sendLimit" type="number" min="1" max="1000" step="1" required value="${
                Number(email.sendLimit) || 10
              }" ${disabled} />
              <small class="field-hint">平台每天最多发送的通知邮件总数（1–1000），超出后当天剩余通知将跳过发送。</small>
            </label>
          </div>
          <label class="field">
            <span>接收邮箱</span>
            <textarea name="recipients" rows="3" placeholder="${esc(email.defaultRecipient || 'admin@example.com')}" ${disabled}>${esc(
              (email.recipients || []).join('\n')
            )}</textarea>
            <small class="field-hint">每行一个邮箱，最多 20 个。留空时默认发送到管理员邮箱 ${
              esc(email.defaultRecipient || '—')
            }。</small>
          </label>
          <div class="field">
            <span>订阅事件</span>
            ${renderEventPicker(events, email.events, !canEdit, 'data-email-event-picker')}
          </div>
          <div class="form-error" data-email-error hidden></div>
          ${
            canEdit
              ? `<div class="notify-form-actions"><button class="btn btn-primary" type="submit">${icon('save')}保存邮件配置</button></div>`
              : ''
          }
        </form>

        <div class="notify-side">
          <div class="panel">
            <div class="panel-head">
              <div><p class="eyebrow">STATUS</p><h3>通道状态</h3></div>
              ${statusPill(channelReady, '可用', '未就绪')}
            </div>
            <dl class="runtime-list">
              <div><dt>邮件通知</dt><dd>${email.enabled ? '已启用' : '已关闭'}</dd></div>
              <div><dt>平台邮件服务</dt><dd>${email.serviceEnabled ? '已启用' : '已关闭'}</dd></div>
              <div><dt>SMTP 配置</dt><dd>${email.smtpReady ? '完整可用' : '未就绪'}</dd></div>
              <div><dt>发信服务器</dt><dd><code>${email.host ? `${esc(email.host)}:${email.port}${email.ssl ? ' / SSL' : ''}` : '未填写'}</code></dd></div>
              <div><dt>发件人</dt><dd>${email.from ? `${esc(email.fromName || '')} &lt;${esc(email.from)}&gt;` : '未配置'}</dd></div>
              <div><dt>接收邮箱</dt><dd>${(email.recipients || []).length} 个</dd></div>
              <div><dt>今日已发送</dt><dd>${Number(email.sentToday) || 0} / ${Number(email.sendLimit) || 10}</dd></div>
            </dl>
            <div class="panel-divider"></div>
            <form class="form-stack notify-test-box" data-email-test-form>
              <div>
                <h4 class="panel-subtitle">发送测试邮件</h4>
                <p class="field-hint">测试会使用最近保存的 SMTP 配置与「消息模板」中的当前模板。</p>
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
            <div class="notify-note">${icon('shield-check')}<span>SMTP 密码仅保存在服务端，页面不会回显。保存后立即生效，无需重启服务。</span></div>
          </div>
          <div class="panel">
            <div class="panel-head"><div><p class="eyebrow">EVENTS</p><h3>已接入事件</h3></div></div>
            <div class="notify-event-legend">
              ${events
                .map(
                  (event) => `
                <div>
                  <strong>${esc(event.label)}</strong>
                  <code>${esc(event.key)}</code>
                  <small>${esc(event.description)}</small>
                </div>`
                )
                .join('')}
            </div>
            <p class="field-hint">宿主通过事件总线分发的其他事件可被「全部事件（*）」订阅，便于后续扩展。</p>
          </div>
        </div>
      </div>
    `;
  }

  function bindEmailTab(view) {
    const form = view.querySelector('[data-email-form]');
    const picker = view.querySelector('[data-email-event-picker]');
    const errorBox = form?.querySelector('[data-email-error]');
    bindEventPicker(picker);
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
      const receiveLimit = Number(form.elements.receiveLimit.value);
      const sendLimit = Number(form.elements.sendLimit.value);
      if (!Number.isInteger(receiveLimit) || receiveLimit < 1 || receiveLimit > 1000) {
        if (errorBox) {
          errorBox.hidden = false;
          errorBox.textContent = '单日接收上限需为 1–1000 的整数';
        }
        return;
      }
      if (!Number.isInteger(sendLimit) || sendLimit < 1 || sendLimit > 1000) {
        if (errorBox) {
          errorBox.hidden = false;
          errorBox.textContent = '单日发送上限需为 1–1000 的整数';
        }
        return;
      }
      const button = form.querySelector('button[type="submit"]');
      const portRaw = form.elements.port.value.trim();
      ui.setButtonLoading(button, true, '保存中…');
      const payload = {
        enabled: form.elements.enabled.checked,
        receiveLimit,
        sendLimit,
        serviceEnabled: form.elements.serviceEnabled.checked,
        host: form.elements.host.value.trim(),
        port: portRaw === '' ? 465 : Number(portRaw),
        ssl: form.elements.ssl.value === '1',
        username: form.elements.username.value.trim(),
        password: form.elements.password.value,
        clearPassword: Boolean(form.elements.clearPassword?.checked),
        from: form.elements.from.value.trim(),
        fromName: form.elements.fromName.value.trim(),
        recipients: form.elements.recipients.value,
        events: selectedEvents(picker),
      };
      try {
        const result = await api.put('/admin/notifications/email', payload);
        state.overview.email = result.email;
        state.overview.summary = result.summary;
        renderStats();
        renderActiveTab();
        ui.toast('邮件通知配置已保存并生效', 'success');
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
              <small>${esc(bot.typeLabel)}${
                bot.type === 'qqbot'
                  ? bot.appSecretConfigured
                    ? ' · 已配置 AppSecret'
                    : ''
                  : bot.secretConfigured
                    ? ' · 已配置签名密钥'
                    : ''
              }</small>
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
    const { bots } = state.overview;
    return `
      <div class="notify-mengli-bar">
        ${icon('bot')}
        <span>机器人通知与「梦璃」插件联动，仅当梦璃插件启用时显示并发送；QQ 官方机器人可直接读取梦璃最近会话作为推送目标。</span>
        <a class="notify-inline-link" href="#/plugin/mengli?tab=settings">打开梦璃设置</a>
      </div>
      <div class="notify-tab-head">
        <p class="panel-lead">支持 QQ 官方机器人、钉钉、飞书、企业微信群机器人与通用 Webhook。新建渠道后立即生效，AppSecret、签名密钥等凭据只保存在服务端，不会回显。</p>
        ${
          canEdit
            ? `<button class="btn btn-primary" type="button" data-action="create-bot">${icon('plus')}新建机器人</button>`
            : ''
        }
      </div>
      ${
        bots.length
          ? `<div class="notify-bot-grid">${bots.map(botCardHtml).join('')}</div>`
          : `<div class="panel">${ui.emptyState(
              '还没有机器人通知渠道',
              '添加 QQ 官方机器人、钉钉、飞书、企业微信群机器人或通用 Webhook，把平台事件实时推送到群聊或业务系统。',
              canEdit ? `<button class="btn btn-primary" type="button" data-action="create-bot">${icon('plus')}新建机器人</button>` : ''
            )}</div>`
      }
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
    const { events, botTypes } = state.overview;
    const draft = bot || {
      name: '',
      type: 'qqbot',
      webhookUrl: '',
      appId: '',
      targetType: 'group',
      targetId: '',
      sandbox: false,
      secretConfigured: false,
      appSecretConfigured: false,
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
            <select name="type">
              ${botTypes
                .map(
                  (type) =>
                    `<option value="${esc(type.value)}" ${type.value === draft.type ? 'selected' : ''}>${esc(
                      type.label
                    )}</option>`
                )
                .join('')}
            </select>
          </label>
        </div>
        <p class="notify-type-hint" data-bot-hint></p>

        <div class="form-stack" data-bot-qq-fields>
          <div class="form-grid two">
            <label class="field">
              <span>机器人 AppID</span>
              <input name="appId" maxlength="64" value="${esc(
                draft.appId || ''
              )}" placeholder="QQ 开放平台机器人 AppID" autocomplete="off" spellcheck="false" />
            </label>
            <label class="field">
              <span>机器人 AppSecret</span>
              <input name="appSecret" type="password" maxlength="500" autocomplete="new-password" placeholder="${
                draft.appSecretConfigured ? '已配置，留空保持不变' : '请输入 AppSecret'
              }" />
              ${
                draft.appSecretConfigured
                  ? '<span class="notify-inline-check"><input type="checkbox" name="clearAppSecret" />清除已保存的 AppSecret</span>'
                  : ''
              }
            </label>
          </div>
          <label class="field">
            <span>从梦璃最近会话选择（可选）</span>
            <select name="mengliTarget"><option value="">正在读取梦璃最近会话…</option></select>
            <small class="field-hint">读取梦璃插件最近收到的群聊 / 私聊会话，选择后自动填入下方目标类型与 OpenID；也可以直接手动填写。</small>
          </label>
          <div class="form-grid two">
            <label class="field">
              <span>推送目标</span>
              <select name="targetType">
                <option value="group" ${draft.targetType !== 'c2c' ? 'selected' : ''}>群聊（群 OpenID）</option>
                <option value="c2c" ${draft.targetType === 'c2c' ? 'selected' : ''}>私聊（用户 OpenID）</option>
              </select>
            </label>
            <label class="field">
              <span>目标 OpenID</span>
              <input name="targetId" maxlength="200" value="${esc(
                draft.targetId || ''
              )}" placeholder="群聊或用户的 OpenID" autocomplete="off" spellcheck="false" />
            </label>
          </div>
          <label class="notify-inline-check notify-qq-sandbox">
            <input type="checkbox" name="sandbox" ${draft.sandbox ? 'checked' : ''} />
            使用 QQ 机器人沙箱环境（sandbox.api.bot.qq.com）
          </label>
          <p class="field-hint">与机器人桥接使用同一套 QQ 开放平台 AppID / AppSecret，通过机器人接口主动发送消息：群聊调用 <code>/v2/groups/{openid}/messages</code>，私聊调用 <code>/v2/users/{openid}/messages</code>。请确保机器人已加入目标群或允许接收私聊。</p>
        </div>

        <div class="form-stack" data-bot-webhook-fields>
          <label class="field">
            <span>Webhook 地址</span>
            <input name="webhookUrl" type="url" maxlength="2000" value="${esc(
              draft.webhookUrl || ''
            )}" placeholder="https://..." autocomplete="off" spellcheck="false" />
          </label>
          <label class="field" data-bot-secret-field>
            <span data-bot-secret-label>签名密钥</span>
            <input name="secret" type="password" maxlength="500" autocomplete="new-password" placeholder="${
              draft.secretConfigured ? '已配置，留空保持不变' : '未开启签名校验可留空'
            }" />
            <small class="field-hint" data-bot-secret-hint></small>
            ${
              draft.secretConfigured
                ? '<span class="notify-inline-check"><input type="checkbox" name="clearSecret" />清除已保存的签名密钥</span>'
                : ''
            }
          </label>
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
    const typeSelect = form.elements.type;
    const hint = content.querySelector('[data-bot-hint]');
    const qqFields = content.querySelector('[data-bot-qq-fields]');
    const webhookFields = content.querySelector('[data-bot-webhook-fields]');
    const secretField = content.querySelector('[data-bot-secret-field]');
    const secretLabel = content.querySelector('[data-bot-secret-label]');
    const secretHint = content.querySelector('[data-bot-secret-hint]');
    const webhookInput = form.elements.webhookUrl;
    const picker = content.querySelector('[data-bot-event-picker]');
    bindEventPicker(picker);
    const mengliTargetSelect = form.elements.mengliTarget;
    const loadMengliTargets = async () => {
      if (!mengliTargetSelect) return;
      try {
        const data = await api.get('/admin/notifications/bots/mengli-targets');
        const items = Array.isArray(data.items) ? data.items : [];
        mengliTargetSelect.dataset.targets = JSON.stringify(items);
        mengliTargetSelect.innerHTML = items.length
          ? `<option value="">手动填写 / 不选择</option>` +
            items
              .map(
                (item, index) =>
                  `<option value="${index}">${esc(item.label)} · ${Number(item.count) || 0} 条近期事件</option>`
              )
              .join('')
          : '<option value="">梦璃暂无最近会话，请手动填写</option>';
      } catch (error) {
        mengliTargetSelect.dataset.targets = '[]';
        mengliTargetSelect.innerHTML = `<option value="">${esc(
          error.message || '读取梦璃最近会话失败'
        )}</option>`;
      }
    };
    mengliTargetSelect?.addEventListener('change', () => {
      if (!mengliTargetSelect.value) return;
      const items = JSON.parse(mengliTargetSelect.dataset.targets || '[]');
      const chosen = items[Number(mengliTargetSelect.value)];
      if (!chosen) return;
      form.elements.targetType.value = chosen.targetType === 'c2c' ? 'c2c' : 'group';
      form.elements.targetId.value = chosen.targetId || '';
    });
    let mengliLoaded = false;
    const ensureMengliTargets = () => {
      if (typeSelect.value === 'qqbot' && !mengliLoaded) {
        mengliLoaded = true;
        loadMengliTargets();
      }
    };

    const syncType = () => {
      const type = typeSelect.value;
      const meta = botTypes.find((item) => item.value === type);
      const isQq = type === 'qqbot';
      hint.textContent = meta?.hint || '';
      qqFields.hidden = !isQq;
      webhookFields.hidden = isQq;
      form.elements.appId.required = isQq;
      form.elements.targetId.required = isQq;
      form.elements.appSecret.required = isQq && !(bot && bot.type === 'qqbot' && bot.appSecretConfigured);
      webhookInput.required = !isQq;
      if (isQq) {
        ensureMengliTargets();
        return;
      }
      const needsSecret = Boolean(meta?.needsSecret);
      secretField.hidden = !needsSecret;
      if (type === 'dingtalk') {
        secretLabel.textContent = '加签密钥';
        secretHint.textContent = '钉钉机器人安全设置选择「加签」时填写，密钥通常以 SEC 开头；未开启加签可留空。';
      } else if (type === 'feishu') {
        secretLabel.textContent = '签名密钥';
        secretHint.textContent = '飞书机器人安全设置开启「签名校验」时填写；未开启可留空。';
      }
      webhookInput.placeholder = BOT_PLACEHOLDERS[type] || 'https://...';
    };
    typeSelect.addEventListener('change', syncType);
    syncType();

    const collectPayload = () => {
      const type = typeSelect.value;
      const meta = botTypes.find((item) => item.value === type);
      const payload = {
        name: form.elements.name.value.trim(),
        type,
        events: selectedEvents(picker),
        remark: form.elements.remark.value.trim(),
        enabled: form.elements.enabled.checked,
      };
      if (type === 'qqbot') {
        payload.appId = form.elements.appId.value.trim();
        payload.targetType = form.elements.targetType.value;
        payload.targetId = form.elements.targetId.value.trim();
        payload.sandbox = form.elements.sandbox.checked;
        const appSecret = form.elements.appSecret?.value || '';
        if (appSecret.trim()) payload.appSecret = appSecret.trim();
        if (form.elements.clearAppSecret?.checked) payload.clearSecret = true;
      } else {
        payload.webhookUrl = form.elements.webhookUrl.value.trim();
        if (meta?.needsSecret) {
          const secret = form.elements.secret?.value || '';
          if (secret.trim()) payload.secret = secret.trim();
          if (form.elements.clearSecret?.checked) payload.clearSecret = true;
        } else if (draft.secretConfigured) {
          payload.clearSecret = true;
        }
      }
      return payload;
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
        ui.toast(bot ? '机器人渠道已更新' : '机器人渠道已创建', 'success');
        return true;
      },
    });

    ui.openModal({
      title: bot ? '编辑机器人渠道' : '新建机器人渠道',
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
    recipient: 'admin@example.com',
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
            <span class="type-pill muted">邮件与机器人共用</span>
          </div>
          ${canEdit ? '' : permissionNotice('system:notification:edit')}
          <p class="panel-lead">同一套模板会同时用于邮件主题/正文与机器人消息。留空保存会恢复默认模板；修改后立即对后续通知生效。</p>
          <label class="field">
            <span>标题模板</span>
            <input name="titleTemplate" maxlength="240" value="${esc(templates.titleTemplate)}" data-template-input ${disabled} />
            <small class="field-hint">用于邮件主题与机器人消息标题；换行会替换为空格，最长 240 个字符。</small>
          </label>
          <label class="field">
            <span>正文模板</span>
            <textarea name="bodyTemplate" rows="9" maxlength="10000" data-template-input ${disabled}>${esc(
              templates.bodyTemplate
            )}</textarea>
            <small class="field-hint">用于邮件正文与机器人消息内容；邮件中会按纯文本安全转义并保留换行，最长 10000 个字符。</small>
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
            <p class="field-hint">预览使用「新用户注册」示例数据，实际发送时会替换为真实事件内容。</p>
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
            <button class="chip${filters.kind === 'all' ? ' is-active' : ''}" type="button" data-log-kind="all">${icon(
              'list'
            )}全部</button>
            <button class="chip${filters.kind === 'email' ? ' is-active' : ''}" type="button" data-log-kind="email">${icon(
              'mail'
            )}邮件</button>
            <button class="chip${filters.kind === 'bot' ? ' is-active' : ''}" type="button" data-log-kind="bot">${icon(
              'bot'
            )}机器人</button>
            <span class="chip-divider"></span>
            <button class="chip${filters.failedOnly ? ' is-active' : ''}" type="button" data-log-failed>${icon(
              'circle-alert'
            )}仅失败</button>
          </div>
          <div class="notify-log-tools">
            <label class="search-box">
              ${icon('search')}
              <input type="search" placeholder="搜索标题、内容、渠道或事件" data-log-search value="${esc(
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
        <div data-log-table>${ui.loadingBlock('正在读取通知记录…')}</div>
      </div>
      <div data-log-pager></div>
    `;
  }

  function logTableHtml(data) {
    const items = data.items || [];
    if (!items.length) {
      return emptyTable('没有符合条件的通知记录', 'history');
    }
    return `
      <table class="data-table notify-log-table" data-table-key="admin-notification-logs">
        <thead>
          <tr>
            <th>时间</th>
            <th>渠道</th>
            <th>事件</th>
            <th>消息</th>
            <th>目标</th>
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
              <td data-label="渠道">
                <div class="notify-log-channel">
                  <strong>${esc(log.channelName)}</strong>
                  <small>${esc(log.channelTypeLabel)}</small>
                </div>
              </td>
              <td data-label="事件">
                <div class="notify-log-channel">
                  <strong>${esc(log.eventLabel)}</strong>
                  <code>${esc(log.event)}</code>
                </div>
              </td>
              <td data-label="消息">
                <div class="notify-log-msg">
                  <strong>${esc(log.title)}</strong>
                  <span title="${esc(log.content)}">${esc(log.content)}</span>
                </div>
              </td>
              <td data-label="目标"><code class="notify-log-target" title="${esc(log.target)}">${esc(log.target)}</code></td>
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
          <div><dt>渠道</dt><dd>${esc(log.channelName)} · ${esc(log.channelTypeLabel)}</dd></div>
          <div><dt>事件</dt><dd>${esc(log.eventLabel)} <code>${esc(log.event)}</code></dd></div>
          <div><dt>目标</dt><dd><code>${esc(log.target)}</code></dd></div>
          <div><dt>耗时</dt><dd>${Number(log.durationMs) || 0} ms</dd></div>
        </dl>
        <div>
          <h4 class="panel-subtitle">消息标题</h4>
          <div class="notify-detail-box">${esc(log.title)}</div>
        </div>
        <div>
          <h4 class="panel-subtitle">消息内容</h4>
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
      title: '通知记录详情',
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
      tableHost.innerHTML = ui.loadingBlock('正在读取通知记录…');
      const filters = state.logFilters;
      const params = { page: filters.page, perPage: filters.perPage };
      if (filters.kind === 'email' || filters.kind === 'bot') params.kind = filters.kind;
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
      const kindButton = event.target.closest('[data-log-kind]');
      if (kindButton) {
        state.logFilters.kind = kindButton.dataset.logKind;
        state.logFilters.page = 1;
        view.querySelectorAll('[data-log-kind]').forEach((button) => {
          button.classList.toggle('is-active', button.dataset.logKind === state.logFilters.kind);
        });
        await loadLogs();
        return;
      }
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
          title: '清空通知记录',
          message: '所有历史发送记录都会被删除，此操作不可撤销，确定继续吗？',
          confirmText: '清空记录',
          danger: true,
        });
        if (!confirmed) return;
        actionButton.disabled = true;
        try {
          await api.del('/admin/notifications/logs');
          state.logFilters.page = 1;
          ui.toast('通知记录已清空', 'success');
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
