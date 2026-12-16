import { api } from '../api.js';
import { can } from '../authz-client.js';
import { icon, ICON_NAMES } from '../icons.js';
import * as ui from '../ui.js';

const SCOPE_META = {
  site: {
    eyebrow: 'SITE NAVIGATION',
    title: '站点导航菜单',
    description: '控制前台顶部导航；一级菜单可以是链接或带下拉的二级菜单分组。',
    pathPlaceholder: '/library',
    pathHint: '站内路由以 / 开头（如 /library、/players），外链请填写 https:// 地址；含子菜单的一级菜单路径可留空。',
  },
  admin: {
    eyebrow: 'ADMIN SIDEBAR',
    title: '后台侧栏菜单',
    description: '控制管理后台左侧导航；一级菜单作为可折叠分组，二级菜单为具体页面入口。',
    pathPlaceholder: '/admin/users',
    pathHint: '后台路由以 /admin 开头（如 /admin/users、/admin/plugin/mc-wiki?tab=admin）；含子菜单的一级菜单路径可留空。',
  },
};

function statusPill(active, activeText = '显示', inactiveText = '隐藏') {
  return `<span class="status-pill ${active ? 'online' : 'offline'}"><span class="status-dot"></span>${
    active ? activeText : inactiveText
  }</span>`;
}

function permissionText(code, scope) {
  if (code) return `<code class="menu-permission-code" title="${ui.escapeHtml(code)}">${ui.escapeHtml(code)}</code>`;
  return `<span class="muted-text">${scope === 'site' ? '所有访客' : '所有管理员'}</span>`;
}

function pathCell(item) {
  const path = String(item.path || '').trim();
  if (!path) {
    return `<span class="muted-text">${
      (item.children || []).length ? '—（分组）' : '未设置路径'
    }</span>`;
  }
  if (/^https?:\/\//i.test(path)) {
    return `<a class="menu-path-link" href="${ui.escapeHtml(
      path
    )}" target="_blank" rel="noopener noreferrer"><code>${ui.escapeHtml(
      path
    )}</code>${icon('external')}</a>`;
  }
  return `<code class="menu-path-code">${ui.escapeHtml(path)}</code>`;
}

function findItem(scope, id) {
  const tree = scope == null ? Object.values(stateMenus) : [stateMenus[scope] || []];
  for (const list of tree) {
    for (const item of list) {
      if (item.id === id) return item;
      for (const child of item.children || []) {
        if (child.id === id) return child;
      }
    }
  }
  return null;
}

let stateMenus = {};
let statePermissions = [];

function permissionOptionsHtml(selected) {
  const groups = new Map();
  for (const permission of statePermissions) {
    const module = permission.module || '其他';
    if (!groups.has(module)) groups.set(module, []);
    groups.get(module).push(permission);
  }
  let html = '';
  let found = false;
  for (const [module, items] of groups) {
    html += `<optgroup label="${ui.escapeHtml(module)}">`;
    for (const permission of items) {
      const code = String(permission.code || '');
      if (code === selected) found = true;
      html += `<option value="${ui.escapeHtml(code)}" ${code === selected ? 'selected' : ''}>${ui.escapeHtml(
        permission.name || code
      )} · ${ui.escapeHtml(code)}</option>`;
    }
    html += '</optgroup>';
  }
  if (selected && !found) {
    html = `<option value="${ui.escapeHtml(selected)}" selected>${ui.escapeHtml(selected)}</option>${html}`;
  }
  return html;
}

function parentOptionsHtml(scope, current, selectedParentId) {
  const selected = current?.parentId || selectedParentId || '';
  const options = [`<option value="">无（一级菜单）</option>`];
  for (const item of stateMenus[scope] || []) {
    if (current && item.id === current.id) continue;
    const hasChildren = (item.children || []).length > 0;
    options.push(
      `<option value="${ui.escapeHtml(item.id)}" ${item.id === selected ? 'selected' : ''}>${ui.escapeHtml(
        item.label
      )}${hasChildren ? '（含子菜单）' : ''}</option>`
    );
  }
  return options.join('');
}

function iconPickerHtml(selected) {
  const active = ICON_NAMES.includes(selected) ? selected : 'star';
  return `
    <div class="menu-icon-preview-row">
      <span class="menu-icon-preview" data-icon-preview>${icon(active)}</span>
      <div>
        <strong data-icon-name>${ui.escapeHtml(active)}</strong>
        <small>点击下方图标切换菜单图标</small>
      </div>
      <input type="hidden" name="icon" value="${ui.escapeHtml(active)}" />
    </div>
    <label class="search-box menu-icon-filter-wrap">${icon('search')}<input type="search" placeholder="搜索图标名称…" data-icon-filter /></label>
    <div class="menu-icon-grid" data-icon-grid>
      ${ICON_NAMES.map(
        (name) => `
        <button type="button" class="menu-icon-option ${name === active ? 'is-selected' : ''}" data-icon-option="${ui.escapeHtml(
          name
        )}" title="${ui.escapeHtml(name)}" aria-label="${ui.escapeHtml(name)}">
          ${icon(name)}
          <span>${ui.escapeHtml(name)}</span>
        </button>
      `
      ).join('')}
    </div>
  `;
}

async function refreshAfterChange(ctx) {
  await ctx.refreshSite();
  await ctx.refreshAdminMenus();
  if (typeof ctx.reloadRoute === 'function') await ctx.reloadRoute();
  else location.reload();
}

function openEditor(ctx, { scope, item = null, parentId = null }) {
  const isEdit = Boolean(item);
  const currentScope = item?.scope || scope;
  const meta = SCOPE_META[currentScope];
  const editingParentWithChildren = isEdit && (item.children || []).length > 0;
  const initialParentId = isEdit ? item.parentId || '' : parentId || '';
  const selectedIcon = item?.icon || 'star';
  const content = document.createElement('div');
  content.innerHTML = `
    <form class="form-stack menu-form" novalidate>
      <div class="menu-form-banner">
        <span class="type-pill">${ui.escapeHtml(
          currentScope === 'site' ? '站点菜单' : '后台菜单'
        )}</span>
        <span>${ui.escapeHtml(initialParentId ? '二级菜单' : '一级菜单')}</span>
      </div>
      <label class="field">
        <span>菜单名称</span>
        <input name="label" maxlength="24" value="${ui.escapeHtml(item?.label || '')}" placeholder="例如 皮肤库" required />
      </label>
      <div class="field">
        <span>菜单图标</span>
        ${iconPickerHtml(selectedIcon)}
      </div>
      <label class="field">
        <span>菜单路径</span>
        <input name="path" maxlength="300" value="${ui.escapeHtml(
          item?.path || ''
        )}" placeholder="${ui.escapeHtml(meta.pathPlaceholder)}" />
        <small class="field-hint">${ui.escapeHtml(meta.pathHint)}</small>
      </label>
      <div class="form-grid two">
        <label class="field">
          <span>上级菜单</span>
          <select name="parentId" ${editingParentWithChildren ? 'disabled' : ''}>
            ${parentOptionsHtml(currentScope, item, initialParentId)}
          </select>
          <small class="field-hint">${
            editingParentWithChildren
              ? '该菜单包含子菜单，不能移动为二级菜单。'
              : '最多支持两级菜单；留空即为一级菜单。'
          }</small>
        </label>
        <label class="field">
          <span>排序</span>
          <input name="sortOrder" type="number" min="0" max="9999" step="1" value="${
            item?.sortOrder ?? 10
          }" />
          <small class="field-hint">数值越小越靠前。</small>
        </label>
      </div>
      <label class="field">
        <span>可见权限</span>
        <select name="permission">
          <option value="">不限（${currentScope === 'site' ? '所有访客' : '所有管理员'}）</option>
          ${permissionOptionsHtml(item?.permission || '')}
        </select>
        <small class="field-hint">选择权限后，仅具备该权限的${
          currentScope === 'site' ? '访客（访客权限按访客角色判断）' : '管理员'
        }可以看到该菜单。</small>
      </label>
      ${
        currentScope === 'site'
          ? `<label class="switch-field">
              <span><strong>仅登录用户可见</strong><small>未登录访客不会在顶部导航中看到该菜单。</small></span>
              <input type="checkbox" name="authRequired" ${item?.authRequired ? 'checked' : ''} />
            </label>`
          : ''
      }
      <label class="switch-field">
        <span><strong>显示在菜单中</strong><small>关闭后保留菜单配置，但前端导航不再展示。</small></span>
        <input type="checkbox" name="visible" ${item ? (item.visible ? 'checked' : '') : 'checked'} />
      </label>
    </form>
  `;

  const form = content.querySelector('form');
  const hiddenIcon = form.querySelector('input[name="icon"]');
  const preview = content.querySelector('[data-icon-preview]');
  const iconName = content.querySelector('[data-icon-name]');
  const iconButtons = [...content.querySelectorAll('[data-icon-option]')];

  iconButtons.forEach((button) => {
    button.addEventListener('click', () => {
      const name = button.dataset.iconOption;
      hiddenIcon.value = name;
      preview.innerHTML = icon(name);
      iconName.textContent = name;
      iconButtons.forEach((itemButton) => {
        itemButton.classList.toggle('is-selected', itemButton === button);
      });
    });
  });

  const iconFilter = content.querySelector('[data-icon-filter]');
  iconFilter?.addEventListener('input', () => {
    const keyword = iconFilter.value.trim().toLowerCase();
    iconButtons.forEach((button) => {
      button.hidden = Boolean(keyword) && !button.dataset.iconOption.toLowerCase().includes(keyword);
    });
  });

  ui.openModal({
    title: isEdit ? '编辑菜单' : initialParentId ? '新建二级菜单' : '新建菜单',
    content,
    size: 'md',
    actions: [
      { label: '取消', className: 'btn-ghost' },
      {
        label: isEdit ? '保存' : '创建',
        className: 'btn-primary',
        onClick: async ({ close, button }) => {
          if (!form.reportValidity()) return false;
          const sortValue = Number(form.elements.sortOrder.value);
          const payload = {
            scope: currentScope,
            label: form.elements.label.value.trim(),
            icon: form.elements.icon.value || 'star',
            path: form.elements.path.value.trim(),
            parentId: editingParentWithChildren
              ? item.parentId || ''
              : form.elements.parentId.value.trim(),
            permission: form.elements.permission.value || '',
            sortOrder: Number.isFinite(sortValue) ? sortValue : 10,
            visible: form.elements.visible.checked,
            authRequired:
              currentScope === 'site' ? Boolean(form.elements.authRequired?.checked) : false,
          };
          ui.setButtonLoading(button, true, isEdit ? '保存中…' : '创建中…');
          try {
            if (isEdit) await api.put(`/admin/menus/${item.id}`, payload);
            else await api.post('/admin/menus', payload);
            ui.setButtonLoading(button, false);
            ui.toast(isEdit ? '菜单已更新' : '菜单已创建', 'success');
            close();
            await refreshAfterChange(ctx);
          } catch (error) {
            ui.setButtonLoading(button, false);
            ui.toast(error.message, 'error');
            return false;
          }
          return true;
        },
      },
    ],
  });
}

function menuRowsHtml(scope, items, canCreate, canEdit, canDelete) {
  if (!items.length) {
    return `
      <tr>
        <td colspan="6">
          <div class="empty-state compact">
            <span class="empty-icon">${icon('menu')}</span>
            <p>还没有${SCOPE_META[scope].title}，点击右上角新建。</p>
          </div>
        </td>
      </tr>
    `;
  }
  const rows = [];
  for (const item of items) {
    const isGroup = (item.children || []).length > 0;
    rows.push(`
      <tr class="menu-row menu-row-level-1" data-menu-id="${ui.escapeHtml(item.id)}">
        <td data-label="菜单">
          <div class="menu-name-cell">
            <span class="menu-icon-badge">${icon(item.icon)}</span>
            <div>
              <strong>${ui.escapeHtml(item.label)}</strong>
              <small>${isGroup ? `一级分组 · ${item.children.length} 个二级菜单` : '一级菜单'}${
                item.authRequired && scope === 'site' ? ' · 仅登录可见' : ''
              }</small>
            </div>
          </div>
        </td>
        <td data-label="路径">${pathCell(item)}</td>
        <td data-label="权限">${permissionText(item.permission, scope)}</td>
        <td data-label="排序"><span class="menu-sort-value">${item.sortOrder}</span></td>
        <td data-label="显示">${statusPill(item.visible)}</td>
        <td data-label="操作" class="table-actions">
          ${
            canCreate
              ? `<button class="btn btn-ghost btn-sm" data-action="add-child" data-id="${ui.escapeHtml(
                  item.id
                )}" data-scope="${scope}">${icon('plus')}子菜单</button>`
              : ''
          }
          ${
            canEdit
              ? `<button class="btn btn-ghost btn-sm" data-action="edit-menu" data-id="${ui.escapeHtml(
                  item.id
                )}" data-scope="${scope}">${icon('edit')}编辑</button>
                 <button class="btn btn-ghost btn-sm" data-action="toggle-menu" data-id="${ui.escapeHtml(
                   item.id
                 )}" data-scope="${scope}">${icon(item.visible ? 'eyeOff' : 'eye')}${
                   item.visible ? '隐藏' : '显示'
                 }</button>`
              : ''
          }
          ${
            canDelete
              ? `<button class="btn btn-ghost btn-sm danger-text" data-action="delete-menu" data-id="${ui.escapeHtml(
                  item.id
                )}" data-scope="${scope}">${icon('trash')}删除</button>`
              : ''
          }
        </td>
      </tr>
    `);
    for (const child of item.children || []) {
      rows.push(`
        <tr class="menu-row menu-row-level-2" data-menu-id="${ui.escapeHtml(child.id)}">
          <td data-label="菜单">
            <div class="menu-name-cell menu-name-child">
              <span class="menu-child-branch" aria-hidden="true">↳</span>
              <span class="menu-icon-badge sm">${icon(child.icon)}</span>
              <div>
                <strong>${ui.escapeHtml(child.label)}</strong>
                <small>二级菜单 · 隶属于 ${ui.escapeHtml(item.label)}</small>
              </div>
            </div>
          </td>
          <td data-label="路径">${pathCell(child)}</td>
          <td data-label="权限">${permissionText(child.permission, scope)}</td>
          <td data-label="排序"><span class="menu-sort-value">${child.sortOrder}</span></td>
          <td data-label="显示">${statusPill(child.visible)}</td>
          <td data-label="操作" class="table-actions">
            ${
              canEdit
                ? `<button class="btn btn-ghost btn-sm" data-action="edit-menu" data-id="${ui.escapeHtml(
                    child.id
                  )}" data-scope="${scope}">${icon('edit')}编辑</button>
                   <button class="btn btn-ghost btn-sm" data-action="toggle-menu" data-id="${ui.escapeHtml(
                     child.id
                   )}" data-scope="${scope}">${icon(child.visible ? 'eyeOff' : 'eye')}${
                     child.visible ? '隐藏' : '显示'
                   }</button>`
                : ''
            }
            ${
              canDelete
                ? `<button class="btn btn-ghost btn-sm danger-text" data-action="delete-menu" data-id="${ui.escapeHtml(
                    child.id
                  )}" data-scope="${scope}">${icon('trash')}删除</button>`
                : ''
            }
          </td>
        </tr>
      `);
    }
  }
  return rows.join('');
}

export async function renderMenus(main, ctx) {
  main.innerHTML = ui.loadingBlock('正在读取菜单配置…');
  let data;
  try {
    data = await api.get('/admin/menus');
  } catch (error) {
    main.innerHTML = ui.emptyState('菜单配置加载失败', error.message, '<button class="btn btn-primary" data-action="retry">重试</button>');
    main.querySelector('[data-action="retry"]')?.addEventListener('click', () => renderMenus(main, ctx));
    return;
  }
  stateMenus = data.menus || { site: [], admin: [] };
  statePermissions = data.permissions || [];
  const canCreate = can(ctx.user, 'system:menu:create');
  const canEdit = can(ctx.user, 'system:menu:edit');
  const canDelete = can(ctx.user, 'system:menu:delete');

  const sections = ['site', 'admin']
    .map((scope) => {
      const meta = SCOPE_META[scope];
      const items = stateMenus[scope] || [];
      const totalChildren = items.reduce((sum, item) => sum + (item.children || []).length, 0);
      return `
        <section class="menu-scope-section" data-scope-section="${scope}">
          <div class="panel-head menu-scope-head">
            <div>
              <p class="eyebrow">${meta.eyebrow}</p>
              <h3>${meta.title}</h3>
              <p class="panel-lead">${meta.description}</p>
            </div>
            <span class="type-pill muted">${items.length} 个一级 · ${totalChildren} 个二级</span>
          </div>
          <div class="panel table-panel">
            <table class="data-table menu-table">
              <thead>
                <tr>
                  <th>菜单</th>
                  <th>路径</th>
                  <th>权限</th>
                  <th>排序</th>
                  <th>显示</th>
                  <th class="table-actions-col">操作</th>
                </tr>
              </thead>
              <tbody>
                ${menuRowsHtml(scope, items, canCreate, canEdit, canDelete)}
              </tbody>
            </table>
          </div>
        </section>
      `;
    })
    .join('');

  main.innerHTML = `
    <section class="admin-page-head">
      <div>
        <p class="eyebrow">MENUS</p>
        <h2>菜单管理</h2>
        <p>统一管理站点顶部导航与管理后台侧栏菜单，支持二级菜单与图标配置；插件自带的页面入口会自动追加显示。</p>
      </div>
      <div class="admin-head-actions">
        ${
          canCreate
            ? `<button class="btn btn-primary" data-action="create-menu" data-scope="site">${icon('plus')}新建站点菜单</button>
               <button class="btn btn-ghost" data-action="create-menu" data-scope="admin">${icon('plus')}新建后台菜单</button>`
            : ''
        }
      </div>
    </section>
    <div class="menu-sections">${sections}</div>
  `;

  async function onMainClick(event) {
    const button = event.target.closest('[data-action]');
    if (!button) return;
    const action = button.dataset.action;
    const scope = button.dataset.scope;
    const id = button.dataset.id || '';
    const item = id ? findItem(scope, id) : null;
    if (action === 'create-menu') {
      openEditor(ctx, { scope });
      return;
    }
    if (!item) return;
    if (action === 'add-child') {
      openEditor(ctx, { scope, parentId: item.id });
      return;
    }
    if (action === 'edit-menu') {
      openEditor(ctx, { scope, item });
      return;
    }
    if (action === 'toggle-menu') {
      try {
        await api.put(`/admin/menus/${item.id}`, { visible: !item.visible });
        ui.toast(item.visible ? '菜单已隐藏' : '菜单已显示', 'success');
        await refreshAfterChange(ctx);
      } catch (error) {
        ui.toast(error.message, 'error');
      }
      return;
    }
    if (action === 'delete-menu') {
      const childCount = (item.children || []).length;
      const confirmed = await ui.confirmDialog({
        title: '删除菜单',
        message: childCount
          ? `确定删除「${item.label}」及其 ${childCount} 个二级子菜单吗？此操作不可撤销。`
          : `确定删除菜单「${item.label}」吗？此操作不可撤销。`,
        confirmText: '删除',
        danger: true,
      });
      if (!confirmed) return;
      try {
        await api.del(`/admin/menus/${item.id}`);
        ui.toast('菜单已删除', 'success');
        await refreshAfterChange(ctx);
      } catch (error) {
        ui.toast(error.message, 'error');
      }
    }
  }

  main.addEventListener('click', onMainClick);
  return () => main.removeEventListener('click', onMainClick);
}
