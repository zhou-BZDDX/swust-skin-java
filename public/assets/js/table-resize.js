'use strict';

/**
 * 表格列宽手动调整：
 * - 自动增强页面和插件动态渲染的所有 data-table / tl-admin-table 表格
 * - 列宽只保存在当前页面内存，页面刷新后恢复默认（不写入 localStorage/Cookie）
 * - 表格频繁整表重绘时通过 MutationObserver 重新挂载并恢复宽度
 * - ≤820px 卡片模式下自动停用，桌面宽度恢复后重新应用
 */

const LEGACY_STORAGE_KEY = 'swust.tableWidths.v1';
const LEGACY_COOKIE_PREFIX = 'swust_tw_';
const MIN_COL_WIDTH = 48;
const MAX_COL_WIDTH = 2000;
const FALLBACK_COL_WIDTH = 160;
const TABLE_SELECTOR = 'table.data-table, table.tl-admin-table, table[data-resizable-table]';
const RESIZER_SELECTOR = '.table-col-resizer';
const CARD_QUERY = '(max-width: 820px)';
const CARD_MEDIA = window.matchMedia(CARD_QUERY);

const tableStates = new WeakMap();
let initialized = false;
let scanQueued = false;
let drag = null;
let lastCardMode = CARD_MEDIA.matches;

function clampWidth(value) {
  const number = Number(value);
  if (!Number.isFinite(number) || number <= 0) return 0;
  return Math.min(MAX_COL_WIDTH, Math.max(MIN_COL_WIDTH, Math.round(number)));
}

function isCardMode() {
  return Boolean(CARD_MEDIA.matches);
}

const sessionWidths = new Map();

function hashString(value) {
  let hash = 2166136261;
  for (let i = 0; i < value.length; i += 1) {
    hash ^= value.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  return (hash >>> 0).toString(36);
}

function cleanupLegacyPersistedWidths() {
  try {
    localStorage.removeItem(LEGACY_STORAGE_KEY);
  } catch {
    // 忽略本地存储不可用
  }
  try {
    const secure = window.location.protocol === 'https:' ? '; Secure' : '';
    String(document.cookie || '')
      .split('; ')
      .map((part) => part.split('=')[0])
      .filter((name) => name && name.startsWith(LEGACY_COOKIE_PREFIX))
      .forEach((name) => {
        document.cookie = `${name}=; path=/; max-age=0; SameSite=Lax${secure}`;
      });
  } catch {
    // 忽略 Cookie 清理异常
  }
}

function headerCells(table) {
  const thead = table.tHead;
  if (!thead || thead.rows.length !== 1) return null;
  const cells = Array.from(thead.rows[0].cells);
  if (!cells.length) return null;
  if (cells.some((cell) => cell.tagName !== 'TH' || cell.colSpan !== 1 || cell.rowSpan !== 1)) return null;
  return cells;
}

function headerLabel(th) {
  return String((th.dataset && th.dataset.colKey) || th.textContent || '')
    .replace(/\s+/g, ' ')
    .trim();
}

function columnKeysFor(ths) {
  const counts = new Map();
  return ths.map((th, index) => {
    const base = headerLabel(th) || `col-${index + 1}`;
    const seen = counts.get(base) || 0;
    counts.set(base, seen + 1);
    return seen ? `${base}#${seen + 1}` : base;
  });
}

function tableLabels(table) {
  const thead = table.tHead;
  const cells = thead && thead.rows[0] ? Array.from(thead.rows[0].cells) : [];
  return cells.map((cell) => (cell.textContent || '').replace(/\s+/g, ' ').trim()).join('|');
}

function tableClasses(table) {
  return Array.from(table.classList)
    .filter((name) => name !== 'table-resizable' && name !== 'has-col-widths')
    .sort()
    .join('.');
}

function tableKeyFor(table, ths) {
  const explicit = String(table.dataset.tableKey || '').trim();
  if (explicit) return explicit;
  const route = (window.location.hash || '#/').split('?')[0] || '#/';
  const labels = ths.map((th) => (th.textContent || '').replace(/\s+/g, ' ').trim()).join('|');
  const classes = tableClasses(table);
  const base = `${route}|${table.id || ''}|${classes}|${labels}`;
  const same = Array.from(document.querySelectorAll('table')).filter((item) => {
    const itemRoute = route;
    const itemLabels = tableLabels(item);
    const itemClasses = tableClasses(item);
    return `${itemRoute}|${item.id || ''}|${itemClasses}|${itemLabels}` === base;
  });
  const index = same.indexOf(table);
  return `auto-${hashString(base)}${same.length > 1 ? `-${Math.max(0, index)}` : ''}`;
}

function ensureScrollHost(state) {
  const table = state.table;
  const parent = table.parentElement;
  if (!parent) return;
  if (parent.classList.contains('table-resize-scroll')) {
    state.scrollHost = parent;
    return;
  }
  const preferred = parent.closest('.table-panel, .pm-table-wrap, .tl-table-wrap, .mcp-file-table-wrap');
  if (preferred) {
    if (preferred.classList.contains('table-panel') || preferred.classList.contains('pm-table-wrap')) {
      preferred.classList.add('table-resize-scroll');
    }
    state.scrollHost = preferred;
    return;
  }
  let node = parent;
  for (let depth = 0; node && depth < 4; depth += 1, node = node.parentElement) {
    const overflowX = getComputedStyle(node).overflowX;
    if (overflowX === 'auto' || overflowX === 'scroll') {
      state.scrollHost = node;
      return;
    }
    if (node.matches('#modal-root, .modal, .modal-body, .yd-admin-content, #main, body')) break;
  }
  const wrap = document.createElement('div');
  wrap.className = 'table-resize-scroll';
  parent.insertBefore(wrap, table);
  wrap.appendChild(table);
  state.scrollHost = wrap;
}

function measureNaturalWidths(state) {
  return state.ths.map((th) => Math.max(MIN_COL_WIDTH, Math.round(th.getBoundingClientRect().width)));
}

function buildLayout(state) {
  if (state.applied) return;
  const colgroup = document.createElement('colgroup');
  colgroup.dataset.tableResizeColgroup = 'true';
  state.cols = state.widths.map((width) => {
    const col = document.createElement('col');
    col.style.width = `${Math.max(MIN_COL_WIDTH, Math.round(width))}px`;
    colgroup.appendChild(col);
    return col;
  });
  state.colgroup = colgroup;
  state.table.insertBefore(colgroup, state.table.firstChild);
  state.table.classList.add('has-col-widths');
  state.applied = true;
  updateAppliedWidths(state);
}

function updateAppliedWidths(state) {
  if (!state.applied) return;
  let total = 0;
  state.cols.forEach((col, index) => {
    const width = Math.max(MIN_COL_WIDTH, Math.min(MAX_COL_WIDTH, Math.round(state.widths[index] || MIN_COL_WIDTH)));
    state.widths[index] = width;
    col.style.width = `${width}px`;
    total += width;
  });
  state.table.style.width = `${total}px`;
  state.table.style.minWidth = '0px';
}

function removeLayout(state) {
  if (state.colgroup && state.colgroup.parentNode) state.colgroup.remove();
  state.colgroup = null;
  state.cols = [];
  state.table.querySelectorAll(':scope > colgroup[data-table-resize-colgroup]').forEach((node) => node.remove());
  state.table.classList.remove('has-col-widths');
  state.table.style.width = state.originalWidth || '';
  state.table.style.minWidth = state.originalMinWidth || '';
  state.applied = false;
}

function applySessionWidths(state) {
  if (state.applied || isCardMode() || !state.table.isConnected) return;
  const entry = sessionWidths.get(state.key);
  if (!entry || typeof entry !== 'object' || !entry.columns || typeof entry.columns !== 'object') return;
  const savedColumns = entry.columns;
  const savedDefaults = entry.defaults && typeof entry.defaults === 'object' ? entry.defaults : {};
  if (!state.columnKeys.some((key) => clampWidth(savedColumns[key]) > 0)) return;

  const natural = state.table.getBoundingClientRect().width > 0 ? measureNaturalWidths(state) : [];
  const widths = [];
  const defaults = [];
  state.columnKeys.forEach((key, index) => {
    const saved = clampWidth(savedColumns[key]);
    const defaultSaved = clampWidth(savedDefaults[key]);
    const naturalWidth = natural[index] || 0;
    const defaultWidth = defaultSaved || naturalWidth || FALLBACK_COL_WIDTH;
    widths.push(saved || defaultWidth);
    defaults.push(defaultWidth);
  });
  state.widths = widths;
  state.defaults = defaults;
  buildLayout(state);
}

function ensureApplied(state) {
  if (state.applied) return true;
  if (isCardMode() || !state.table.isConnected) return false;
  if (state.table.getBoundingClientRect().width <= 0) return false;
  const natural = measureNaturalWidths(state);
  if (!natural.length || !natural.some((width) => width > 0)) return false;
  state.widths = natural.slice();
  state.defaults = natural.slice();
  buildLayout(state);
  return true;
}

function saveState(state) {
  if (!state.applied) return;
  const columns = {};
  const defaults = {};
  state.columnKeys.forEach((key, index) => {
    const width = Math.max(MIN_COL_WIDTH, Math.round(state.widths[index] || MIN_COL_WIDTH));
    const fallback = Math.max(MIN_COL_WIDTH, Math.round(state.defaults[index] || width));
    columns[key] = width;
    defaults[key] = fallback;
  });
  sessionWidths.set(state.key, { columns, defaults });
}

function clearSessionState(state) {
  sessionWidths.delete(state.key);
}

function resetColumn(state, index) {
  if (!state.applied) return;
  const defaultWidth = clampWidth(state.defaults[index]) || FALLBACK_COL_WIDTH;
  state.widths[index] = defaultWidth;
  updateAppliedWidths(state);
  saveState(state);
}

function resetTable(state) {
  if (!state.applied) {
    clearSessionState(state);
    return;
  }
  clearSessionState(state);
  removeLayout(state);
  state.widths = [];
  state.defaults = [];
}

function attachHandle(state, th, index) {
  const handle = document.createElement('div');
  handle.className = 'table-col-resizer';
  handle.tabIndex = 0;
  handle.setAttribute('role', 'separator');
  handle.setAttribute('aria-orientation', 'vertical');
  handle.setAttribute('aria-label', `调整列宽：${headerLabel(th) || `列 ${index + 1}`}`);
  handle.title = '拖动调整列宽；双击恢复默认，Shift+双击恢复整表';
  handle.dataset.colIndex = String(index);
  th.appendChild(handle);
}

function enhanceTable(table) {
  if (!(table instanceof HTMLTableElement)) return;
  if (table.dataset.tableEnhanced === 'true') return;
  if (table.hasAttribute('data-no-resize') || table.closest('[data-no-resize]')) return;
  const ths = headerCells(table);
  if (!ths) return;
  table.classList.add('table-resizable');
  const state = {
    table,
    key: tableKeyFor(table, ths),
    ths,
    columnKeys: columnKeysFor(ths),
    widths: [],
    defaults: [],
    cols: [],
    colgroup: null,
    applied: false,
    originalWidth: table.style.width,
    originalMinWidth: table.style.minWidth,
    scrollHost: null,
  };
  table.dataset.tableEnhanced = 'true';
  tableStates.set(table, state);
  ensureScrollHost(state);
  ths.forEach((th, index) => attachHandle(state, th, index));
  if (!isCardMode()) {
    applySessionWidths(state);
    if (!state.applied) {
      requestAnimationFrame(() => {
        if (!state.applied && state.table.isConnected) applySessionWidths(state);
      });
    }
  }
}

function teardownTable(table) {
  const state = tableStates.get(table);
  if (state) removeLayout(state);
  table.querySelectorAll(RESIZER_SELECTOR).forEach((node) => node.remove());
  table.classList.remove('table-resizable', 'has-col-widths');
  delete table.dataset.tableEnhanced;
}

function scan() {
  scanQueued = false;
  document.querySelectorAll(TABLE_SELECTOR).forEach((table) => {
    if (!(table instanceof HTMLTableElement)) return;
    if (table.dataset.tableEnhanced !== 'true') {
      enhanceTable(table);
      return;
    }
    const state = tableStates.get(table);
    if (!state) {
      delete table.dataset.tableEnhanced;
      enhanceTable(table);
      return;
    }
    const ths = headerCells(table);
    if (!ths) return;
    const changed =
      ths.length !== state.ths.length ||
      ths.some((th, index) => th !== state.ths[index] || !th.querySelector(RESIZER_SELECTOR));
    if (changed) {
      teardownTable(table);
      enhanceTable(table);
    }
  });
}

function scheduleScan() {
  if (scanQueued) return;
  scanQueued = true;
  queueMicrotask(scan);
}

function syncCardMode() {
  const card = isCardMode();
  if (card === lastCardMode) return;
  lastCardMode = card;
  if (drag) finishDrag(false);
  document.querySelectorAll(TABLE_SELECTOR).forEach((table) => {
    const state = tableStates.get(table);
    if (!state) return;
    if (card) {
      if (state.applied) {
        removeLayout(state);
        state.widths = [];
        state.defaults = [];
      }
    } else {
      applySessionWidths(state);
    }
  });
}

function findHandle(target) {
  return target instanceof Element ? target.closest(RESIZER_SELECTOR) : null;
}

function handleState(handle) {
  const table = handle ? handle.closest('table') : null;
  const state = table ? tableStates.get(table) : null;
  if (!state) return null;
  const index = Number(handle.dataset.colIndex);
  if (!Number.isInteger(index) || index < 0 || index >= state.ths.length) return null;
  return { state, index };
}

function finishDrag(save) {
  if (!drag) return;
  const current = drag;
  drag = null;
  document.body.classList.remove('col-resizing');
  try {
    current.handle.releasePointerCapture(current.pointerId);
  } catch {
    // 指针可能已释放
  }
  if (save && current.moved) {
    saveState(current.state);
  } else if (!current.wasApplied && !current.moved) {
    removeLayout(current.state);
    current.state.widths = [];
    current.state.defaults = [];
  }
}

function onPointerDown(event) {
  if (event.button !== 0) return;
  const handle = findHandle(event.target);
  if (!handle) return;
  const found = handleState(handle);
  if (!found) return;
  if (isCardMode()) return;
  event.preventDefault();
  event.stopPropagation();
  if (drag) finishDrag(false);
  const { state, index } = found;
  const wasApplied = state.applied;
  if (!ensureApplied(state)) return;
  drag = {
    state,
    index,
    handle,
    pointerId: event.pointerId,
    startX: event.clientX,
    startWidth: state.widths[index],
    wasApplied,
    moved: false,
  };
  try {
    handle.setPointerCapture(event.pointerId);
  } catch {
    // 某些环境不支持指针捕获
  }
  document.body.classList.add('col-resizing');
}

function onPointerMove(event) {
  if (!drag || event.pointerId !== drag.pointerId) return;
  if (event.cancelable) event.preventDefault();
  const delta = event.clientX - drag.startX;
  if (delta !== 0) drag.moved = true;
  const next = Math.min(MAX_COL_WIDTH, Math.max(MIN_COL_WIDTH, Math.round(drag.startWidth + delta)));
  if (next === drag.state.widths[drag.index]) return;
  drag.state.widths[drag.index] = next;
  updateAppliedWidths(drag.state);
}

function onPointerUp(event) {
  if (!drag || event.pointerId !== drag.pointerId) return;
  finishDrag(true);
}

function onPointerCancel(event) {
  if (!drag || event.pointerId !== drag.pointerId) return;
  finishDrag(true);
}

function onDoubleClick(event) {
  const handle = findHandle(event.target);
  if (!handle) return;
  const found = handleState(handle);
  if (!found || isCardMode()) return;
  event.preventDefault();
  event.stopPropagation();
  if (event.shiftKey) resetTable(found.state);
  else resetColumn(found.state, found.index);
}

function onClick(event) {
  if (!findHandle(event.target)) return;
  event.preventDefault();
  event.stopPropagation();
}

function onKeyDown(event) {
  const handle = findHandle(event.target);
  if (!handle) return;
  const found = handleState(handle);
  if (!found || isCardMode()) return;
  const { state, index } = found;
  if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
    event.preventDefault();
    event.stopPropagation();
    if (!ensureApplied(state)) return;
    const step = event.shiftKey ? 32 : 10;
    const direction = event.key === 'ArrowRight' ? 1 : -1;
    state.widths[index] = Math.min(
      MAX_COL_WIDTH,
      Math.max(MIN_COL_WIDTH, Math.round(state.widths[index] + direction * step))
    );
    updateAppliedWidths(state);
    saveState(state);
  } else if (event.key === 'Home') {
    event.preventDefault();
    event.stopPropagation();
    resetColumn(state, index);
  }
}

export function initTableResize() {
  if (initialized) return;
  initialized = true;
  cleanupLegacyPersistedWidths();
  scan();
  const observer = new MutationObserver(scheduleScan);
  observer.observe(document.body, { childList: true, subtree: true });
  document.addEventListener('pointerdown', onPointerDown, true);
  document.addEventListener('pointermove', onPointerMove, true);
  document.addEventListener('pointerup', onPointerUp, true);
  document.addEventListener('pointercancel', onPointerCancel, true);
  document.addEventListener('dblclick', onDoubleClick, true);
  document.addEventListener('keydown', onKeyDown, true);
  document.addEventListener('click', onClick, true);
  if (typeof CARD_MEDIA.addEventListener === 'function') {
    CARD_MEDIA.addEventListener('change', syncCardMode);
  } else if (typeof CARD_MEDIA.addListener === 'function') {
    CARD_MEDIA.addListener(syncCardMode);
  }
  window.addEventListener('resize', syncCardMode, { passive: true });
  // 切换页面路由时同样恢复默认列宽，只保留当前页面的临时调整。
  window.addEventListener('hashchange', () => sessionWidths.clear());
}
