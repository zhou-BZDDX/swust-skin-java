import { api, setCsrf } from './api.js';
import { initCustomSelects } from './custom-select.js';
import { initTableResize } from './table-resize.js';
import { icon } from './icons.js';
import { drawCapePreview, drawSkinCard, placeholderSkinCanvas } from './skin2d.js';
import * as ui from './ui.js';
import { promptInitialPassword } from './initial-password.js?v=20261117';
import { render as renderHome } from './pages/home.js';
import { render as renderLogin } from './pages/login.js';
import { render as renderLauncherLogin } from './pages/launcher-login.js';
import { render as renderLibrary } from './pages/library.js';
import { render as renderPlayers } from './pages/players.js';
import { render as renderCloset } from './pages/closet.js';
import { render as renderUpload } from './pages/upload.js';
import { render as renderProfile } from './pages/profile.js';
import { render as renderAdmin } from './pages/admin.js';
import { render as renderPlugin } from './pages/plugin.js';
import { renderLegal } from './pages/legal.js';

const state = {
  user: null,
  csrfToken: null,
  counts: null,
  settings: {
    site_name: '西南科技大学 Minecraft 星空社',
    site_short_name: '星空社',
    tagline: '在方块宇宙里，留下你的名字',
    announcement: '',
    footer_text: '西南科技大学 Minecraft 星空社 · 由社团技术组维护',
    icp_number: '',
    police_number: '',
    registrationOpen: true,
    yggdrasilEnabled: true,
  },
  plugins: [],
  menus: [],
  adminMenus: [],
  home: null,
};

const headerEl = document.getElementById('site-header');
let headerNavCleanup = null;
const footerEl = document.getElementById('site-footer');
const announcementEl = document.getElementById('announcement-root');
const mainEl = document.getElementById('main');
let currentCleanup = null;
let headerOutsideHandler = null;
let lastPath = null;

const progressEl = document.getElementById('route-progress');
let progressToken = 0;
let progressTimer = null;
let routeSequence = 0;
let routeAnimation = null;

function beginRouteProgress() {
  const token = ++progressToken;
  if (!progressEl) return token;
  clearTimeout(progressTimer);
  const bar = progressEl.firstElementChild;
  progressEl.hidden = false;
  progressEl.classList.add('is-active');
  progressEl.classList.remove('is-done');
  if (bar) {
    bar.style.transition = 'none';
    bar.style.width = '0%';
    void bar.offsetWidth;
    bar.style.transition = '';
    requestAnimationFrame(() => {
      if (token === progressToken) bar.style.width = '72%';
    });
  }
  return token;
}

function endRouteProgress(token) {
  if (token !== progressToken || !progressEl) return;
  const bar = progressEl.firstElementChild;
  progressEl.classList.add('is-done');
  if (bar) bar.style.width = '100%';
  clearTimeout(progressTimer);
  progressTimer = setTimeout(() => {
    if (token !== progressToken) return;
    progressEl.classList.remove('is-active', 'is-done');
    progressEl.hidden = true;
    if (bar) bar.style.width = '0%';
  }, 240);
}

function prefersReducedMotion() {
  return Boolean(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches);
}

function parseHash() {
  const raw = location.hash.replace(/^#/, '') || '/';
  const [pathPart, queryPart] = raw.split('?');
  const path = pathPart || '/';
  const query = Object.fromEntries(new URLSearchParams(queryPart || ''));
  return { path, query, raw };
}

function navigate(hash) {
  const target = hash.startsWith('#') ? hash : `#${hash}`;
  if (location.hash === target) {
    handleRoute();
    return;
  }
  location.hash = target;
}

function navigationItems() {
  const items = (Array.isArray(state.menus) ? state.menus : [])
    .map((item) => ({
      id: item.id,
      path: item.path || '',
      label: item.label || '',
      icon: item.icon || 'star',
      defaultChildId: item.defaultChildId || '',
      defaultChildInDropdown: Boolean(item.defaultChildInDropdown),
      children: Array.isArray(item.children) ? item.children : [],
    }))
    .filter((item) => item.path || (item.children && item.children.length));
  if (state.user?.isAdmin) {
    items.push({ path: '/admin', label: '管理后台', icon: 'admin' });
  }
  return items;
}

function isActive(itemPath, currentPath) {
  const path = String(itemPath || '').trim().split('?')[0];
  if (!path || /^https?:\/\//i.test(path)) return false;
  if (path === '/') return currentPath === '/';
  if (path === '/admin') return currentPath === '/admin' || currentPath.startsWith('/admin/');
  return currentPath === path || currentPath.startsWith(`${path}/`);
}

function routeHref(path) {
  const raw = String(path || '').trim();
  if (/^https?:\/\//i.test(raw)) return raw;
  if (raw.startsWith('#')) return raw;
  return `#${raw.startsWith('/') ? raw : `/${raw}`}`;
}

function isExternalRoute(path) {
  return /^https?:\/\//i.test(String(path || '').trim());
}

function navLinkHtml(item, className = '') {
  const href = routeHref(item.path);
  const external = isExternalRoute(item.path);
  const attrs = external ? ' target="_blank" rel="noopener noreferrer"' : '';
  const pathAttr = external ? '' : ` data-nav-path="${ui.escapeHtml(item.path)}"`;
  return `<a class="nav-link ${className}" href="${ui.escapeHtml(href)}"${pathAttr}${attrs}>${icon(
    item.icon || 'star',
    'nav-icon'
  )}<span>${ui.escapeHtml(item.label)}</span>${
    external ? icon('external', 'nav-external-icon') : ''
  }</a>`;
}

function navEntryHtml(item) {
  const children = Array.isArray(item.children) ? item.children : [];
  if (!children.length) return `<div class="nav-entry">${navLinkHtml(item)}</div>`;
  const defaultChildId = item.defaultChildId || '';
  const defaultChild = defaultChildId ? children.find((child) => child.id === defaultChildId) : null;
  const keepDefaultInDropdown = Boolean(item.defaultChildInDropdown);
  const dropdownChildren = defaultChild && !keepDefaultInDropdown
    ? children.filter((child) => child.id !== defaultChild.id)
    : children;
  const hasDropdown = dropdownChildren.length > 0;
  const defaultHref = defaultChild ? routeHref(defaultChild.path) : '';
  const defaultPath = defaultChild ? String(defaultChild.path || '') : '';
  return `
    <div class="nav-entry${hasDropdown ? ' has-children' : ''}" data-nav-entry>
      <button class="nav-link nav-parent" type="button" data-action="toggle-nav-group" aria-expanded="false" aria-haspopup="${
        hasDropdown ? 'true' : 'false'
      }"${
        defaultHref
          ? ` data-default-href="${ui.escapeHtml(defaultHref)}" data-default-path="${ui.escapeHtml(
              defaultPath
            )}"`
          : ''
      }>
        ${icon(item.icon || 'star', 'nav-icon')}
        <span>${ui.escapeHtml(item.label)}</span>
        ${hasDropdown ? icon('chevron', 'nav-parent-chevron') : ''}
      </button>
      ${
        hasDropdown
          ? `<div class="nav-dropdown dropdown-panel" data-nav-dropdown aria-hidden="true">
        ${dropdownChildren.map((child) => navLinkHtml(child)).join('')}
      </div>`
          : ''
      }
    </div>
  `;
}

function updateHeaderActive() {
  const current = parseHash();
  headerEl.querySelectorAll('.main-nav .nav-link[data-nav-path]').forEach((link) => {
    link.classList.toggle('is-active', isActive(link.dataset.navPath || '', current.path));
  });
  headerEl.querySelectorAll('.main-nav .nav-entry').forEach((entry) => {
    const parent = entry.querySelector(':scope > .nav-parent');
    if (!parent) return;
    const childActive = Boolean(entry.querySelector('.nav-dropdown .nav-link.is-active'));
    const defaultPath = parent.dataset.defaultPath || '';
    const defaultActive = defaultPath ? isActive(defaultPath, current.path) : false;
    parent.classList.toggle('is-active', childActive || defaultActive);
  });
  const moreToggle = headerEl.querySelector('[data-action="toggle-nav-more"]');
  const morePanel = headerEl.querySelector('[data-nav-more-panel]');
  moreToggle?.classList.toggle('is-active', Boolean(morePanel?.querySelector('.nav-link.is-active')));
}

function displayName(user) {
  return user?.nickname || user?.username || '社员';
}

function setUserMenuOpen(open) {
  const menu = headerEl.querySelector('[data-user-menu]');
  const toggle = headerEl.querySelector('[data-action="toggle-user-menu"]');
  const panel = headerEl.querySelector('[data-user-panel]');
  menu?.classList.toggle('is-open', open);
  toggle?.setAttribute('aria-expanded', String(open));
  panel?.classList.toggle('is-open', open);
  panel?.setAttribute('aria-hidden', String(!open));
}

function setThemeMenuOpen(open) {
  const wrap = headerEl.querySelector('[data-theme-switcher]');
  const toggle = headerEl.querySelector('[data-action="toggle-theme-menu"]');
  const panel = headerEl.querySelector('[data-theme-panel]');
  wrap?.classList.toggle('is-open', open);
  toggle?.setAttribute('aria-expanded', String(open));
  panel?.classList.toggle('is-open', open);
  panel?.setAttribute('aria-hidden', String(!open));
}

function setNavMoreOpen(open) {
  const more = headerEl.querySelector('[data-nav-more]');
  const toggle = headerEl.querySelector('[data-action="toggle-nav-more"]');
  const panel = headerEl.querySelector('[data-nav-more-panel]');
  if (!more) return;
  more.dataset.open = open ? 'true' : 'false';
  toggle?.setAttribute('aria-expanded', String(open));
  panel?.classList.toggle('is-open', open);
  panel?.setAttribute('aria-hidden', String(!open));
}

function setNavEntryOpen(entry, open) {
  if (!entry) return;
  entry.classList.toggle('is-open', open);
  entry.querySelector(':scope > .nav-parent')?.setAttribute('aria-expanded', String(open));
  entry.querySelector(':scope > .nav-dropdown')?.setAttribute('aria-hidden', String(!open));
}

function setupHeaderNav() {
  const nav = headerEl.querySelector('.main-nav');
  const navMore = headerEl.querySelector('[data-nav-more]');
  const navMoreToggle = headerEl.querySelector('[data-action="toggle-nav-more"]');
  const navMorePanel = headerEl.querySelector('[data-nav-more-panel]');
  if (!nav || !navMore || !navMoreToggle || !navMorePanel) return () => {};

  const entries = [...nav.querySelectorAll(':scope > .nav-entry')];
  if (!entries.length) return () => {};
  let frame = 0;
  let disposed = false;

  function closeDropdowns() {
    headerEl.querySelectorAll('.main-nav .nav-entry.is-open').forEach((entry) => {
      setNavEntryOpen(entry, false);
    });
  }

  function layout() {
    frame = 0;
    if (disposed) return;
    closeDropdowns();
    headerEl.classList.remove('is-nav-compact');
    navMore.hidden = true;
    setNavMoreOpen(false);

    const fragment = document.createDocumentFragment();
    for (const entry of entries) {
      entry.classList.remove('is-more-link');
      fragment.appendChild(entry);
    }
    nav.insertBefore(fragment, navMore);

    if (window.matchMedia('(max-width: 640px)').matches) {
      headerEl.classList.add('is-nav-compact');
      return;
    }

    const navStyle = getComputedStyle(nav);
    const gap = Number.parseFloat(navStyle.columnGap || navStyle.gap) || 0;
    const available = nav.clientWidth;

    navMore.hidden = false;
    navMore.style.visibility = 'hidden';
    const moreWidth = navMore.offsetWidth;
    navMore.style.visibility = '';

    // 用 offsetWidth 而不是 getBoundingClientRect：大屏整体 zoom 时后者会被缩放，
    // 而 nav.clientWidth 仍是布局宽度，混用会导致导航过早收进「更多」。
    const widths = entries.map((entry) => entry.offsetWidth);
    // 应用外壳初始化时仍处于 hidden 状态，此时宽度全为 0，不能据此折叠成汉堡菜单。
    if (available <= 0 || widths.every((width) => width === 0)) {
      navMore.hidden = true;
      return;
    }
    const total = widths.reduce((sum, width) => sum + width, 0) + gap * Math.max(0, entries.length - 1);
    if (total <= available + 0.5) {
      navMore.hidden = true;
      return;
    }

    const budget = available - moreWidth - gap;
    let used = 0;
    let visible = 0;
    for (let index = 0; index < entries.length; index += 1) {
      const need = widths[index] + (visible ? gap : 0);
      if (used + need > budget + 0.5) break;
      used += need;
      visible += 1;
    }

    if (visible === 0) {
      navMore.hidden = true;
      headerEl.classList.add('is-nav-compact');
      return;
    }

    navMore.hidden = false;
    for (let index = visible; index < entries.length; index += 1) {
      const entry = entries[index];
      entry.classList.add('is-more-link');
      navMorePanel.appendChild(entry);
    }
    updateHeaderActive();
  }

  const schedule = () => {
    if (disposed || frame) return;
    frame = requestAnimationFrame(layout);
  };

  const onDocumentClick = (event) => {
    if (!navMore.contains(event.target)) setNavMoreOpen(false);
  };
  const onKeyDown = (event) => {
    if (event.key === 'Escape') {
      setNavMoreOpen(false);
      setUserMenuOpen(false);
      closeDropdowns();
    }
  };

  navMoreToggle.addEventListener('click', (event) => {
    event.stopPropagation();
    const open = navMore.dataset.open !== 'true';
    if (open) setUserMenuOpen(false);
    setNavMoreOpen(open);
  });
  navMorePanel.addEventListener('click', () => setNavMoreOpen(false));
  document.addEventListener('click', onDocumentClick);
  document.addEventListener('keydown', onKeyDown);
  window.addEventListener('resize', schedule);
  const observer = window.ResizeObserver ? new ResizeObserver(schedule) : null;
  observer?.observe(headerEl.querySelector('.header-inner'));
  document.fonts?.ready.then(schedule).catch(() => {});
  layout();

  return () => {
    disposed = true;
    if (frame) cancelAnimationFrame(frame);
    observer?.disconnect();
    window.removeEventListener('resize', schedule);
    document.removeEventListener('click', onDocumentClick);
    document.removeEventListener('keydown', onKeyDown);
  };
}

function renderHeader() {
  headerNavCleanup?.();
  headerNavCleanup = null;
  const items = navigationItems();
  const links = items.map((item) => navEntryHtml(item)).join('');

  const authArea = state.user
    ? `
      <div class="user-menu" data-user-menu>
        <button type="button" class="user-summary" data-action="toggle-user-menu" aria-label="账号菜单" aria-expanded="false" aria-haspopup="true">
          ${ui.avatarHtml(displayName(state.user), { size: 'sm', avatar: state.user.avatar })}
          <span class="user-name">${ui.escapeHtml(displayName(state.user))}</span>
          ${icon('chevron', 'icon user-chevron')}
        </button>
        <div class="user-panel dropdown-panel" data-user-panel aria-hidden="true">
          <div class="user-panel-head">
            ${ui.avatarHtml(displayName(state.user), { size: 'md', avatar: state.user.avatar })}
            <div>
              <strong>${ui.escapeHtml(displayName(state.user))}</strong>
              <span>${ui.escapeHtml(state.user.email || state.user.username)}</span>
              <em>${ui.escapeHtml((state.user.roleNames || []).join(' / ') || '社员')}</em>
            </div>
          </div>
          <a href="#/profile">${icon('user')}个人中心</a>
          <a href="#/players">${icon('closet')}我的角色</a>
          <a href="#/upload">${icon('upload')}上传材质</a>
          ${state.user.isAdmin ? `<a href="#/admin">${icon('admin')}管理后台</a>` : ''}
          <button type="button" class="menu-danger" data-action="logout">${icon('logout')}退出登录</button>
        </div>
      </div>
    `
    : `
      <a class="btn btn-ghost btn-sm header-login" href="#/login">登录</a>
      <a class="btn btn-primary btn-sm" href="#/login?tab=register">注册</a>
    `;

  headerEl.innerHTML = `
    <div class="header-inner">
      <a class="brand" href="#/" aria-label="${ui.escapeHtml(state.settings.site_name)}">
        <img class="brand-badge" src="/assets/brand/badge.png" alt="" width="44" height="44" />
        <span class="brand-copy">
          <strong>${ui.escapeHtml(state.settings.site_short_name || '星空社')}</strong>
        </span>
      </a>
      <button class="icon-btn mobile-toggle" data-action="toggle-nav" aria-label="展开导航" aria-expanded="false">
        ${icon('layers')}
      </button>
      <nav class="main-nav" aria-label="主导航">
        ${links}
        <div class="nav-more" data-nav-more hidden>
          <button class="nav-more-toggle" type="button" data-action="toggle-nav-more" aria-expanded="false" aria-haspopup="true">
            <span>更多</span>${icon('chevron', 'nav-more-chevron')}
          </button>
          <div class="nav-more-panel dropdown-panel" data-nav-more-panel aria-hidden="true"></div>
        </div>
      </nav>
      <div class="header-actions">${themeSwitcherHtml()}${authArea}</div>
    </div>
  `;
  updateHeaderActive();

  const toggle = headerEl.querySelector('[data-action="toggle-nav"]');
  const nav = headerEl.querySelector('.main-nav');
  toggle?.addEventListener('click', () => {
    const open = headerEl.classList.toggle('nav-open');
    toggle.setAttribute('aria-expanded', String(open));
    toggle.setAttribute('aria-label', open ? '收起导航' : '展开导航');
  });
  nav?.addEventListener('click', (event) => {
    if (event.target.closest('[data-action="toggle-nav-group"]')) return;
    headerEl.classList.remove('nav-open');
  });

  headerEl.querySelectorAll('[data-action="toggle-nav-group"]').forEach((button) => {
    button.addEventListener('click', (event) => {
      event.stopPropagation();
      const entry = button.closest('.nav-entry');
      if (!entry) return;
      const defaultHref = button.dataset.defaultHref;
      if (defaultHref) {
        headerEl.querySelectorAll('.nav-entry.is-open').forEach((other) => setNavEntryOpen(other, false));
        setUserMenuOpen(false);
        setNavMoreOpen(false);
        headerEl.classList.remove('nav-open');
        if (/^https?:\/\//i.test(defaultHref)) {
          window.open(defaultHref, '_blank', 'noopener,noreferrer');
        } else if (defaultHref.startsWith('#')) {
          if (location.hash !== defaultHref) location.hash = defaultHref;
        } else {
          location.href = defaultHref;
        }
        return;
      }
      const open = !entry.classList.contains('is-open');
      headerEl.querySelectorAll('.nav-entry.is-open').forEach((other) => {
        if (other !== entry) setNavEntryOpen(other, false);
      });
      if (open) setUserMenuOpen(false);
      setNavEntryOpen(entry, open);
    });
  });
  headerEl.querySelectorAll('.nav-entry.has-children').forEach((entry) => {
    let closeTimer = null;
    const canHover = () => window.matchMedia?.('(hover: hover) and (pointer: fine)').matches;
    entry.addEventListener('mouseenter', () => {
      if (!canHover()) return;
      clearTimeout(closeTimer);
      headerEl.querySelectorAll('.nav-entry.is-open').forEach((other) => {
        if (other !== entry) setNavEntryOpen(other, false);
      });
      setNavEntryOpen(entry, true);
    });
    entry.addEventListener('mouseleave', () => {
      if (!canHover()) return;
      clearTimeout(closeTimer);
      closeTimer = setTimeout(() => {
        if (!entry.matches(':hover')) setNavEntryOpen(entry, false);
      }, 140);
    });
  });
  const navMoreWrap = headerEl.querySelector('[data-nav-more]');
  if (navMoreWrap) {
    let closeTimer = null;
    const canHover = () => window.matchMedia?.('(hover: hover) and (pointer: fine)').matches;
    navMoreWrap.addEventListener('mouseenter', () => {
      if (!canHover() || navMoreWrap.hidden) return;
      clearTimeout(closeTimer);
      setUserMenuOpen(false);
      setNavMoreOpen(true);
    });
    navMoreWrap.addEventListener('mouseleave', () => {
      if (!canHover()) return;
      clearTimeout(closeTimer);
      closeTimer = setTimeout(() => {
        if (!navMoreWrap.matches(':hover')) setNavMoreOpen(false);
      }, 140);
    });
  }
  headerEl.querySelectorAll('.nav-dropdown .nav-link').forEach((link) => {
    link.addEventListener('click', () => {
      const entry = link.closest('.nav-entry');
      if (entry) setNavEntryOpen(entry, false);
    });
  });

  const userMenu = headerEl.querySelector('[data-user-menu]');
  const userPanel = headerEl.querySelector('[data-user-panel]');
  headerEl.querySelector('[data-action="toggle-user-menu"]')?.addEventListener('click', (event) => {
    event.stopPropagation();
    const open = !userMenu?.classList.contains('is-open');
    if (open) {
      setNavMoreOpen(false);
      setThemeMenuOpen(false);
    }
    setUserMenuOpen(open);
  });
  userPanel?.addEventListener('click', () => setUserMenuOpen(false));

  const themeSwitcher = headerEl.querySelector('[data-theme-switcher]');
  const themePanel = headerEl.querySelector('[data-theme-panel]');
  headerEl.querySelector('[data-action="toggle-theme-menu"]')?.addEventListener('click', (event) => {
    event.stopPropagation();
    const open = !themePanel?.classList.contains('is-open');
    if (open) {
      setUserMenuOpen(false);
      setNavMoreOpen(false);
      headerEl.querySelectorAll('.nav-entry.is-open').forEach((entry) => setNavEntryOpen(entry, false));
    }
    setThemeMenuOpen(open);
  });
  headerEl.querySelectorAll('[data-theme-choice]').forEach((button) => {
    button.addEventListener('click', () => {
      applyUserTheme(button.dataset.themeChoice, true);
      setThemeMenuOpen(false);
    });
  });

  headerEl.querySelector('[data-action="logout"]')?.addEventListener('click', async () => {
    setUserMenuOpen(false);
    try {
      await api.post('/auth/logout');
    } catch {
      // 忽略退出请求错误，本地状态仍然清理
    }
    // 退出后整页刷新，避免顶部导航残留登录态的菜单项
    location.hash = '#/';
    location.reload();
  });

  if (headerOutsideHandler) {
    document.removeEventListener('click', headerOutsideHandler);
    headerOutsideHandler = null;
  }
  headerOutsideHandler = (event) => {
    if (userMenu && !userMenu.contains(event.target)) setUserMenuOpen(false);
    if (themeSwitcher && !themeSwitcher.contains(event.target)) setThemeMenuOpen(false);
    headerEl.querySelectorAll('.nav-entry.is-open').forEach((entry) => {
      if (!entry.contains(event.target)) setNavEntryOpen(entry, false);
    });
  };
  document.addEventListener('click', headerOutsideHandler);

  headerNavCleanup = setupHeaderNav();
}

function renderAnnouncement() {
  const text = String(state.settings.announcement || '').trim();
  if (!text || sessionStorage.getItem('swust-announcement-dismissed') === text) {
    announcementEl.innerHTML = '';
    return;
  }
  announcementEl.innerHTML = `
    <div class="announcement-bar">
      <div class="announcement-inner">
        <span class="announcement-icon">${icon('sparkles')}</span>
        <p>${ui.escapeHtml(text)}</p>
        <button class="icon-btn" data-action="dismiss-announcement" aria-label="关闭公告">${icon('close')}</button>
      </div>
    </div>
  `;
  announcementEl.querySelector('[data-action="dismiss-announcement"]')?.addEventListener('click', () => {
    sessionStorage.setItem('swust-announcement-dismissed', text);
    announcementEl.innerHTML = '';
  });
}

function renderFooter() {
  const year = new Date().getFullYear();
  const yggdrasil = state.home?.yggdrasilUrl || `${location.origin}/api/yggdrasil`;
  const policeNumber = String(state.settings.police_number || '').trim();
  const policeCode = policeNumber.match(/\d{10,}/)?.[0] || '';
  const policeHref = policeCode
    ? `https://beian.mps.gov.cn/#/query/webSearch?code=${encodeURIComponent(policeCode)}`
    : 'https://beian.mps.gov.cn/';
  const beian = [
    state.settings.icp_number
      ? `<a href="https://beian.miit.gov.cn/" target="_blank" rel="noopener noreferrer">${ui.escapeHtml(
          state.settings.icp_number
        )}</a>`
      : '',
    policeNumber
      ? `<a class="footer-police" href="${policeHref}" target="_blank" rel="noreferrer"><img src="/assets/brand/beian-police.png" alt="" width="18" height="20" />${ui.escapeHtml(
          policeNumber
        )}</a>`
      : '',
  ]
    .filter(Boolean)
    .join(' · ');
  const serverPlugin = state.plugins.find((plugin) => plugin.id === 'minecraft-server' && plugin.nav);
  footerEl.innerHTML = `
    <div class="footer-inner">
      <div class="footer-brand">
        <img src="/assets/brand/badge.png" alt="" width="52" height="52" />
        <div>
          <strong>${ui.escapeHtml(state.settings.site_name)}</strong>
          <p>${ui.escapeHtml(state.settings.footer_text || '')}</p>
        </div>
      </div>
      <div class="footer-links">
        <a href="#/library">皮肤库</a>
        <a href="#/players">角色与衣柜</a>
        ${serverPlugin ? `<a href="#/plugin/${encodeURIComponent(serverPlugin.id)}">${ui.escapeHtml(serverPlugin.nav.title || '服务器')}</a>` : ''}
        ${state.user?.isAdmin ? '<a href="#/admin">管理后台</a>' : ''}
      </div>
      <nav class="footer-links footer-legal-links" aria-label="条款与隐私">
        <span class="footer-links-title">条款与合规</span>
        <a href="#/terms">使用条款</a>
        <a href="#/privacy">隐私声明</a>
        <a href="#/content-policy">内容规范</a>
      </nav>
      <div class="footer-meta">
        <span>联机认证</span>
        <code>${ui.escapeHtml(yggdrasil)}</code>
        <button class="btn btn-ghost btn-sm" data-action="copy-ygg">复制</button>
      </div>
      <p class="footer-copy">© ${year} SWUST Minecraft 星空社 · 在方块宇宙里相遇${beian ? ` · ${beian}` : ''}</p>
    </div>
  `;
  footerEl.querySelector('[data-action="copy-ygg"]')?.addEventListener('click', () => {
    ui.copyText(yggdrasil, '认证服务器地址已复制');
  });
}

function setAuth(user, csrfToken) {
  const previousUserId = state.user?.id || '';
  state.user = user || null;
  state.csrfToken = csrfToken || null;
  setCsrf(state.csrfToken);
  renderHeader();
  if (previousUserId !== (state.user?.id || '')) {
    refreshSite();
    refreshAdminMenus();
  }
}

async function refreshAuth() {
  try {
    const data = await api.get('/auth/me');
    setAuth(data.user, data.csrfToken);
    state.counts = data.counts || null;
    return data.user;
  } catch {
    setAuth(null, null);
    return null;
  }
}

async function refreshAdminMenus() {
  if (!state.user?.isAdmin) {
    state.adminMenus = [];
    return;
  }
  try {
    const data = await api.get('/admin/menus/nav');
    state.adminMenus = data.items || [];
  } catch {
    // 保留上一次菜单结构，避免侧栏闪烁
  }
}

async function refreshPlugins() {
  try {
    const data = await api.get('/plugins');
    state.plugins = data.items;
    renderHeader();
  } catch {
    // 插件列表失败不影响核心页面
  }
}

const USER_THEME_KEY = 'swust.siteTheme';
const DEFAULT_THEME = 'blue';
const THEME_OPTIONS = [
  { value: 'blue', label: '钻石蓝', hint: '清爽的钻石与冰蓝色调', bg: '#dce8f2', accent: '#3b739f' },
  { value: 'gray', label: '官方界面灰', hint: 'Minecraft 原版 GUI 灰色调', bg: '#929292', accent: '#5a5a5a' },
  { value: 'green', label: '草方块绿', hint: '草方块与羊皮纸的经典绿色', bg: '#e8eee0', accent: '#5c9134' },
  { value: 'red', label: '红石红', hint: '红石与红砖的暖色调', bg: '#eee0d8', accent: '#9f3e2f' },
  { value: 'purple', label: '紫水晶紫', hint: '紫水晶与下界传送门的紫色', bg: '#e8e1f0', accent: '#6e4a98' },
  { value: 'orange', label: '南瓜橙', hint: '南瓜与秋日暖阳的橙黄色调', bg: '#f3e6cb', accent: '#b06216' },
];

function getStoredTheme() {
  try {
    const saved = localStorage.getItem(USER_THEME_KEY);
    return THEME_OPTIONS.some((option) => option.value === saved) ? saved : DEFAULT_THEME;
  } catch {
    return DEFAULT_THEME;
  }
}

function applyUserTheme(theme, persist = false) {
  const value = THEME_OPTIONS.some((option) => option.value === theme) ? theme : DEFAULT_THEME;
  document.body.dataset.theme = value;
  if (persist) {
    try {
      localStorage.setItem(USER_THEME_KEY, value);
    } catch {
      // 浏览器禁用本地存储时仅本次会话生效
    }
  }
  document.querySelectorAll('[data-theme-choice]').forEach((button) => {
    const active = button.dataset.themeChoice === value;
    button.classList.toggle('is-active', active);
    button.setAttribute('aria-pressed', String(active));
  });
}

function themeSwitcherHtml() {
  const current = getStoredTheme();
  return `
    <div class="theme-switcher" data-theme-switcher>
      <button class="theme-toggle" type="button" data-action="toggle-theme-menu" aria-label="切换配色主题" aria-haspopup="true" aria-expanded="false" title="切换配色主题">
        ${icon('palette')}<span class="theme-toggle-label">主题</span>
      </button>
      <div class="theme-panel dropdown-panel" data-theme-panel aria-hidden="true">
        <p class="theme-panel-title">选择配色主题</p>
        ${THEME_OPTIONS.map(
          (option) => `
          <button class="theme-choice${option.value === current ? ' is-active' : ''}" type="button" data-theme-choice="${option.value}" aria-pressed="${option.value === current}">
            <span class="theme-swatch" style="--swatch-bg:${option.bg};--swatch-accent:${option.accent}"><i></i><i></i></span>
            <span class="theme-choice-copy"><strong>${option.label}</strong><small>${option.hint}</small></span>
          </button>`
        ).join('')}
      </div>
    </div>
  `;
}

async function refreshSite() {
  try {
    const home = await api.get('/home');
    state.home = home;
    state.settings = home.settings;
    state.menus = Array.isArray(home.menus) ? home.menus : [];
    renderHeader();
    renderAnnouncement();
    renderFooter();
    document.title = `${state.settings.site_name} · 皮肤站`;
  } catch {
    // ignore
  }
}

function pageContext({ path, query }) {
  return {
    state,
    api,
    ui,
    icon,
    path,
    query,
    navigate,
    setAuth,
    refreshAuth,
    refreshPlugins,
    refreshSite,
    refreshAdminMenus,
    reloadRoute,
    skin2d: { drawSkinCard, drawCapePreview, placeholderSkinCanvas },
    user: state.user,
    settings: state.settings,
    plugins: state.plugins,
    menus: state.menus,
    adminMenus: state.adminMenus,
  };
}

function routeRequiresAuth(path) {
  return ['/players', '/closet', '/upload', '/profile'].includes(path);
}

function routeRequiresAdmin(path) {
  return path === '/admin' || path.startsWith('/admin/');
}

async function handleRoute() {
  const { path, query } = parseHash();
  const ctx = pageContext({ path, query });

  if (routeRequiresAuth(path) && !state.user) {
    navigate(`/login?next=${encodeURIComponent(path)}`);
    ui.toast('请先登录，再继续探索星空', 'info');
    return;
  }
  if (routeRequiresAdmin(path) && !state.user?.isAdmin) {
    navigate('/');
    ui.toast('管理后台仅对管理员开放', 'error');
    return;
  }

  const reducedMotion = prefersReducedMotion();
  const sequence = ++routeSequence;
  const progress = beginRouteProgress();
  // 管理后台内部切页时复用已有外壳，只替换内容区，避免左侧栏整块重建闪烁。
  const existingAdminHost = routeRequiresAdmin(path)
    ? mainEl.querySelector(':scope > .route-page:not(.route-page-staged) > .yd-admin')?.parentElement || null
    : null;
  const reuseAdminShell = Boolean(existingAdminHost);

  let leavingAnimation = null;
  if (!reuseAdminShell) {
    mainEl.classList.remove('page-enter');
    routeAnimation?.cancel();
    routeAnimation = null;
    if (typeof mainEl.animate === 'function') {
      leavingAnimation = mainEl.animate(
        reducedMotion
          ? [{ opacity: 1 }, { opacity: 0 }]
          : [
              { opacity: 1, transform: 'none' },
              { opacity: 0, transform: 'translateY(-6px)' },
            ],
        {
          duration: reducedMotion ? 180 : 200,
          easing: 'ease',
          fill: 'forwards',
        }
      );
      routeAnimation = leavingAnimation;
      // 后台标签页里 Web Animations 时钟可能暂停，不能无限等 finished。
      await Promise.race([
        leavingAnimation.finished.catch(() => {}),
        new Promise((resolve) => setTimeout(resolve, 260)),
      ]);
    }
  }
  if (sequence !== routeSequence) {
    leavingAnimation?.cancel();
    if (routeAnimation === leavingAnimation) routeAnimation = null;
    endRouteProgress(progress);
    return;
  }
  currentCleanup?.();
  currentCleanup = null;
  if (mainEl.contains(document.activeElement)) document.activeElement.blur();
  mainEl.querySelectorAll(':scope > .route-page-staged').forEach((node) => node.remove());
  mainEl.classList.remove('page-enter');
  let pageHost;
  if (reuseAdminShell) {
    pageHost = existingAdminHost;
  } else {
    pageHost = document.createElement('div');
    pageHost.className = 'route-page route-page-staged';
    mainEl.append(pageHost);
  }

  let render = null;
  if (path === '/') render = renderHome;
  else if (path === '/login') render = renderLogin;
  else if (path === '/launcher-login') render = renderLauncherLogin;
  else if (path === '/terms') render = (root, routeCtx) => renderLegal(root, routeCtx, 'terms');
  else if (path === '/privacy') render = (root, routeCtx) => renderLegal(root, routeCtx, 'privacy');
  else if (path === '/content-policy') render = (root, routeCtx) => renderLegal(root, routeCtx, 'content-policy');
  else if (path === '/library') render = renderLibrary;
  else if (path === '/players') render = renderPlayers;
  else if (path === '/closet') render = renderCloset;
  else if (path === '/upload') render = renderUpload;
  else if (path === '/profile') render = renderProfile;
  else if (path === '/admin' || path.startsWith('/admin/')) render = renderAdmin;
  else if (path.startsWith('/plugin/')) render = renderPlugin;

  updateHeaderActive();
  document.title = `${state.settings.site_name} · 皮肤站`;
  document.body.classList.toggle('is-home', path === '/');
  document.body.classList.toggle('is-auth', path === '/login');
  document.body.classList.toggle('is-launcher-login', path === '/launcher-login');
  document.body.classList.toggle('is-admin', routeRequiresAdmin(path));

  if (!render) {
    if (!reuseAdminShell) pageHost.remove();
    mainEl.innerHTML = `
      <section class="notfound">
        <span class="notfound-code">404</span>
        <h1>这颗星还没有被点亮</h1>
        <p>你访问的页面不存在，或者已经被星尘带走。</p>
        <a class="btn btn-primary" href="#/">回到首页</a>
      </section>
    `;
    mainEl.classList.add('page-enter');
    leavingAnimation?.cancel();
    if (routeAnimation === leavingAnimation) routeAnimation = null;
    endRouteProgress(progress);
    return;
  }

  let cleanup = null;
  try {
    cleanup = await render(pageHost, ctx);
  } catch (error) {
    console.error(error);
    if (sequence !== routeSequence) {
      if (!reuseAdminShell) pageHost.remove();
      return;
    }
    if (error.status === 401) {
      if (!reuseAdminShell) pageHost.remove();
      leavingAnimation?.cancel();
      if (routeAnimation === leavingAnimation) routeAnimation = null;
      await refreshAuth();
      navigate(`/login?next=${encodeURIComponent(path)}`);
      return;
    }
    mainEl.innerHTML = `
      <section class="page-error">
        <span class="empty-icon">${icon('moon')}</span>
        <h1>页面暂时没有响应</h1>
        <p>${ui.escapeHtml(error.message || '未知错误')}</p>
        <button class="btn btn-primary" data-action="retry">重新加载</button>
      </section>
    `;
    mainEl.querySelector('[data-action="retry"]')?.addEventListener('click', handleRoute);
  } finally {
    endRouteProgress(progress);
  }

  if (sequence !== routeSequence) {
    if (typeof cleanup === 'function') cleanup();
    if (!reuseAdminShell) pageHost.remove();
    return;
  }
  if (typeof cleanup === 'function') currentCleanup = cleanup;
  if (!reuseAdminShell) {
    pageHost.classList.remove('route-page-staged');
    mainEl.replaceChildren(pageHost);
  }

  if (lastPath !== path) {
    window.scrollTo({ top: 0, behavior: 'instant' });
    lastPath = path;
  }
  if (!reuseAdminShell) {
    mainEl.classList.add('page-enter');
    if (reducedMotion && typeof mainEl.animate === 'function') {
      mainEl.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 320, easing: 'ease' });
    }
  }
  leavingAnimation?.cancel();
  if (routeAnimation === leavingAnimation) routeAnimation = null;
  mainEl.focus({ preventScroll: true });
}

async function reloadRoute() {
  currentCleanup?.();
  currentCleanup = null;
  mainEl.replaceChildren();
  await handleRoute();
}

async function bootstrap() {
  const boot = document.getElementById('boot');
  const app = document.getElementById('app');
  const bootProgress = boot?.querySelector('.boot-progress');
  let bootPercent = 8;
  const updateBootProgress = (value) => {
    bootPercent = Math.max(bootPercent, Math.min(100, Math.round(value)));
    if (!bootProgress) return;
    bootProgress.setAttribute('aria-valuenow', String(bootPercent));
    const fill = bootProgress.querySelector('span');
    if (fill) fill.style.width = `${bootPercent}%`;
  };
  updateBootProgress(10);
  try {
    const meRequest = api
      .get('/auth/me')
      .catch(() => ({ user: null }))
      .then((data) => {
        updateBootProgress(30);
        return data;
      });
    const homeRequest = api.get('/home').then((data) => {
      updateBootProgress(64);
      return data;
    });
    const pluginsRequest = api
      .get('/plugins')
      .catch(() => ({ items: [] }))
      .then((data) => {
        updateBootProgress(80);
        return data;
      });
    const [me, home, pluginData] = await Promise.all([meRequest, homeRequest, pluginsRequest]);
    updateBootProgress(88);
    state.user = me.user;
    state.csrfToken = me.csrfToken;
    state.counts = me.counts || null;
    setCsrf(me.csrfToken);
    state.home = home;
    state.settings = home.settings;
    state.menus = Array.isArray(home.menus) ? home.menus : [];
    state.plugins = pluginData.items;
    applyUserTheme(getStoredTheme());
    if (state.user?.isAdmin) await refreshAdminMenus();
    updateBootProgress(96);

    document.title = `${state.settings.site_name} · 皮肤站`;
    renderHeader();
    renderAnnouncement();
    renderFooter();
    app.hidden = false;
    // 显示应用外壳后重新渲染一次顶部导航，确保导航宽度按真实布局计算而不是 0。
    renderHeader();
    updateBootProgress(100);
    boot?.classList.add('is-done');
    setTimeout(() => boot?.remove(), 320);
    if (state.user?.mustChangePassword) {
      mainEl.innerHTML = '<section class="page-loading">请先修改初始密码</section>';
      promptInitialPassword({
        setAuth,
        csrfToken: state.csrfToken,
        email: state.user.email,
        onDone: () => {
          location.hash = '#/profile?welcome=1';
          location.reload();
        },
      });
      return;
    }
    window.addEventListener('hashchange', handleRoute);
    window.addEventListener('auth:expired', async () => {
      if (!state.user) return;
      await refreshAuth();
      ui.toast('登录状态已过期，请重新登录', 'error');
      const { path } = parseHash();
      if (routeRequiresAuth(path) || routeRequiresAdmin(path)) {
        navigate(`/login?next=${encodeURIComponent(path)}`);
      }
    });
    await handleRoute();
  } catch (error) {
    console.error(error);
    if (boot) {
      boot.innerHTML = `
        <img src="/assets/brand/badge.png" alt="" class="boot-badge" />
        <p>加载失败：${ui.escapeHtml(error.message || '服务暂时不可用')}</p>
        <details class="boot-error-detail">
          <summary>技术细节</summary>
          <pre>${ui.escapeHtml(error.stack || String(error))}</pre>
        </details>
        <button class="btn btn-primary" data-retry>重新连接</button>
      `;
      boot.querySelector('[data-retry]')?.addEventListener('click', () => location.reload());
    }
  }
}

function initBackToTop() {
  const button = document.getElementById('back-to-top');
  if (!button) return;
  let queued = false;
  const update = () => {
    const top = window.scrollY || document.documentElement.scrollTop || 0;
    button.classList.toggle('is-visible', top > 320);
  };
  const requestUpdate = () => {
    if (queued) return;
    queued = true;
    requestAnimationFrame(() => {
      queued = false;
      update();
    });
  };
  window.addEventListener('scroll', requestUpdate, { passive: true });
  window.addEventListener('resize', requestUpdate, { passive: true });
  window.addEventListener('hashchange', requestUpdate);
  button.addEventListener('click', () => {
    window.scrollTo({ top: 0, behavior: prefersReducedMotion() ? 'auto' : 'smooth' });
  });
  update();
}

window.addEventListener('storage', (event) => {
  if (event.key === USER_THEME_KEY) applyUserTheme(getStoredTheme());
});

initCustomSelects();
initTableResize();
initBackToTop();
bootstrap();
