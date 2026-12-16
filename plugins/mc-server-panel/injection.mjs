import { API, esc, setLoading } from './util.mjs';

export async function openInjection(ctx, instance, container) {
  const content = document.createElement('div');
  content.className = 'mcp-inject-app';
  content.innerHTML = ctx.ui.loadingBlock('正在识别服务端…');
  container.append(content);
  let data = null;
  let busy = false;
  let disposed = false;
  let messages = [];

  async function load() {
    try {
      data = await ctx.api.get(`${API}/admin/integration`, { instance: instance.id });
      messages = [];
      if (!disposed) render();
    } catch (error) {
      content.innerHTML = `
        <div class="empty-state compact">
          <span class="empty-icon">${ctx.icon('shield')}</span>
          <p>${esc(error.message)}</p>
          <button class="btn btn-ghost btn-sm" data-inject-refresh>重试</button>
        </div>`;
      bind();
    }
  }

  function render() {
    const auth = data?.authlib || {};
    const report = data?.report || {};
    const reportSupported = Boolean(report.supported);
    const reportText = !reportSupported
      ? '不支持'
      : report.installed
        ? '已安装'
        : '待安装';
    const authText = auth.installed ? '已安装' : '未安装';
    const agentText = auth.agentMatches
      ? '启动参数已注入'
      : auth.agentConfigured
        ? '启动参数指向其他地址，注入时会更新'
        : '启动参数未注入';
    content.innerHTML = `
      <div class="mcp-inject-head">
        <div>
          <p class="eyebrow">SITE INTEGRATION</p>
          <h3>皮肤站联动注入</h3>
          <p>为当前实例写入 authlib-injector，并自动识别服务端类型安装在线时长上报包。</p>
        </div>
        <div class="row" style="gap:8px">
          <button class="btn btn-ghost btn-sm" data-inject-refresh ${busy ? 'disabled' : ''}>${ctx.icon('refresh')}重新检测</button>
          <button class="btn btn-primary btn-sm" data-inject-run ${busy ? 'disabled' : ''}>${ctx.icon('sparkles')}一键注入</button>
        </div>
      </div>
      <div class="mcp-inject-grid">
        <div class="mcp-inject-card">
          <span>服务端识别</span>
          <strong>${esc(data?.summary || '未识别')}</strong>
          <small>${esc(data?.detection || '')}</small>
        </div>
        <div class="mcp-inject-card">
          <span>authlib 验证</span>
          <strong class="${auth.installed ? 'is-ok' : 'is-warn'}">${authText}</strong>
          <small>${esc(agentText)}</small>
        </div>
        <div class="mcp-inject-card">
          <span>在线时长上报</span>
          <strong class="${report.installed ? 'is-ok' : reportSupported ? 'is-warn' : 'is-muted'}">${reportText}</strong>
          <small>${esc(reportSupported ? (report.target || '') : (report.reason || '没有可用的上报包'))}</small>
        </div>
      </div>
      ${reportSupported ? `
        <div class="mcp-inject-config">
          <span>上报配置文件</span>
          <code>${esc(report.configPath || '')}</code>
          <small>${report.configExists ? '已存在，注入不会覆盖现有配置。' : '首次启动后生成；需填写 server-id 与 api-key。'}</small>
        </div>` : ''}
      <div class="mcp-inject-command">
        <span>当前启动命令</span>
        <pre>${esc(data?.startup || '')}</pre>
      </div>
      ${messages.length ? `
        <div class="mcp-inject-messages">
          ${messages.map((message) => `<span>${esc(message)}</span>`).join('')}
        </div>` : ''}
      <p class="mcp-inject-note">${ctx.icon('clock')}注入 jar 和启动参数后需要重启实例才会生效；已有上报配置不会被覆盖。</p>
    `;
    bind();
  }

  function bind() {
    content.querySelectorAll('[data-inject-refresh]').forEach((button) => {
      button.onclick = () => {
        if (!busy) load();
      };
    });
    content.querySelectorAll('[data-inject-run]').forEach((button) => {
      button.onclick = () => inject(button);
    });
  }

  async function inject(button) {
    if (busy) return;
    busy = true;
    setLoading(ctx, button, true, '注入中…');
    try {
      data = await ctx.api.post(`${API}/admin/integration/inject`, { instance: instance.id });
      messages = Array.isArray(data.messages) ? data.messages : [];
      busy = false;
      render();
      ctx.toast('皮肤站联动注入完成，重启实例后生效', 'success', 6000);
    } catch (error) {
      busy = false;
      ctx.toast(error.message, 'error', 6000);
      setLoading(ctx, button, false);
    }
  }

  await load();
  return () => {
    disposed = true;
    content.remove();
  };
}
