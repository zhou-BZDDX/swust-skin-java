import { API, esc, formatDateTime, formatDuration, setLoading } from './util.mjs';

const ACTIONS = [
  { value: 'start', label: '启动实例', hint: '实例未运行时启动；已在运行时跳过' },
  { value: 'stop', label: '停止实例', hint: '向服务器发送停止，30 秒超时后回退 Docker 停止' },
  { value: 'restart', label: '重启实例', hint: '运行中则停止后启动；已停止则直接启动' },
  { value: 'backup', label: '执行备份', hint: '调用面板备份，实例停止时也可执行' },
  { value: 'kill', label: '强制停止', hint: '直接结束容器，可能丢失未保存数据', danger: true },
];

const PRESETS = [
  { label: '保存世界', command: 'save-all' },
  { label: '关闭自动保存', command: 'save-off' },
  { label: '开启自动保存', command: 'save-on' },
  { label: '重载数据包/插件', command: 'reload' },
  { label: '重载白名单', command: 'whitelist reload' },
  { label: '查看在线玩家', command: 'list' },
  { label: '设为白天', command: 'time set day' },
  { label: '设为夜晚', command: 'time set night' },
  { label: '晴天', command: 'weather clear' },
  { label: '下雨', command: 'weather rain' },
  { label: '雷雨', command: 'weather thunder' },
  { label: '难度和平', command: 'difficulty peaceful' },
  { label: '难度普通', command: 'difficulty normal' },
  { label: '全服公告', command: 'say ' },
];

const WEEKDAYS = [
  { value: 1, label: '一' },
  { value: 2, label: '二' },
  { value: 3, label: '三' },
  { value: 4, label: '四' },
  { value: 5, label: '五' },
  { value: 6, label: '六' },
  { value: 7, label: '日' },
];

export async function openSchedules(ctx, instance, container) {
  const content = document.createElement('div');
  content.className = 'mcp-schedule-app';
  content.innerHTML = ctx.ui.loadingBlock('正在读取定时计划…');
  container.append(content);
  let items = [];
  let history = [];
  let countdownTimer = null;
  let disposed = false;

  async function load() {
    try {
      const data = await ctx.api.get(`${API}/admin/schedules`, { instance: instance.id });
      items = Array.isArray(data.items) ? data.items : [];
      history = Array.isArray(data.history) ? data.history : [];
      if (!disposed) render();
    } catch (error) {
      content.innerHTML = `
        <div class="empty-state compact">
          <span class="empty-icon">${ctx.icon('clock')}</span>
          <p>${esc(error.message)}</p>
          <button class="btn btn-ghost btn-sm" data-schedule-refresh>重试</button>
        </div>`;
      bind();
    }
  }

  function render() {
    if (countdownTimer) {
      clearInterval(countdownTimer);
      countdownTimer = null;
    }
    content.innerHTML = `
      <div class="mcp-schedule-head">
        <div>
          <p class="eyebrow">SCHEDULED TASKS</p>
          <h3>定时计划</h3>
          <p>按固定间隔、每天、每周或皮肤站启动时自动启动、停止、重启、备份或发送控制台指令。</p>
        </div>
        <div class="row" style="gap:8px">
          <button class="btn btn-ghost btn-sm" data-schedule-refresh>${ctx.icon('refresh')}刷新</button>
          <button class="btn btn-primary btn-sm" data-schedule-new>${ctx.icon('plus')}新建计划</button>
        </div>
      </div>
      <div class="mcp-schedule-list">
        ${items.length ? items.map(rowHtml).join('') : `
          <div class="empty-state compact">
            <span class="empty-icon">${ctx.icon('clock')}</span>
            <p>还没有定时计划。可以创建每日重启、定时保存或定时公告。</p>
            <button class="btn btn-primary btn-sm" data-schedule-new>新建计划</button>
          </div>`}
      </div>
      <div class="mcp-schedule-history">
        <div class="mcp-schedule-history-head">
          <strong>${ctx.icon('layers')}最近执行</strong>
          <span>${history.length} 条</span>
        </div>
        ${history.length ? `<div class="mcp-schedule-history-list">${history.slice(0, 20).map(historyRow).join('')}</div>` : '<div class="empty-state compact"><p>暂无执行记录。</p></div>'}
      </div>`;
    bind();
    updateCountdowns();
    countdownTimer = setInterval(updateCountdowns, 1000);
  }

  function rowHtml(item) {
    const action = ACTIONS.find((entry) => entry.value === item.action);
    const contentText = item.kind === 'action' ? (action ? action.label : item.action) : item.command;
    return `
      <div class="mcp-schedule-row ${item.enabled ? '' : 'is-paused'}" data-schedule-id="${esc(item.id)}">
        <div class="mcp-schedule-main">
          <div class="mcp-schedule-title">
            <span class="mcp-schedule-kind">${item.kind === 'action' ? '动作' : '指令'}</span>
            <strong>${esc(item.name)}</strong>
            ${item.enabled ? '' : '<span class="mcp-schedule-paused">已暂停</span>'}
          </div>
          <code class="mcp-schedule-command">${esc(contentText)}</code>
          <div class="mcp-schedule-meta">
            <span>${esc(triggerText(item))}</span>
            ${item.trigger === 'startup'
              ? '<span>执行：每次启动一次</span>'
              : `<span>下次：${item.enabled ? `<b data-schedule-next="${esc(item.nextRunAt)}">—</b>` : '<b>—</b>'}</span>`}
            <span>最近：
              ${item.lastStatus ? `<b class="mcp-schedule-status is-${esc(item.lastStatus)}">${esc(statusText(item.lastStatus))}</b>` : '—'}
              ${item.lastRunAt ? `<small>${esc(formatDateTime(item.lastRunAt))}</small>` : ''}
            </span>
          </div>
          ${item.lastMessage ? `<p class="mcp-schedule-message">${esc(item.lastMessage)}</p>` : ''}
        </div>
        <div class="mcp-schedule-actions">
          <button class="btn btn-ghost btn-sm" data-schedule-run="${esc(item.id)}">${ctx.icon('play')}立即执行</button>
          <button class="btn btn-ghost btn-sm" data-schedule-edit="${esc(item.id)}">${ctx.icon('edit')}编辑</button>
          <button class="btn btn-ghost btn-sm" data-schedule-toggle="${esc(item.id)}">${ctx.icon(item.enabled ? 'pause' : 'play')}${item.enabled ? '暂停' : '启用'}</button>
          <button class="btn btn-ghost btn-sm danger-text" data-schedule-delete="${esc(item.id)}">${ctx.icon('trash')}删除</button>
        </div>
      </div>`;
  }

  function historyRow(item) {
    return `
      <div class="mcp-schedule-history-row">
        <span class="mcp-schedule-status is-${esc(item.status)}">${esc(statusText(item.status))}</span>
        <strong>${esc(item.name || '')}</strong>
        <span>${esc(item.message || '')}</span>
        <small>${esc(formatDateTime(item.at))}${item.manual ? ' · 手动' : ''}</small>
      </div>`;
  }

  function statusText(status) {
    return status === 'success' ? '成功' : status === 'skipped' ? '跳过' : status === 'failed' ? '失败' : status || '—';
  }

  function triggerText(item) {
    if (item.trigger === 'startup') return '皮肤站/面板启动时';
    if (item.trigger === 'daily') return `每天 ${item.time}`;
    if (item.trigger === 'weekly') {
      const days = (item.days || []).map((day) => `周${WEEKDAYS.find((x) => x.value === day)?.label || day}`).join('、');
      return `${days} ${item.time}`;
    }
    return `每 ${item.intervalMinutes} 分钟`;
  }

  function updateCountdowns() {
    content.querySelectorAll('[data-schedule-next]').forEach((node) => {
      const value = node.dataset.scheduleNext;
      if (!value) {
        node.textContent = '—';
        return;
      }
      const at = new Date(value).getTime();
      if (!Number.isFinite(at)) {
        node.textContent = value;
        return;
      }
      const left = at - Date.now();
      node.textContent = left <= 0 ? '即将执行' : `剩余 ${formatDuration(left)}`;
      node.title = value;
    });
  }

  function bind() {
    content.querySelectorAll('[data-schedule-refresh]').forEach((button) => {
      button.onclick = () => load();
    });
    content.querySelectorAll('[data-schedule-new]').forEach((button) => {
      button.onclick = () => openEditor(null);
    });
    content.querySelectorAll('[data-schedule-run]').forEach((button) => {
      button.onclick = () => runNow(button.dataset.scheduleRun);
    });
    content.querySelectorAll('[data-schedule-edit]').forEach((button) => {
      button.onclick = () => {
        const item = items.find((entry) => entry.id === button.dataset.scheduleEdit);
        if (item) openEditor(item);
      };
    });
    content.querySelectorAll('[data-schedule-toggle]').forEach((button) => {
      button.onclick = () => toggle(button.dataset.scheduleToggle);
    });
    content.querySelectorAll('[data-schedule-delete]').forEach((button) => {
      button.onclick = () => remove(button.dataset.scheduleDelete);
    });
  }

  async function runNow(id) {
    try {
      await ctx.api.post(`${API}/admin/schedules/run`, { instance: instance.id, id });
      ctx.toast('已加入执行队列，执行结果会显示在最近执行中', 'success');
      setTimeout(load, 1200);
    } catch (error) {
      ctx.toast(error.message, 'error');
    }
  }

  async function toggle(id) {
    const item = items.find((entry) => entry.id === id);
    if (!item) return;
    try {
      await ctx.api.put(`${API}/admin/schedules`, { ...item, instance: instance.id, enabled: !item.enabled });
      await load();
    } catch (error) {
      ctx.toast(error.message, 'error');
    }
  }

  async function remove(id) {
    const item = items.find((entry) => entry.id === id);
    if (!item) return;
    const ok = await ctx.confirm({
      title: '删除定时计划',
      message: `确定删除「${item.name}」？已产生的执行记录会保留。`,
      confirmText: '删除',
      danger: true,
    });
    if (!ok) return;
    try {
      await ctx.api.del(`${API}/admin/schedules?instance=${encodeURIComponent(instance.id)}&id=${encodeURIComponent(id)}`);
      ctx.toast('计划已删除', 'success');
      await load();
    } catch (error) {
      ctx.toast(error.message, 'error');
    }
  }

  function openEditor(item) {
    const editing = Boolean(item);
    const form = document.createElement('div');
    form.className = 'mcp-schedule-form';
    form.innerHTML = `
      <div class="mcp-schedule-form-grid">
        <label class="field full"><span>计划名称</span><input class="input" data-name maxlength="60" placeholder="例如 每日重启" value="${editing ? esc(item.name) : ''}" /></label>
        <label class="field"><span>任务类型</span>
          <select class="select" data-kind>
            <option value="action" ${editing && item.kind === 'action' ? 'selected' : ''}>面板动作</option>
            <option value="console" ${editing && item.kind === 'console' ? 'selected' : ''}>控制台指令</option>
          </select>
        </label>
        <div class="field" data-action-field>
          <span>面板动作</span>
          <select class="select" data-action>
            ${ACTIONS.map((entry) => `<option value="${entry.value}" ${editing && item.action === entry.value ? 'selected' : ''}>${entry.label}</option>`).join('')}
          </select>
          <small class="field-hint" data-action-hint></small>
        </div>
        <div class="field full" data-console-field hidden>
          <span>控制台指令</span>
          <div class="row" style="gap:8px;align-items:center">
            <select class="select" data-preset style="flex:0 0 180px">
              <option value="">选择预设…</option>
              ${PRESETS.map((entry) => `<option value="${esc(entry.command)}">${entry.label}</option>`).join('')}
            </select>
            <input class="input" data-command maxlength="500" placeholder="例如 save-all、say 服务器即将重启" value="${editing && item.kind === 'console' ? esc(item.command) : ''}" style="flex:1" />
          </div>
          <small class="field-hint">以控制台身份执行，不能包含换行；定时 stop 请使用「停止实例」动作。</small>
        </div>
        <label class="field"><span>触发方式</span>
          <select class="select" data-trigger>
            <option value="interval" ${!editing || item.trigger === 'interval' ? 'selected' : ''}>固定间隔</option>
            <option value="daily" ${editing && item.trigger === 'daily' ? 'selected' : ''}>每天定时</option>
            <option value="weekly" ${editing && item.trigger === 'weekly' ? 'selected' : ''}>每周定时</option>
            <option value="startup" ${editing && item.trigger === 'startup' ? 'selected' : ''}>皮肤站启动时</option>
          </select>
        </label>
        <div class="field" data-interval-field>
          <span>间隔分钟</span>
          <input class="input" data-interval type="number" min="1" max="10080" value="${editing && item.trigger === 'interval' ? item.intervalMinutes : 30}" />
        </div>
        <div class="field" data-time-field hidden>
          <span>执行时间（Asia/Shanghai）</span>
          <input class="input" data-time type="time" value="${editing && item.time ? esc(item.time) : '04:00'}" />
        </div>
        <div class="field full" data-days-field hidden>
          <span>星期</span>
          <div class="mcp-schedule-days">
            ${WEEKDAYS.map((day) => `<label><input type="checkbox" data-day="${day.value}" ${editing && (item.days || []).includes(day.value) ? 'checked' : ''} /> 周${day.label}</label>`).join('')}
          </div>
        </div>
        <label class="row full" style="gap:8px"><input type="checkbox" data-enabled ${!editing || item.enabled ? 'checked' : ''} /> <span>启用计划</span></label>
        <p class="field-hint full" data-warning></p>
      </div>`;

    const kind = form.querySelector('[data-kind]');
    const action = form.querySelector('[data-action]');
    const actionField = form.querySelector('[data-action-field]');
    const consoleField = form.querySelector('[data-console-field]');
    const trigger = form.querySelector('[data-trigger]');
    const intervalField = form.querySelector('[data-interval-field]');
    const timeField = form.querySelector('[data-time-field]');
    const daysField = form.querySelector('[data-days-field]');
    const actionHint = form.querySelector('[data-action-hint]');
    const warning = form.querySelector('[data-warning]');

    function paint() {
      const isAction = kind.value === 'action';
      const isStartup = trigger.value === 'startup';
      actionField.hidden = !isAction;
      consoleField.hidden = isAction;
      intervalField.hidden = trigger.value !== 'interval';
      timeField.hidden = trigger.value === 'interval' || isStartup;
      daysField.hidden = trigger.value !== 'weekly';
      const selected = ACTIONS.find((entry) => entry.value === action.value) || ACTIONS[0];
      actionHint.textContent = selected.hint;
      warning.textContent = selected.danger
        ? '强制停止会直接结束容器，可能丢失未保存的游戏数据。'
        : isStartup
          ? (isAction
            ? '面板/皮肤站启动后约 8 秒执行一次。'
            : '面板/皮肤站启动后约 8 秒执行一次；实例未运行时指令会执行失败。')
          : '停止/重启会使服务器短暂离线；服务器未运行时会按页面提示跳过或启动。';
    }
    kind.onchange = paint;
    action.onchange = paint;
    trigger.onchange = paint;
    form.querySelector('[data-preset]').onchange = (event) => {
      const value = event.target.value;
      if (!value) return;
      form.querySelector('[data-command]').value = value;
      form.querySelector('[data-command]').focus();
    };
    paint();

    ctx.ui.openModal({
      title: editing ? `编辑计划 · ${item.name}` : '新建定时计划',
      content: form,
      size: 'lg',
      actions: [
        { label: '取消', className: 'btn-ghost' },
        {
          label: editing ? '保存修改' : '创建计划',
          className: 'btn-primary',
          onClick: async ({ button }) => {
            const kindValue = kind.value === 'action' ? 'action' : 'console';
            const actionValue = action.value;
            const command = form.querySelector('[data-command]').value.trim();
            const name = form.querySelector('[data-name]').value.trim();
            if (!name) {
              ctx.toast('请填写计划名称', 'warn');
              return false;
            }
            if (kindValue === 'console' && !command) {
              ctx.toast('请填写控制台指令', 'warn');
              return false;
            }
            if (kindValue === 'action' && actionValue === 'kill') {
              const ok = await ctx.confirm({
                title: '使用强制停止？',
                message: '强制停止会直接结束容器，可能丢失未保存的数据。',
                confirmText: '使用强制停止',
                danger: true,
              });
              if (!ok) return false;
            }
            const days = [...form.querySelectorAll('[data-day]:checked')].map((input) => Number(input.dataset.day));
            if (trigger.value === 'weekly' && !days.length) {
              ctx.toast('每周计划至少选择一天', 'warn');
              return false;
            }
            const payload = {
              instance: instance.id,
              id: editing ? item.id : undefined,
              name,
              kind: kindValue,
              action: kindValue === 'action' ? actionValue : '',
              command: kindValue === 'console' ? command : '',
              trigger: trigger.value,
              intervalMinutes: Number(form.querySelector('[data-interval]').value) || 30,
              time: form.querySelector('[data-time]').value || '04:00',
              days,
              enabled: form.querySelector('[data-enabled]').checked,
            };
            setLoading(ctx, button, true, editing ? '保存中…' : '创建中…');
            try {
              if (editing) await ctx.api.put(`${API}/admin/schedules`, payload);
              else await ctx.api.post(`${API}/admin/schedules`, payload);
              ctx.toast(editing ? '计划已更新' : '计划已创建', 'success');
              await load();
              return true;
            } catch (error) {
              ctx.toast(error.message, 'error');
              setLoading(ctx, button, false);
              return false;
            }
          },
        },
      ],
    });
  }

  await load();
  bind();
  return () => {
    disposed = true;
    if (countdownTimer) clearInterval(countdownTimer);
    content.remove();
  };
}
