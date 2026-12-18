import { api } from '../api.js';
import { can } from '../authz-client.js';
import { icon, ALL_MENU_ICON_NAMES } from '../icons.js';
import * as ui from '../ui.js';

const SCOPE_META = {
  site: {
    eyebrow: 'SITE NAVIGATION',
    title: '站点导航菜单',
    description: '控制前台顶部导航；一级菜单可以是链接或带下拉的二级菜单分组，插件注册的导航入口也会同步到这里。',
    pathPlaceholder: '/library',
    pathHint: '站内路由以 / 开头（如 /library、/players），外链请填写 https:// 地址；含子菜单的一级菜单路径可留空。',
  },
  admin: {
    eyebrow: 'ADMIN SIDEBAR',
    title: '后台侧栏菜单',
    description: '控制管理后台左侧导航；一级菜单作为可折叠分组且无需图标，支持三级层级，插件注册的后台入口也会同步到这里。',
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
      item.isGroup || (item.children || []).length ? '—（分组）' : '未设置路径'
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

function findInItems(items, id) {
  for (const item of items || []) {
    if (item.id === id) return item;
    const found = findInItems(item.children || [], id);
    if (found) return found;
  }
  return null;
}

function findItem(scope, id) {
  const tree = scope == null ? Object.values(stateMenus) : [stateMenus[scope] || []];
  for (const list of tree) {
    const found = findInItems(list, id);
    if (found) return found;
  }
  return null;
}

let stateMenus = {};
let statePermissions = [];
const MENU_COLLAPSED_KEY = 'swust.admin.menus.collapsed';
const collapsedMenuIds = new Set();
try {
  const stored = JSON.parse(localStorage.getItem(MENU_COLLAPSED_KEY) || '[]');
  if (Array.isArray(stored)) {
    for (const id of stored) collapsedMenuIds.add(String(id));
  }
} catch {
  // 忽略损坏的本地折叠状态
}

function persistCollapsedMenus() {
  try {
    localStorage.setItem(MENU_COLLAPSED_KEY, JSON.stringify([...collapsedMenuIds]));
  } catch {
    // 忽略无法写入本地存储的情况
  }
}

function syncMenuCollapse(root) {
  root.querySelectorAll('.menu-row[data-ancestor-ids]').forEach((row) => {
    const ancestors = String(row.dataset.ancestorIds || '')
      .split(/\s+/)
      .filter(Boolean);
    row.hidden = ancestors.some((id) => collapsedMenuIds.has(id));
  });
  root.querySelectorAll('.menu-collapse-btn[data-action="toggle-menu-children"]').forEach((button) => {
    const collapsed = collapsedMenuIds.has(button.dataset.id || '');
    button.classList.toggle('is-collapsed', collapsed);
    button.setAttribute('aria-expanded', String(!collapsed));
    button.title = collapsed ? '展开子菜单' : '折叠子菜单';
  });
}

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

function maxDepthFor(scope) {
  return scope === 'admin' ? 3 : 2;
}

function collectDescendantIds(item, target) {
  for (const child of item.children || []) {
    target.add(child.id);
    collectDescendantIds(child, target);
  }
  return target;
}

function parentOptionsHtml(scope, current, selectedParentId) {
  const selected = current?.parentId || selectedParentId || '';
  const maxDepth = maxDepthFor(scope);
  const excluded = new Set();
  if (current) {
    excluded.add(current.id);
    collectDescendantIds(current, excluded);
  }
  const options = [`<option value="" data-depth="0">无（一级菜单）</option>`];
  const walk = (items, depth, prefix = '') => {
    for (const item of items || []) {
      if (!item.isGroup || depth >= maxDepth) continue;
      if (!excluded.has(item.id)) {
        options.push(
          `<option value="${ui.escapeHtml(item.id)}" data-depth="${depth}" ${
            item.id === selected ? 'selected' : ''
          }>${ui.escapeHtml(`${prefix}${item.label}`)}（${depth}级分组）</option>`
        );
      }
      if (item.children?.length) walk(item.children, depth + 1, `${prefix}　`);
    }
  };
  walk(stateMenus[scope] || [], 1);
  return options.join('');
}

const ICON_GRID_PAGE_SIZE = 144;

function iconOptionHtml(name, active) {
  return `
    <button type="button" class="menu-icon-option ${name === active ? 'is-selected' : ''}" data-icon-option="${ui.escapeHtml(
      name
    )}" title="${ui.escapeHtml(name)}" aria-label="${ui.escapeHtml(name)}">
      ${icon(name)}
      <span>${ui.escapeHtml(name)}</span>
    </button>
  `;
}

function iconPickerHtml(selected) {
  const active = ALL_MENU_ICON_NAMES.includes(selected) ? selected : 'star';
  const initialNames = ALL_MENU_ICON_NAMES.slice(0, ICON_GRID_PAGE_SIZE);
  return `
    <div class="menu-icon-preview-row">
      <span class="menu-icon-preview" data-icon-preview>${icon(active)}</span>
      <div>
        <strong data-icon-name>${ui.escapeHtml(active)}</strong>
        <small>内置图标与本地 Lucide 图标库（${ALL_MENU_ICON_NAMES.length} 个），支持搜索与加载更多</small>
      </div>
      <input type="hidden" name="icon" value="${ui.escapeHtml(active)}" />
    </div>
    <label class="search-box menu-icon-filter-wrap">${icon('search')}<input type="search" placeholder="搜索图标名称（支持英文关键词）…" data-icon-filter /></label>
    <div class="menu-icon-grid" data-icon-grid>
      ${initialNames.map((name) => iconOptionHtml(name, active)).join('')}
    </div>
    <div class="menu-icon-grid-foot">
      <span data-icon-count>显示 ${initialNames.length} / ${ALL_MENU_ICON_NAMES.length} 个图标</span>
      <button type="button" class="btn btn-ghost btn-sm" data-icon-more>加载更多</button>
    </div>
  `;
}

async function refreshAfterChange(ctx) {
  await ctx.refreshSite();
  await ctx.refreshAdminMenus();
  if (typeof ctx.reloadRoute === 'function') await ctx.reloadRoute();
  else location.reload();
}

function depthOfMenu(scope, targetId, items = stateMenus[scope] || [], depth = 1) {
  for (const item of items || []) {
    if (item.id === targetId) return depth;
    const found = depthOfMenu(scope, targetId, item.children || [], depth + 1);
    if (found) return found;
  }
  return 0;
}

function openEditor(ctx, { scope, item = null, parentId = null }) {
  const isEdit = Boolean(item);
  const isPluginMenu = item?.source === 'plugin';
  const currentScope = item?.scope || scope;
  const meta = SCOPE_META[currentScope];
  const maxDepth = maxDepthFor(currentScope);
  const initialParentId = isEdit ? item.parentId || '' : parentId || '';
  const initialDepth = isEdit
    ? depthOfMenu(currentScope, item.id) || 1
    : initialParentId
      ? (depthOfMenu(currentScope, initialParentId) || 1) + 1
      : 1;
  const initialIsGroup = Boolean(item?.isGroup);
  const isAdminTopLevel = currentScope === 'admin' && initialDepth === 1;
  const selectedIcon = item?.icon || 'star';
  const defaultChildren = isEdit ? item.children || [] : [];
  const initialPath = isEdit ? item?.path || '' : currentScope === 'admin' ? '/admin' : '';
  const levelLabel = initialDepth === 1 ? '一级菜单' : initialDepth === 2 ? '二级菜单' : '三级菜单';
  const content = document.createElement('div');
  content.innerHTML = `
    <form class="form-stack menu-form" novalidate>
      <div class="menu-form-banner">
        <span class="type-pill">${ui.escapeHtml(
          currentScope === 'site' ? '站点菜单' : '后台菜单'
        )}</span>
        <span data-level-label>${ui.escapeHtml(levelLabel)}</span>
        ${isPluginMenu ? '<span class="plugin-menu-tag">插件注册</span>' : ''}
      </div>
      <label class="field">
        <span>菜单名称</span>
        <input name="label" maxlength="24" value="${ui.escapeHtml(item?.label || '')}" placeholder="例如 皮肤库" required />
      </label>
      <div class="field" data-icon-field ${isAdminTopLevel ? 'hidden' : ''}>
        <span>菜单图标</span>
        ${iconPickerHtml(selectedIcon)}
      </div>
      <label class="switch-field menu-group-switch">
        <span><strong>设为分组</strong><small>分组作为菜单容器，不跳转页面；勾选后将隐藏路径输入，只有分组可以添加子菜单。</small></span>
        <input type="checkbox" name="isGroup" ${initialIsGroup ? 'checked' : ''} ${isPluginMenu ? 'disabled' : ''} />
      </label>
      <label class="field" data-path-field>
        <span>菜单路径</span>
        <input name="path" maxlength="300" value="${ui.escapeHtml(
          initialPath
        )}" placeholder="${ui.escapeHtml(meta.pathPlaceholder)}" ${
          initialIsGroup || isPluginMenu ? 'disabled' : 'required'
        } />
        <small class="field-hint" data-path-hint>${
          isPluginMenu
            ? '插件菜单路径由插件清单决定，随插件自动同步。'
            : ui.escapeHtml(meta.pathHint)
        }</small>
      </label>
      ${
        currentScope === 'site' && isEdit && initialIsGroup && defaultChildren.length
          ? `<label class="field" data-default-child-field>
              <span>默认子菜单</span>
              <select name="defaultChildId">
                <option value="">无（点击分组仅展开下拉）</option>
                ${defaultChildren
                  .map(
                    (child) =>
                      `<option value="${ui.escapeHtml(child.id)}" ${
                        item?.defaultChildId === child.id ? 'selected' : ''
                      }>${ui.escapeHtml(child.label)}</option>`
                  )
                  .join('')}
              </select>
              <small class="field-hint">设为默认子菜单后，点击该分组会直接跳转到该子菜单。</small>
            </label>
            <label class="switch-field" data-default-child-dropdown-field${
              item?.defaultChildId ? '' : ' hidden'
            }>
              <span><strong>默认子菜单仍在下拉菜单中显示</strong><small>关闭后默认子菜单只用于点击分组跳转，不再出现在下拉列表中；开启后两者同时保留。</small></span>
              <input type="checkbox" name="defaultChildInDropdown" ${
                item?.defaultChildInDropdown ? 'checked' : ''
              } />
            </label>`
          : ''
      }
      <div class="form-grid two">
        <label class="field">
          <span>上级菜单</span>
          <select name="parentId">
            ${parentOptionsHtml(currentScope, item, initialParentId)}
          </select>
          <small class="field-hint">最多支持${maxDepth}级菜单；仅分组可作为上级菜单，留空为一级菜单。</small>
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
        <select name="permission" ${isPluginMenu ? 'disabled' : ''}>
          <option value="">不限（${currentScope === 'site' ? '所有访客' : '所有管理员'}）</option>
          ${permissionOptionsHtml(item?.permission || '')}
        </select>
        <small class="field-hint">${
          isPluginMenu
            ? '插件菜单权限由插件权限自动控制，可在角色管理中调整对应的插件权限。'
            : `选择权限后，仅具备该权限的${
                currentScope === 'site' ? '访客（访客权限按访客角色判断）' : '管理员'
              }可以看到该菜单。`
        }</small>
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
  const iconField = form.querySelector('[data-icon-field]');
  const pathField = form.querySelector('[data-path-field]');
  const parentSelect = form.elements.parentId;
  const groupCheckbox = form.elements.isGroup;
  const pathInput = form.elements.path;
  const levelLabelEl = form.querySelector('[data-level-label]');
  const pathHintEl = form.querySelector('[data-path-hint]');
  const defaultChildSelect = form.elements.defaultChildId;
  const defaultChildDropdownField = form.querySelector('[data-default-child-dropdown-field]');

  const syncDefaultChildFields = () => {
    if (!defaultChildSelect) return;
    const hasDefaultChild = Boolean(defaultChildSelect.value.trim());
    if (defaultChildDropdownField) defaultChildDropdownField.hidden = !hasDefaultChild;
    if (!hasDefaultChild && form.elements.defaultChildInDropdown) {
      form.elements.defaultChildInDropdown.checked = false;
    }
  };
  defaultChildSelect?.addEventListener('change', syncDefaultChildFields);

  const parentDepth = () => {
    const value = parentSelect.value.trim();
    if (!value) return 0;
    const option = parentSelect.selectedOptions[0];
    return Number(option?.dataset.depth || 0);
  };
  const syncEditorState = () => {
    const pDepth = parentDepth();
    const itemDepth = parentSelect.value.trim() ? pDepth + 1 : 1;
    if (levelLabelEl) {
      levelLabelEl.textContent = itemDepth === 1 ? '一级菜单' : itemDepth === 2 ? '二级菜单' : '三级菜单';
    }
    if (iconField) iconField.hidden = currentScope === 'admin' && itemDepth === 1;
    const groupAllowed = !isPluginMenu && itemDepth < maxDepth;
    const hasChildren = isEdit && (item.children || []).length > 0;
    if (isPluginMenu) {
      groupCheckbox.disabled = true;
    } else if (hasChildren) {
      groupCheckbox.checked = true;
      groupCheckbox.disabled = true;
    } else {
      groupCheckbox.disabled = !groupAllowed;
      if (!groupAllowed) groupCheckbox.checked = false;
    }
    const isGroup = Boolean(groupCheckbox.checked);
    if (pathField) pathField.hidden = isGroup;
    pathInput.disabled = isPluginMenu || isGroup;
    pathInput.required = !isPluginMenu && !isGroup;
    if (isGroup && !isPluginMenu) pathInput.value = '';
    if (pathHintEl) {
      pathHintEl.textContent = isPluginMenu
        ? '插件菜单路径由插件清单决定，随插件自动同步。'
        : meta.pathHint;
    }
  };
  parentSelect?.addEventListener('change', syncEditorState);
  groupCheckbox?.addEventListener('change', syncEditorState);
  syncEditorState();
  syncDefaultChildFields();

  const hiddenIcon = form.querySelector('input[name="icon"]');
  const preview = content.querySelector('[data-icon-preview]');
  const iconName = content.querySelector('[data-icon-name]');
  const iconGrid = content.querySelector('[data-icon-grid]');
  const iconCount = content.querySelector('[data-icon-count]');
  const iconMore = content.querySelector('[data-icon-more]');
  const iconFilter = content.querySelector('[data-icon-filter]');
  let iconKeyword = '';
  let iconVisibleCount = ICON_GRID_PAGE_SIZE;

  const renderIconPreview = () => {
    const name = hiddenIcon.value || 'star';
    preview.innerHTML = icon(name);
    iconName.textContent = name;
  };

  const renderIconGrid = () => {
    const keyword = iconKeyword.trim().toLowerCase();
    const normalized = keyword.replace(/\s+/g, '-');
    const names = !keyword
      ? ALL_MENU_ICON_NAMES
      : ALL_MENU_ICON_NAMES.filter(
          (name) =>
            name.includes(keyword) ||
            name.includes(normalized) ||
            name.replace(/-/g, ' ').includes(keyword)
        );
    const visible = names.slice(0, iconVisibleCount);
    iconGrid.innerHTML = visible.length
      ? visible.map((name) => iconOptionHtml(name, hiddenIcon.value)).join('')
      : `<div class="empty-state compact menu-icon-empty"><p>没有找到匹配的图标</p></div>`;
    if (iconCount) iconCount.textContent = `显示 ${visible.length} / ${names.length} 个图标`;
    if (iconMore) iconMore.hidden = visible.length >= names.length;
  };

  iconGrid?.addEventListener('click', (event) => {
    const button = event.target.closest('[data-icon-option]');
    if (!button) return;
    hiddenIcon.value = button.dataset.iconOption;
    renderIconPreview();
    iconGrid.querySelectorAll('[data-icon-option]').forEach((itemButton) => {
      itemButton.classList.toggle('is-selected', itemButton === button);
    });
  });

  iconFilter?.addEventListener('input', () => {
    iconKeyword = iconFilter.value;
    iconVisibleCount = ICON_GRID_PAGE_SIZE;
    renderIconGrid();
  });

  iconMore?.addEventListener('click', () => {
    iconVisibleCount += ICON_GRID_PAGE_SIZE;
    renderIconGrid();
  });

  renderIconGrid();

  ui.openModal({
    title: isEdit ? '编辑菜单' : initialParentId ? '新建子菜单' : '新建菜单',
    content,
    size: 'md',
    actions: [
      { label: '取消', className: 'btn-ghost' },
      {
        label: isEdit ? '保存' : '创建',
        className: 'btn-primary',
        onClick: async ({ close, button }) => {
          syncEditorState();
          if (!form.reportValidity()) return false;
          const sortValue = Number(form.elements.sortOrder.value);
          const parentValue = form.elements.parentId.value.trim();
          const itemDepth = parentValue ? parentDepth() + 1 : 1;
          const adminTopLevel = currentScope === 'admin' && itemDepth === 1;
          const isGroup = Boolean(form.elements.isGroup?.checked);
          const defaultChildIdValue = form.elements.defaultChildId
            ? form.elements.defaultChildId.value.trim()
            : '';
          const payload = {
            scope: currentScope,
            label: form.elements.label.value.trim(),
            icon: adminTopLevel ? '' : form.elements.icon.value || 'star',
            path: isPluginMenu ? item?.path || '' : isGroup ? '' : form.elements.path.value.trim(),
            parentId: parentValue,
            permission: isPluginMenu
              ? item?.permission || ''
              : form.elements.permission.value || '',
            isGroup,
            defaultChildId: defaultChildIdValue,
            defaultChildInDropdown: defaultChildIdValue
              ? Boolean(form.elements.defaultChildInDropdown?.checked)
              : false,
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

function menuRowsHtml(scope, items, canCreate, canEdit, canDelete, emptyText = '') {
  if (!items.length) {
    return `
      <tr>
        <td colspan="6">
          <div class="empty-state compact">
            <span class="empty-icon">${icon('menu')}</span>
            <p>${ui.escapeHtml(emptyText || `还没有${SCOPE_META[scope].title}，点击右上角新建。`)}</p>
          </div>
        </td>
      </tr>
    `;
  }
  const maxDepth = maxDepthFor(scope);
  const sourceBadge = (item) =>
    item.source === 'plugin' ? ' <span class="plugin-menu-badge">插件</span>' : '';
  const rows = [];

  const renderItem = (item, depth, parentLabel = '', parentDefaultChildId = '', ancestors = []) => {
    const levelLabel = depth === 1 ? '一级' : depth === 2 ? '二级' : '三级';
    const children = item.children || [];
    const isGroup = Boolean(item.isGroup);
    const showIcon = !(scope === 'admin' && depth === 1);
    const isDefaultChild = scope === 'site' && depth === 2 && parentDefaultChildId === item.id;
    const defaultChild = isGroup
      ? children.find((child) => child.id === item.defaultChildId)
      : null;
    const canAddChild =
      canCreate && isGroup && depth < maxDepth && !(item.source === 'plugin' && item.pluginId);
    const hasChildren = children.length > 0;
    const isCollapsed = collapsedMenuIds.has(item.id);
    const hiddenByAncestor = ancestors.some((id) => collapsedMenuIds.has(id));
    rows.push(`
      <tr class="menu-row menu-row-level-${depth}" data-menu-id="${ui.escapeHtml(item.id)}" data-ancestor-ids="${ui.escapeHtml(
        ancestors.join(' ')
      )}"${hiddenByAncestor ? ' hidden' : ''}>
        <td data-label="菜单">
          <div class="menu-name-cell${depth > 1 ? ' menu-name-child' : ''}" style="--menu-depth:${depth}">
            ${
              hasChildren
                ? `<button type="button" class="menu-collapse-btn${isCollapsed ? ' is-collapsed' : ''}" data-action="toggle-menu-children" data-id="${ui.escapeHtml(
                    item.id
                  )}" aria-expanded="${isCollapsed ? 'false' : 'true'}" title="${
                    isCollapsed ? '展开子菜单' : '折叠子菜单'
                  }">${icon('chevron')}</button>`
                : '<span class="menu-collapse-spacer" aria-hidden="true"></span>'
            }
            ${depth > 1 ? '<span class="menu-child-branch" aria-hidden="true">↳</span>' : ''}
            ${showIcon ? `<span class="menu-icon-badge${depth > 1 ? ' sm' : ''}">${icon(item.icon)}</span>` : ''}
            <div>
              <strong>${ui.escapeHtml(item.label)}${sourceBadge(item)}${
                isDefaultChild ? ' <span class="default-menu-badge">默认</span>' : ''
              }</strong>
              <small>${levelLabel}${isGroup ? '分组' : '菜单'}${
                isGroup && children.length ? ` · ${children.length} 个子菜单` : ''
              }${
                defaultChild
                  ? ` · 点击跳转：${ui.escapeHtml(defaultChild.label)}${
                      item.defaultChildInDropdown ? ' · 仍在下拉显示' : ''
                    }`
                  : ''
              }${
                parentLabel ? ` · 隶属于 ${ui.escapeHtml(parentLabel)}` : ''
              }${item.authRequired && scope === 'site' ? ' · 仅登录可见' : ''}</small>
            </div>
          </div>
        </td>
        <td data-label="路径">${pathCell(item)}</td>
        <td data-label="权限">${permissionText(item.permission, scope)}</td>
        <td data-label="排序"><span class="menu-sort-value">${item.sortOrder}</span></td>
        <td data-label="显示">${statusPill(item.visible)}</td>
        <td data-label="操作" class="table-actions">
          ${
            canAddChild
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
            canDelete && item.source !== 'plugin'
              ? `<button class="btn btn-ghost btn-sm danger-text" data-action="delete-menu" data-id="${ui.escapeHtml(
                  item.id
                )}" data-scope="${scope}">${icon('trash')}删除</button>`
              : ''
          }
        </td>
      </tr>
    `);
    for (const child of children) {
      renderItem(child, depth + 1, item.label, item.defaultChildId || '', [...ancestors, item.id]);
    }
  };

  for (const item of items) renderItem(item, 1);
  return rows.join('');
}

function filterTreeByPlugin(items, pluginId) {
  const result = [];
  for (const item of items || []) {
    if (item.pluginId === pluginId) {
      result.push(item);
      continue;
    }
    const children = filterTreeByPlugin(item.children || [], pluginId);
    if (children.length) result.push({ ...item, children });
  }
  return result;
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
  const pluginFilter = String(ctx.query?.plugin || '').trim();
  const pluginInfo = pluginFilter
    ? (ctx.plugins || []).find((item) => item.id === pluginFilter)
    : null;
  const visibleMenus = pluginFilter
    ? {
        site: filterTreeByPlugin(stateMenus.site, pluginFilter),
        admin: filterTreeByPlugin(stateMenus.admin, pluginFilter),
      }
    : stateMenus;
  const canCreate = can(ctx.user, 'system:menu:create');
  const canEdit = can(ctx.user, 'system:menu:edit');
  const canDelete = can(ctx.user, 'system:menu:delete');
  const countAllMenus = (items) =>
    (items || []).reduce((total, item) => total + 1 + countAllMenus(item.children || []), 0);
  const scopeTotals = {
    site: countAllMenus(visibleMenus.site || []),
    admin: countAllMenus(visibleMenus.admin || []),
  };
  const requestedScope = String(ctx.query?.scope || '').trim();
  const initialScope =
    requestedScope === 'site' || requestedScope === 'admin'
      ? requestedScope
      : pluginFilter && !visibleMenus.site.length && visibleMenus.admin.length
        ? 'admin'
        : 'site';

  const sections = ['site', 'admin']
    .map((scope) => {
      const meta = SCOPE_META[scope];
      const items = visibleMenus[scope] || [];
      let countL2 = 0;
      let countL3 = 0;
      const countRows = (list, depth) => {
        for (const item of list || []) {
          if (depth === 2) countL2 += 1;
          if (depth === 3) countL3 += 1;
          countRows(item.children || [], depth + 1);
        }
      };
      for (const item of items) countRows(item.children || [], 2);
      return `
        <section class="menu-scope-section" data-scope-section="${scope}" role="tabpanel"${
          initialScope === scope ? '' : ' hidden'
        }>
          <div class="panel-head menu-scope-head">
            <div>
              <p class="eyebrow">${meta.eyebrow}</p>
              <h3>${meta.title}</h3>
              <p class="panel-lead">${meta.description}</p>
            </div>
            <span class="type-pill muted">${items.length} 个一级 · ${countL2} 个二级${
              scope === 'admin' ? ` · ${countL3} 个三级` : ''
            }</span>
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
                ${menuRowsHtml(
                  scope,
                  items,
                  canCreate && !pluginFilter,
                  canEdit,
                  canDelete,
                  pluginFilter ? `该插件没有注册${meta.title}` : ''
                )}
              </tbody>
            </table>
          </div>
        </section>
      `;
    })
    .join('');

  main.innerHTML = `
    <section class="admin-page-head menu-page-head">
      <div>
        <p class="eyebrow">MENUS</p>
        <h2>菜单管理</h2>
        <p>统一管理站点顶部导航与管理后台侧栏菜单（含插件注册的菜单入口），支持二级菜单与图标配置；后台菜单支持三级层级；后台一级菜单作为分组无需图标。</p>
      </div>
      <div class="admin-head-actions">
        ${
          canCreate && !pluginFilter
            ? `<button class="btn btn-primary" data-action="create-menu" data-scope="site">${icon('plus')}新建站点菜单</button>
               <button class="btn btn-ghost" data-action="create-menu" data-scope="admin">${icon('plus')}新建后台菜单</button>`
            : ''
        }
      </div>
    </section>
    ${
      pluginFilter
        ? `<div class="panel menu-filter-banner">
            <div class="menu-filter-text">
              ${icon('plugin')}
              <span>正在查看插件「<strong>${ui.escapeHtml(pluginInfo?.name || pluginFilter)}</strong>」注册的菜单${
                pluginInfo?.version ? ` · v${ui.escapeHtml(pluginInfo.version)}` : ''
              }</span>
            </div>
            <a class="btn btn-ghost btn-sm" href="#/admin/menus">${icon('arrow')}查看全部菜单</a>
          </div>`
        : ''
    }
    <div class="menu-scope-tabs" role="tablist" aria-label="菜单所属端">
      ${['site', 'admin']
        .map(
          (scope) => `
          <button type="button" class="menu-scope-tab${scope === initialScope ? ' is-active' : ''}"
            data-action="switch-menu-scope" data-scope="${scope}" data-scope-tab="${scope}" role="tab"
            aria-selected="${scope === initialScope}">
            ${icon(scope === 'site' ? 'panel' : 'menu')}
            <span>${scope === 'site' ? '站点菜单' : '后台菜单'}</span>
            <span class="menu-scope-count">${scopeTotals[scope]}</span>
          </button>`
        )
        .join('')}
    </div>
    <div class="menu-sections">${sections}</div>
  `;

  const applyScope = (scope) => {
    if (scope !== 'site' && scope !== 'admin') return;
    main.querySelectorAll('[data-scope-tab]').forEach((button) => {
      const active = button.dataset.scopeTab === scope;
      button.classList.toggle('is-active', active);
      button.setAttribute('aria-selected', String(active));
    });
    main.querySelectorAll('[data-scope-section]').forEach((section) => {
      section.hidden = section.dataset.scopeSection !== scope;
    });
    const params = new URLSearchParams(ctx.query || {});
    params.set('scope', scope);
    const nextHash = `#/admin/menus?${params.toString()}`;
    if (location.hash !== nextHash) history.replaceState(null, '', nextHash);
  };

  async function onMainClick(event) {
    const button = event.target.closest('[data-action]');
    if (!button) return;
    const action = button.dataset.action;
    const scope = button.dataset.scope;
    const id = button.dataset.id || '';
    if (action === 'switch-menu-scope') {
      applyScope(scope);
      return;
    }
    const item = id ? findItem(scope, id) : null;
    if (action === 'create-menu') {
      openEditor(ctx, { scope });
      return;
    }
    if (!item) return;
    if (action === 'toggle-menu-children') {
      if (collapsedMenuIds.has(id)) collapsedMenuIds.delete(id);
      else collapsedMenuIds.add(id);
      persistCollapsedMenus();
      syncMenuCollapse(main);
      return;
    }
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
