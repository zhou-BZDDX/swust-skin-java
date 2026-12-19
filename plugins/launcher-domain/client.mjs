const STYLE = `
<style>
.ld-page { display:flex; flex-direction:column; gap:18px; }
.ld-hero { position:relative; overflow:hidden; display:flex; gap:18px; align-items:center; padding:26px; border-radius:22px; border:1px solid var(--line); background:linear-gradient(135deg, rgba(44,76,102,.10), rgba(156,195,230,.16)); }
.ld-hero img { width:72px; height:72px; border-radius:20px; object-fit:cover; border:1px solid rgba(255,255,255,.7); background:#fff; }
.ld-hero h1 { margin:2px 0 4px; font-family:var(--font-display); font-size:30px; line-height:1.2; }
.ld-hero p { margin:0; color:var(--muted); font-size:13px; }
.ld-badge { display:inline-flex; align-items:center; gap:6px; padding:3px 9px; border-radius:999px; background:rgba(44,76,102,.1); color:var(--navy); font-size:10px; font-weight:700; letter-spacing:.08em; }
.ld-grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(320px,1fr)); gap:16px; }
.ld-card { padding:20px; border-radius:18px; border:1px solid var(--line); background:#fff; }
.ld-card h2 { margin:0 0 4px; font-size:18px; }
.ld-card > p { margin:0 0 14px; color:var(--muted); font-size:12px; }
.ld-drag { display:flex; align-items:center; justify-content:space-between; gap:12px; padding:14px; border-radius:14px; border:1px dashed rgba(44,76,102,.28); background:rgba(156,195,230,.12); cursor:grab; user-select:none; }
.ld-drag code { font-size:11px; color:var(--navy); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.ld-actions { display:flex; flex-wrap:wrap; gap:8px; margin-top:12px; }
.ld-announcement { white-space:pre-wrap; font-size:13px; line-height:1.75; color:var(--text); }
.ld-server { display:flex; flex-direction:column; gap:8px; padding:16px; border-radius:14px; border:1px solid var(--line); background:var(--paper); }
.ld-server-top { display:flex; align-items:center; justify-content:space-between; gap:10px; }
.ld-server h3 { margin:0; font-size:15px; }
.ld-server code { font-size:11px; color:var(--navy); }
.ld-server p { margin:0; font-size:11.5px; color:var(--muted); }
.ld-server-meta { display:flex; flex-wrap:wrap; gap:6px 14px; font-size:10.5px; color:var(--muted-2); }
.ld-resource { display:flex; align-items:center; justify-content:space-between; gap:12px; padding:12px 0; border-bottom:1px solid var(--line); }
.ld-resource:last-child { border-bottom:0; }
.ld-resource strong { display:block; font-size:13px; }
.ld-resource small { color:var(--muted); font-size:11px; }
.ld-admin-form { display:grid; grid-template-columns:repeat(auto-fit,minmax(240px,1fr)); gap:14px; }
.ld-admin-form .field { margin:0; }
.ld-admin-form .field.full { grid-column:1/-1; }
.ld-section-head { display:flex; align-items:center; justify-content:space-between; gap:12px; margin-bottom:12px; }
.ld-section-head h2 { margin:0; }
.ld-empty { padding:24px; text-align:center; color:var(--muted); font-size:12px; }
.ld-pack-actions { display:inline-flex; align-items:center; justify-content:flex-end; gap:6px; white-space:nowrap; }
.ld-pack-table { table-layout:fixed; width:100%; }
.ld-pack-table th, .ld-pack-table td { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.ld-pack-table .table-actions-col, .ld-pack-table td.table-actions { width:210px; }
.ld-pack-actions .btn { margin-left:0; }
.ld-home-editor { display:flex; flex-direction:column; gap:12px; }
.ld-home-toolbar { display:flex; flex-wrap:wrap; align-items:center; gap:6px 14px; padding:9px 12px; border:1px solid var(--line); border-radius:12px; background:rgba(44,76,102,.04); color:var(--muted); font-size:11.5px; }
.ld-home-toolbar strong { color:var(--text); font-size:12px; }
.ld-home-toolbar > span { display:inline-flex; align-items:center; gap:5px; }
.ld-home-toolbar .ld-home-status { margin-left:auto; padding:2px 8px; border-radius:999px; background:rgba(44,76,102,.08); color:var(--muted); font-weight:600; }
.ld-home-toolbar .ld-home-status[data-dirty="1"] { background:rgba(255,170,50,.14); color:#b86a00; }
.ld-home-legend-dot { width:7px; height:7px; border-radius:2px; background:#5b9dff; }
.ld-home-legend-corner { width:7px; height:7px; border-right:2px solid #5b9dff; border-bottom:2px solid #5b9dff; }
.ld-home-legend-dock { width:7px; height:7px; border-radius:2px; border-left:2px solid #5b9dff; background:rgba(91,157,255,.28); }
.ld-home-vis-row { display:flex; flex-wrap:wrap; align-items:center; gap:6px; padding:8px 10px; border:1px solid var(--line); border-radius:11px; background:rgba(44,76,102,.02); }
.ld-home-vis-label { margin-right:2px; color:var(--muted); font-size:11px; font-weight:600; }
.ld-home-vis-toggle { display:inline-flex; align-items:center; gap:5px; height:26px; padding:0 9px; border:1px solid var(--line); border-radius:999px; background:rgba(255,255,255,.72); color:var(--muted); font:inherit; font-size:11px; cursor:pointer; transition:background .15s, border-color .15s, color .15s; }
.ld-home-vis-toggle:hover { border-color:rgba(80,130,210,.4); color:var(--text); }
.ld-home-vis-toggle[aria-pressed="true"] { border-color:rgba(63,125,240,.34); background:rgba(63,125,240,.12); color:#245fc4; font-weight:600; }
.ld-home-vis-toggle[aria-pressed="false"] { background:rgba(120,135,155,.09); color:var(--muted-2); text-decoration:line-through; }
.ld-home-vis-dot { width:6px; height:6px; border-radius:50%; background:currentColor; opacity:.72; flex:0 0 auto; }
.ld-home-canvas-shell { border-radius:16px; overflow:hidden; border:1px solid rgba(118,148,200,.26); background:#0b1019; box-shadow:0 14px 34px rgba(15,28,52,.14); }
.ld-home-canvas-bar { display:flex; align-items:center; justify-content:space-between; gap:10px; padding:9px 14px; background:linear-gradient(180deg,#131c2c,#0e1522); border-bottom:1px solid rgba(130,165,220,.15); color:#c8d7ef; font-size:11px; letter-spacing:.02em; }
.ld-home-dots { display:inline-flex; gap:5px; }
.ld-home-dots i { width:7px; height:7px; border-radius:50%; background:#354259; display:block; }
.ld-home-dots i:nth-child(1) { background:#ff6b6b; }
.ld-home-dots i:nth-child(2) { background:#f5c451; }
.ld-home-dots i:nth-child(3) { background:#45cf8f; }
.ld-home-viewport { position:relative; overflow:auto; background:#090e17; }
.ld-home-viewport-inner { position:relative; min-width:0; }
.ld-home-stage { position:absolute; left:0; top:0; width:1164px; height:720px; transform-origin:0 0; overflow:hidden; background:radial-gradient(circle at 18% 0%, rgba(64,124,255,.14), transparent 40%), radial-gradient(circle at 86% 6%, rgba(137,92,255,.12), transparent 36%), #0b111d; }
.ld-home-stage::before { content:""; position:absolute; inset:0; background-image:radial-gradient(rgba(142,174,228,.13) 1px, transparent 1px); background-size:20px 20px; opacity:.4; pointer-events:none; }
.ld-home-guides { position:absolute; inset:0; z-index:50; pointer-events:none; }
.ld-home-guide-v { position:absolute; top:0; bottom:0; width:1px; background:#6cacff; box-shadow:0 0 7px rgba(108,172,255,.8); }
.ld-home-guide-h { position:absolute; left:0; right:0; height:1px; background:#6cacff; box-shadow:0 0 7px rgba(108,172,255,.8); }
.ld-home-card { position:absolute; z-index:2; display:flex; flex-direction:column; box-sizing:border-box; border-radius:14px; border:1px solid rgba(140,168,218,.2); background:linear-gradient(180deg, rgba(27,37,56,.96), rgba(17,24,39,.97)); box-shadow:0 10px 24px rgba(0,0,0,.22); color:#e6eefb; overflow:hidden; cursor:grab; user-select:none; touch-action:none; transition:border-color .15s, box-shadow .15s, opacity .15s; }
.ld-home-card:hover { border-color:rgba(116,164,255,.48); box-shadow:0 14px 30px rgba(0,0,0,.32); }
.ld-home-card.is-dragging { cursor:grabbing; z-index:30; border-color:#5b9dff; box-shadow:0 18px 40px rgba(0,0,0,.46), 0 0 0 1px rgba(91,157,255,.5); transition:none; }
.ld-home-card.is-resizing { z-index:30; border-color:#5b9dff; box-shadow:0 18px 40px rgba(0,0,0,.46), 0 0 0 1px rgba(91,157,255,.5); transition:none; }
.ld-home-card.is-invalid { border-color:#ff6b7a !important; box-shadow:0 0 0 2px rgba(255,107,122,.35), 0 18px 40px rgba(0,0,0,.46) !important; }
.ld-home-card.is-hidden-preview { z-index:1; opacity:.4; border-style:dashed; }
.ld-home-card.is-hidden-preview:hover { opacity:.62; }
.ld-home-card.is-docked { border-color:rgba(91,157,255,.56); }
.ld-home-card.is-docked::before { content:""; position:absolute; z-index:4; background:#57a5ff; box-shadow:0 0 12px rgba(87,165,255,.72); pointer-events:none; }
.ld-home-card.is-docked[data-dock="left"]::before { left:0; top:0; bottom:0; width:3px; }
.ld-home-card.is-docked[data-dock="right"]::before { right:0; top:0; bottom:0; width:3px; }
.ld-home-card.is-docked[data-dock="top"]::before { left:0; right:0; top:0; height:3px; }
.ld-home-card.is-dock-waiting { border-color:#62a8ff; animation:ld-dock-pulse .45s ease-in-out infinite alternate; }
.ld-home-card.is-dock-waiting::after { content:"贴边固定中…"; position:absolute; right:8px; bottom:28px; z-index:5; padding:2px 7px; border-radius:999px; background:rgba(63,125,240,.28); color:#cfe3ff; font-size:9px; letter-spacing:.02em; pointer-events:none; }
@keyframes ld-dock-pulse { from { box-shadow:0 10px 24px rgba(0,0,0,.22); } to { box-shadow:0 0 0 4px rgba(91,157,255,.32), 0 14px 30px rgba(0,0,0,.32); } }
.ld-home-card-head { display:flex; align-items:center; gap:7px; padding:10px 12px 8px; flex:0 0 auto; pointer-events:none; }
.ld-home-card-dot { width:8px; height:8px; border-radius:3px; background:#5b9dff; box-shadow:0 0 10px rgba(91,157,255,.55); flex:0 0 auto; }
.ld-home-card-head strong { font-size:12px; font-weight:650; letter-spacing:.02em; color:#eaf1fd; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ld-home-card-tag { margin-left:auto; font-size:8.5px; letter-spacing:.09em; text-transform:uppercase; color:#7689a8; flex:0 0 auto; }
.ld-home-card-body { flex:1; min-height:0; overflow:hidden; padding:0 12px 12px; display:flex; flex-direction:column; gap:8px; pointer-events:none; }
.ld-home-card-body * { pointer-events:none; }
.ld-home-resize { position:absolute; right:0; bottom:0; width:24px; height:24px; padding:0; border:0; background:linear-gradient(135deg, transparent 42%, rgba(123,164,238,.45) 43%, rgba(123,164,238,.45) 51%, transparent 52%, transparent 62%, rgba(123,164,238,.65) 63%, rgba(123,164,238,.65) 72%, transparent 73%); border-radius:0 0 13px 0; cursor:nwse-resize; opacity:.45; touch-action:none; }
.ld-home-card:hover .ld-home-resize, .ld-home-card.is-resizing .ld-home-resize { opacity:1; }
.ld-home-resize:focus-visible { outline:2px solid #7db2ff; outline-offset:-3px; opacity:1; }
.ld-hp-grow { flex:1; min-width:0; }
.ld-hp-row { display:flex; align-items:center; gap:7px; }
.ld-hp-between { justify-content:space-between; }
.ld-hp-strong { font-size:11px; font-weight:600; color:#edf4ff; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ld-hp-muted { font-size:9.5px; color:#8397b7; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ld-hp-chip { display:inline-flex; align-items:center; gap:5px; padding:3px 7px; border-radius:8px; background:rgba(124,163,232,.1); border:1px solid rgba(134,169,228,.14); color:#bfcde4; font-size:9.5px; }
.ld-hp-pill { display:inline-flex; align-items:center; justify-content:center; padding:2px 6px; border-radius:999px; background:rgba(70,220,150,.13); border:1px solid rgba(70,220,150,.22); color:#57dfa3; font-size:8.5px; flex:0 0 auto; }
.ld-hp-dot { width:6px; height:6px; border-radius:50%; background:#4cd79a; box-shadow:0 0 7px rgba(76,215,154,.5); flex:0 0 auto; }
.ld-hp-launch-version { display:flex; align-items:center; gap:8px; padding:8px 9px; border-radius:10px; background:rgba(130,165,230,.08); border:1px solid rgba(130,165,230,.13); }
.ld-hp-avatar { width:24px; height:24px; border-radius:8px; background:linear-gradient(135deg,#52c9b4,#407ff1); flex:0 0 auto; }
.ld-hp-launch-account { display:flex; align-items:center; justify-content:space-between; gap:8px; padding:1px 2px; }
.ld-hp-btn { display:flex; align-items:center; justify-content:center; min-height:32px; margin-top:auto; border-radius:9px; background:linear-gradient(135deg,#3d7df0,#6b5bf5); color:#fff; font-size:11px; font-weight:650; letter-spacing:.04em; box-shadow:0 6px 16px rgba(60,118,240,.24); flex:0 0 auto; }
.ld-hp-server { display:flex; align-items:center; justify-content:space-between; gap:8px; padding:7px 9px; border-radius:10px; background:rgba(130,165,230,.065); border:1px solid rgba(130,165,230,.1); }
.ld-hp-cal { flex:1; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:4px; min-height:0; }
.ld-hp-cal-month { font-size:11px; color:#92a7c9; letter-spacing:.08em; }
.ld-hp-cal-day { font-size:62px; line-height:1; font-weight:700; letter-spacing:-.04em; color:#eff5ff; }
.ld-hp-cal-week { display:grid; grid-template-columns:repeat(7,1fr); gap:4px; width:100%; margin-top:8px; }
.ld-hp-cal-week span { height:19px; display:flex; align-items:center; justify-content:center; border-radius:5px; font-size:8.5px; color:#8194b2; background:rgba(130,165,230,.06); }
.ld-hp-cal-week span.active { background:#3f7df0; color:#fff; font-weight:700; }
.ld-hp-clock { flex:1; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:6px; min-height:0; }
.ld-hp-clock-time { font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace; font-size:34px; font-weight:700; line-height:1; letter-spacing:.02em; color:#edf4ff; }
.ld-hp-clock-date { font-size:10px; color:#8ea3c4; letter-spacing:.04em; }
.ld-hp-clock-slogan { font-size:9.5px; color:#6d82a4; }
.ld-hp-announce { font-size:11px; line-height:1.65; color:#c9d7ed; white-space:pre-wrap; display:-webkit-box; -webkit-line-clamp:4; -webkit-box-orient:vertical; overflow:hidden; }
.ld-hp-list { display:flex; flex-direction:column; gap:6px; min-height:0; overflow:hidden; }
.ld-hp-list-item { display:flex; align-items:center; gap:8px; padding:6px 8px; border-radius:9px; background:rgba(130,165,230,.06); border:1px solid rgba(130,165,230,.08); font-size:10px; color:#c6d4ea; min-width:0; }
.ld-hp-icon { width:24px; height:24px; border-radius:7px; background:rgba(96,148,240,.18); color:#95baff; display:flex; align-items:center; justify-content:center; font-size:9px; font-weight:700; flex:0 0 auto; }
.ld-home-card[data-card="recent"] .ld-hp-list { flex-direction:row; flex-wrap:wrap; align-content:flex-start; }
.ld-home-card[data-card="recent"] .ld-hp-list-item { flex:1 1 170px; }
.ld-hp-news-grid { display:grid; grid-template-columns:repeat(auto-fit, minmax(min(300px, 100%), 1fr)); gap:8px; min-height:0; align-content:start; overflow-y:auto; overscroll-behavior:contain; scrollbar-width:thin; pointer-events:auto; }
.ld-home-card-body .ld-hp-news-grid { pointer-events:auto; }
.ld-hp-news-item { display:flex; gap:8px; padding:7px; border-radius:10px; background:rgba(130,165,230,.06); border:1px solid rgba(130,165,230,.09); min-width:0; }
.ld-hp-news-thumb { width:40px; height:40px; border-radius:8px; flex:0 0 auto; background:linear-gradient(135deg,#2f7b55,#5cbb7b); }
.ld-hp-news-item:nth-child(2) .ld-hp-news-thumb { background:linear-gradient(135deg,#5b4c9a,#8a68d8); }
.ld-hp-news-item:nth-child(3) .ld-hp-news-thumb { background:linear-gradient(135deg,#8a5a32,#d59a55); }
.ld-hp-news-item:nth-child(4) .ld-hp-news-thumb { background:linear-gradient(135deg,#2e668a,#54a6d8); }
.ld-hp-news-title { font-size:10px; line-height:1.35; color:#dce8fb; display:-webkit-box; -webkit-line-clamp:2; -webkit-box-orient:vertical; overflow:hidden; }
.ld-hp-news-meta { margin-top:2px; font-size:8.5px; color:#7d91b0; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ld-hp-activity-list { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(280px,100%),1fr)); gap:8px; min-height:0; align-content:start; overflow-y:auto; overscroll-behavior:contain; scrollbar-width:thin; pointer-events:auto; }
.ld-home-card-body .ld-hp-activity-list { pointer-events:auto; }
.ld-hp-activity-item { display:flex; flex-direction:column; gap:4px; padding:8px 9px; border-radius:10px; background:rgba(130,165,230,.06); border:1px solid rgba(130,165,230,.09); min-width:0; }
.ld-hp-activity-top { display:flex; align-items:center; justify-content:space-between; gap:6px; }
.ld-hp-activity-title { font-size:10.5px; font-weight:600; color:#e8f0fd; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ld-hp-activity-badge { flex:none; padding:1px 6px; border-radius:999px; font-size:8px; border:1px solid rgba(70,220,150,.2); background:rgba(70,220,150,.14); color:#5be3a5; }
.ld-hp-activity-badge.joined { border-color:rgba(90,150,255,.22); background:rgba(90,150,255,.16); color:#9bc4ff; }
.ld-hp-activity-meta { font-size:8.8px; color:#8498b7; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
.ld-hp-activity-summary { font-size:9.5px; line-height:1.45; color:#b8c7df; display:-webkit-box; -webkit-line-clamp:2; -webkit-box-orient:vertical; overflow:hidden; }
@media (max-width:700px){ .ld-hero{padding:20px; align-items:flex-start; flex-direction:column;} .ld-hero h1{font-size:24px;} }
</style>`;

const HOME_CARDS = [
  ['launch', '启动'],
  ['servers', '服务器'],
  ['calendar', '日历'],
  ['announce', '公告'],
  ['clock', '时钟'],
  ['pinned', '固定实例'],
  ['news', 'Minecraft 新闻'],
  ['recent', '最近游玩'],
  ['activity', '社团活动'],
];

const HOME_REF_WIDTH = 1164;
const HOME_MIN_W = 117;
const HOME_MIN_H = 100;
const HOME_MAX_H = 2000;
const HOME_GAP = 16;
const HOME_DOCK_MS = 700;
const HOME_EDGE_TOLERANCE = 3;
const HOME_DOCK_LABELS = { left: '左侧', right: '右侧', top: '顶部' };
const HOME_CARD_LABELS = Object.fromEntries(HOME_CARDS);
const HOME_DEFAULT_CARDS = {
  launch: { x: 0, y: 0, w: 279, h: 320 },
  servers: { x: 295, y: 0, w: 574, h: 320 },
  calendar: { x: 885, y: 0, w: 279, h: 544 },
  announce: { x: 295, y: 336, w: 574, h: 208 },
  clock: { x: 0, y: 336, w: 279, h: 208 },
  pinned: { x: 0, y: 560, w: 279, h: 208 },
  news: { x: 295, y: 560, w: 869, h: 208 },
  recent: { x: 0, y: 784, w: 1164, h: 152 },
  activity: { x: 0, y: 952, w: 1164, h: 208 },
};

const homeHasNumber = (value) => value !== null && value !== undefined && value !== '' && Number.isFinite(Number(value));
const round4Home = (value) => Math.round(value * 10000) / 10000;

function defaultHomeCards() {
  const cards = {};
  for (const [id] of HOME_CARDS) cards[id] = { ...HOME_DEFAULT_CARDS[id], visible: true, dock: null };
  return cards;
}

function clampHomeRect(rect) {
  const w = Math.max(HOME_MIN_W, Math.min(HOME_REF_WIDTH, Math.round(Number(rect && rect.w) || HOME_MIN_W)));
  const h = Math.max(HOME_MIN_H, Math.min(HOME_MAX_H, Math.round(Number(rect && rect.h) || HOME_MIN_H)));
  const x = Math.max(0, Math.min(HOME_REF_WIDTH - w, Math.round(Number(rect && rect.x) || 0)));
  const y = Math.max(0, Math.min(5000, Math.round(Number(rect && rect.y) || 0)));
  return { x, y, w, h };
}

function alignHomeDock(rect, dock) {
  const out = { ...rect };
  if (dock === 'left') out.x = 0;
  else if (dock === 'right') out.x = Math.max(0, HOME_REF_WIDTH - out.w);
  else if (dock === 'top') out.y = 0;
  return out;
}

function homeCardsFromLayout(layout) {
  const cards = defaultHomeCards();
  const source = layout && layout.cards ? layout.cards : {};
  for (const [id] of HOME_CARDS) {
    const fallback = cards[id];
    const c = source[id];
    if (!c || typeof c !== 'object') continue;
    const visible = c.visible !== false;
    const dock = HOME_DOCK_LABELS[c.dock] ? c.dock : null;
    if (homeHasNumber(c.x) && homeHasNumber(c.w)) {
      const rect = clampHomeRect({
        x: Number(c.x) * HOME_REF_WIDTH,
        y: homeHasNumber(c.y) ? Number(c.y) : fallback.y,
        w: Number(c.w) * HOME_REF_WIDTH,
        h: homeHasNumber(c.h) ? Number(c.h) : fallback.h,
      });
      cards[id] = { ...alignHomeDock(rect, dock), visible, dock };
    } else if (homeHasNumber(c.col) && homeHasNumber(c.width) && homeHasNumber(c.row) && homeHasNumber(c.height)) {
      const cols = Math.max(1, Math.min(24, Number(layout.columns) || 12));
      const gap = Math.max(0, Math.min(48, homeHasNumber(layout.gap) ? Number(layout.gap) : HOME_GAP));
      const rowHeight = Math.max(8, Math.min(200, Number(layout.rowHeight) || 40));
      const cell = (HOME_REF_WIDTH - gap * (cols - 1)) / cols;
      const col = Math.max(1, Math.min(cols, Number(c.col) || 1));
      const span = Math.max(1, Math.min(cols - col + 1, Number(c.width) || 1));
      const row = Math.max(1, Number(c.row) || 1);
      const rows = Math.max(1, Number(c.height) || 1);
      cards[id] = {
        ...clampHomeRect({
          x: (col - 1) * (cell + gap),
          y: (row - 1) * (rowHeight + gap),
          w: span * cell + (span - 1) * gap,
          h: rows * rowHeight + (rows - 1) * gap,
        }),
        visible,
        dock: null,
      };
    } else {
      cards[id] = { ...fallback, visible, dock: null };
    }
  }
  return cards;
}

function homeLayoutFromCards(cards) {
  const out = {};
  for (const [id] of HOME_CARDS) {
    const update = cards[id] || {};
    const visible = update.visible !== false;
    const dock = HOME_DOCK_LABELS[update.dock] ? update.dock : null;
    const r = alignHomeDock(clampHomeRect(update), dock);
    let x = Math.max(0, Math.min(1, round4Home(r.x / HOME_REF_WIDTH)));
    let w = Math.max(0.1, Math.min(1, round4Home(r.w / HOME_REF_WIDTH)));
    if (x + w > 1) x = Math.max(0, round4Home(1 - w));
    if (dock === 'left') x = 0;
    else if (dock === 'right') x = Math.max(0, round4Home(1 - w));
    const card = { x, w, y: dock === 'top' ? 0 : r.y, h: r.h, visible };
    if (dock) card.dock = dock;
    out[id] = card;
  }
  return { version: 2, referenceWidth: HOME_REF_WIDTH, cards: out };
}

function homeRectsOverlap(a, b) {
  return a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
}

function homePreviewBody(id, domain, escapeHtml) {
  const now = new Date();
  const pad = (value) => String(value).padStart(2, '0');
  const weekdays = '日一二三四五六';
  const dateText = `${now.getFullYear()}年${pad(now.getMonth() + 1)}月${pad(now.getDate())}日`;
  if (id === 'launch') {
    return `
      <div class="ld-hp-launch-version">
        <span class="ld-hp-avatar"></span>
        <div class="ld-hp-grow"><div class="ld-hp-strong">Minecraft 1.21.4</div><div class="ld-hp-muted">Fabric · 生存一区</div></div>
        <span class="ld-hp-pill">就绪</span>
      </div>
      <div class="ld-hp-launch-account"><span class="ld-hp-muted">当前账户</span><span class="ld-hp-chip">Steve</span></div>
      <div class="ld-hp-btn">启动游戏</div>`;
  }
  if (id === 'servers') {
    return `
      <div class="ld-hp-server"><span class="ld-hp-row"><span class="ld-hp-dot"></span><span class="ld-hp-strong">生存一区</span></span><span class="ld-hp-muted">在线 12 / 50</span></div>
      <div class="ld-hp-server"><span class="ld-hp-row"><span class="ld-hp-dot"></span><span class="ld-hp-strong">创造二区</span></span><span class="ld-hp-muted">在线 8 / 30</span></div>
      <div class="ld-hp-server"><span class="ld-hp-row"><span class="ld-hp-dot"></span><span class="ld-hp-strong">模组服</span></span><span class="ld-hp-muted">在线 5 / 20</span></div>`;
  }
  if (id === 'calendar') {
    return `
      <div class="ld-hp-cal">
        <div class="ld-hp-cal-month">${now.getFullYear()} 年 ${now.getMonth() + 1} 月</div>
        <div class="ld-hp-cal-day">${pad(now.getDate())}</div>
        <div class="ld-hp-cal-month">星期${weekdays[now.getDay()]}</div>
        <div class="ld-hp-cal-week">${['日', '一', '二', '三', '四', '五', '六']
          .map((day, index) => `<span class="${index === now.getDay() ? 'active' : ''}">${day}</span>`)
          .join('')}</div>
      </div>`;
  }
  if (id === 'announce') {
    const raw = String((domain && domain.announcement) || '').trim();
    const text = raw || '欢迎来到 SWUSTMCL 社团域，最新公告与活动会同步显示在这里。';
    return `<div class="ld-hp-announce">${escapeHtml(text.slice(0, 160))}</div>`;
  }
  if (id === 'clock') {
    return `
      <div class="ld-hp-clock">
        <div class="ld-hp-clock-time" data-home-clock-time>${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}</div>
        <div class="ld-hp-clock-date" data-home-clock-date>${dateText} · 星期${weekdays[now.getDay()]}</div>
        <div class="ld-hp-clock-slogan">一方一世界</div>
      </div>`;
  }
  if (id === 'pinned') {
    return `
      <div class="ld-hp-list">
        <div class="ld-hp-list-item"><span class="ld-hp-icon">C</span><div class="ld-hp-grow"><div class="ld-hp-strong">Create 机械动力</div><div class="ld-hp-muted">1.20.1 · Forge</div></div><span class="ld-hp-pill">固定</span></div>
        <div class="ld-hp-list-item"><span class="ld-hp-icon">S</span><div class="ld-hp-grow"><div class="ld-hp-strong">生存一区</div><div class="ld-hp-muted">1.21.4 · Fabric</div></div><span class="ld-hp-pill">固定</span></div>
        <div class="ld-hp-list-item"><span class="ld-hp-icon">R</span><div class="ld-hp-grow"><div class="ld-hp-strong">RLCraft 冒险</div><div class="ld-hp-muted">1.12.2 · Forge</div></div><span class="ld-hp-pill">固定</span></div>
      </div>`;
  }
  if (id === 'news') {
    return `
      <div class="ld-hp-news-grid">
        <div class="ld-hp-news-item"><span class="ld-hp-news-thumb"></span><div class="ld-hp-grow"><div class="ld-hp-news-title">Minecraft 26.4 快照发布：全新探索与建造内容</div><div class="ld-hp-news-meta">Minecraft.net · 2 小时前</div></div></div>
        <div class="ld-hp-news-item"><span class="ld-hp-news-thumb"></span><div class="ld-hp-grow"><div class="ld-hp-news-title">社区投票开启：下个版本的主题生物群系</div><div class="ld-hp-news-meta">Minecraft.net · 昨天</div></div></div>
        <div class="ld-hp-news-item"><span class="ld-hp-news-thumb"></span><div class="ld-hp-grow"><div class="ld-hp-news-title">开发者日志：性能优化与渲染管线改进</div><div class="ld-hp-news-meta">Minecraft.net · 2 天前</div></div></div>
        <div class="ld-hp-news-item"><span class="ld-hp-news-thumb"></span><div class="ld-hp-grow"><div class="ld-hp-news-title">本月社区活动与建筑大赛获奖作品</div><div class="ld-hp-news-meta">Minecraft.net · 4 天前</div></div></div>
      </div>`;
  }
  if (id === 'activity') {
    return `
      <div class="ld-hp-activity-list">
        <div class="ld-hp-activity-item">
          <div class="ld-hp-activity-top"><span class="ld-hp-activity-title">周末建筑工坊：古镇街区搭建</span><span class="ld-hp-activity-badge">开放报名</span></div>
          <div class="ld-hp-activity-meta">12月20日 19:00 · 学苑广场 · 12 人报名</div>
          <div class="ld-hp-activity-summary">一起搭建冬季古镇街区，优秀作品将展示在服务器主城。</div>
        </div>
        <div class="ld-hp-activity-item">
          <div class="ld-hp-activity-top"><span class="ld-hp-activity-title">冬季生存挑战赛</span><span class="ld-hp-activity-badge joined">已报名</span></div>
          <div class="ld-hp-activity-meta">12月27日 14:00 · 长期生存服 · 28 人报名</div>
          <div class="ld-hp-activity-summary">限时生存挑战，完成指定目标即可获得活动纪念奖励。</div>
        </div>
      </div>`;
  }
  return `
    <div class="ld-hp-list">
      <div class="ld-hp-list-item"><span class="ld-hp-icon">S</span><div class="ld-hp-grow"><div class="ld-hp-strong">生存一区</div><div class="ld-hp-muted">1.21.4 · Fabric</div></div><span class="ld-hp-pill">最近</span></div>
      <div class="ld-hp-list-item"><span class="ld-hp-icon">C</span><div class="ld-hp-grow"><div class="ld-hp-strong">Create 机械动力</div><div class="ld-hp-muted">1.20.1 · Forge</div></div><span class="ld-hp-pill">最近</span></div>
      <div class="ld-hp-list-item"><span class="ld-hp-icon">R</span><div class="ld-hp-grow"><div class="ld-hp-strong">RLCraft 冒险</div><div class="ld-hp-muted">1.12.2 · Forge</div></div><span class="ld-hp-pill">最近</span></div>
      <div class="ld-hp-list-item"><span class="ld-hp-icon">M</span><div class="ld-hp-grow"><div class="ld-hp-strong">Minecraft 1.21.4</div><div class="ld-hp-muted">原版 · 最新版本</div></div><span class="ld-hp-pill">最近</span></div>
    </div>`;
}

const TYPE_LABEL = {
  modpack: '整合包',
  resourcepack: '资源包',
  shaderpack: '光影包',
  other: '其他',
};

function formatBytes(bytes) {
  const value = Number(bytes) || 0;
  if (value < 1024) return `${value} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  if (value < 1024 * 1024 * 1024) return `${(value / 1024 / 1024).toFixed(1)} MB`;
  return `${(value / 1024 / 1024 / 1024).toFixed(2)} GB`;
}

function absolute(url, origin) {
  if (!url) return '';
  if (/^https?:\/\//i.test(url)) return url;
  return origin + (url.startsWith('/') ? url : `/${url}`);
}

export async function mount(root, ctx) {
  const { api, ui, icon, escapeHtml, user } = ctx;
  const adminMode = ctx.query.tab === 'admin';
  let disposed = false;
  let homeClockTimer = null;
  let homeResizeObserver = null;

  root.innerHTML = `${STYLE}<section class="ld-page">${ui.loadingBlock('正在读取域信息…')}</section>`;

  function toast(message, type = 'success') {
    ui.toast(message, type);
  }

  function publicView(data) {
    const origin = location.origin;
    const base = (data.siteUrl || origin).replace(/\/$/, '');
    const invite = `swustmcl:domain:${encodeURIComponent(base)}`;
    const addUrl = `swustmcl://add-domain?url=${encodeURIComponent(base)}`;
    const iconUrl = data.icon ? absolute(data.icon, origin) : `${origin}/assets/brand/badge.png`;
    const servers = data.servers || [];
    const resources = data.resources || [];
    const packs = data.packs || [];
    const announcement = data.announcement?.text || '';
    root.innerHTML = `${STYLE}
      <section class="ld-page">
        <header class="ld-hero">
          <img src="${escapeHtml(iconUrl)}" alt="" />
          <div>
            <span class="ld-badge">SWUSTMCL DOMAIN</span>
            <h1>${escapeHtml(data.name || '社团域')}</h1>
            <p>${escapeHtml(data.description || '把域添加到星启启动器，直接获取官方服务器和资源。')}</p>
          </div>
        </header>

        <div class="ld-grid">
          <section class="ld-card">
            <h2>添加到启动器</h2>
            <p>在启动器侧边栏「域」卡片中添加，或复制邀请手动添加。</p>
            <div class="ld-drag" draggable="true" data-ld-drag>
              ${icon('layers')}
              <code>${escapeHtml(invite)}</code>
            </div>
            <div class="ld-actions">
              <button class="btn btn-ghost btn-sm" data-ld-copy="${escapeHtml(invite)}">${icon('copy')}复制邀请</button>
              <a class="btn btn-primary btn-sm" href="${escapeHtml(addUrl)}">${icon('external')}打开启动器</a>
            </div>
          </section>

          <section class="ld-card">
            <h2>域公告</h2>
            <p>${data.announcement?.updatedAt ? `更新于 ${escapeHtml(ctx.timeAgo(data.announcement.updatedAt))}` : '暂无公告'}</p>
            <div class="ld-announcement">${announcement ? escapeHtml(announcement) : '管理员还没有发布公告。'}</div>
          </section>
        </div>

        <section class="ld-card">
          <div class="ld-section-head"><h2>官方服务器</h2><span class="type-pill muted">${servers.length} 个</span></div>
          ${
            servers.length
              ? `<div class="ld-grid">${servers
                  .map((server) => {
                    const online = Boolean(server.online);
                    return `<article class="ld-server">
                      <div class="ld-server-top">
                        <h3>${escapeHtml(server.name)}</h3>
                        <span class="status-pill ${online ? 'online' : 'offline'}"><span class="status-dot"></span>${online ? '在线' : '未探测'}</span>
                      </div>
                      <code>${escapeHtml(server.host)}:${server.port}</code>
                      ${server.note ? `<p>${escapeHtml(server.note)}</p>` : ''}
                      ${server.pack ? `<p>整合包：${escapeHtml(server.pack.name)} · ${server.pack.policy === 'required' ? '必装' : '可选'} · v${server.pack.latestVersion}</p>` : ''}
                      <div class="ld-server-meta">
                        ${online ? `<span>${server.onlineCount || 0} / ${server.maxPlayers || '—'} 人</span>` : ''}
                        ${server.version ? `<span>${escapeHtml(server.version)}</span>` : ''}
                        ${server.lastSeenAt ? `<span>心跳 ${escapeHtml(ctx.timeAgo(server.lastSeenAt))}</span>` : ''}
                      </div>
                    </article>`;
                  })
                  .join('')}</div>`
              : '<div class="ld-empty">管理员还没有添加官方服务器。</div>'
          }
        </section>

        <section class="ld-card">
          <div class="ld-section-head"><h2>服务器整合包</h2><span class="type-pill muted">${packs.length} 个</span></div>
          ${
            packs.length
              ? packs
                  .map((pack) => {
                    const server = servers.find((item) => item.id === pack.serverId);
                    return `<div class="ld-resource">
                      <div>
                        <strong>${escapeHtml(pack.name)}${pack.policy === 'required' ? ' · 必装' : ' · 可选'}</strong>
                        <small>${escapeHtml(server ? server.name : '未绑定服务器')} · v${pack.latestVersion}${pack.totalSize ? ` · ${formatBytes(pack.totalSize)}` : ''}${pack.minJava ? ` · Java ${pack.minJava}+` : ''}</small>
                        ${pack.description ? `<small style="display:block;margin-top:2px">${escapeHtml(pack.description)}</small>` : ''}
                      </div>
                      <span class="type-pill muted">启动器安装</span>
                    </div>`;
                  })
                  .join('')
              : '<div class="ld-empty">管理员还没有发布服务器整合包。</div>'
          }
        </section>

        <section class="ld-card">
          <div class="ld-section-head"><h2>其他资源</h2><span class="type-pill muted">${resources.length} 个</span></div>
          ${
            resources.length
              ? resources
                  .map(
                    (resource) => `<div class="ld-resource">
                      <div>
                        <strong>${escapeHtml(resource.name)}</strong>
                        <small>${escapeHtml(TYPE_LABEL[resource.type] || resource.type)}${
                          resource.version ? ` · ${escapeHtml(resource.version)}` : ''
                        }${resource.size ? ` · ${formatBytes(resource.size)}` : ''}</small>
                        ${resource.description ? `<small style="display:block;margin-top:2px">${escapeHtml(resource.description)}</small>` : ''}
                      </div>
                      <a class="btn btn-ghost btn-sm" href="${escapeHtml(absolute(resource.url, origin))}" target="_blank" rel="noopener">${icon('download')}下载</a>
                    </div>`
                  )
                  .join('')
              : '<div class="ld-empty">管理员还没有发布资源。</div>'
          }
        </section>
      </section>`;

    const drag = root.querySelector('[data-ld-drag]');
    drag?.addEventListener('dragstart', (event) => {
      event.dataTransfer.effectAllowed = 'copy';
      event.dataTransfer.setData('text/plain', invite);
      event.dataTransfer.setData('text/uri-list', addUrl);
    });
    drag?.addEventListener('click', () => ui.copyText(invite, '启动器邀请已复制'));
    root.querySelectorAll('[data-ld-copy]').forEach((button) => {
      button.addEventListener('click', () => ui.copyText(button.dataset.ldCopy, '已复制'));
    });
  }

  function adminView(data) {
    if (homeClockTimer) {
      clearInterval(homeClockTimer);
      homeClockTimer = null;
    }
    if (homeResizeObserver) {
      homeResizeObserver.disconnect();
      homeResizeObserver = null;
    }
    const domain = data.domain || {};
    const servers = data.servers || [];
    const resources = data.resources || [];
    const packs = data.packs || [];
    const tokens = data.tokens || [];
    const homeLayoutConfigured = Boolean(data.homeLayoutConfigured);
    root.innerHTML = `${STYLE}
      <section class="ld-page">
        <header class="admin-page-head">
          <div><p class="eyebrow">LAUNCHER DOMAIN</p><h2>启动器域管理</h2><p>维护 SWUSTMCL 添加社团域后看到的公告、官方服务器与资源清单。</p></div>
        </header>

        <section class="panel">
          <div class="panel-head"><div><p class="eyebrow">DOMAIN</p><h3>域资料</h3></div><button class="btn btn-primary btn-sm" data-ld-save-domain>${icon('check')}保存域资料</button></div>
          <form class="ld-admin-form" data-ld-domain-form>
            <label class="field"><span>域名称</span><input name="name" maxlength="60" required value="${escapeHtml(domain.name || '')}" /></label>
            <label class="field"><span>图标地址</span><input name="icon" maxlength="500" placeholder="/assets/brand/badge.png" value="${escapeHtml(domain.icon || '')}" /></label>
            <label class="field"><span>站点地址</span><input name="siteUrl" maxlength="500" placeholder="留空则使用当前站点" value="${escapeHtml(domain.site_url || '')}" /></label>
            <label class="field"><span>认证地址</span><input name="yggdrasilUrl" maxlength="500" placeholder="/api/yggdrasil" value="${escapeHtml(domain.yggdrasil_url || '')}" /></label>
            <label class="field full"><span>CurseForge API Key（站点中转）</span>
              <input name="curseforgeApiKey" type="password" autocomplete="off" maxlength="200" placeholder="${
                domain.curseforge_configured ? '已配置，留空保持不变' : '粘贴 CurseForge API Key'
              }" />
              <small class="field-hint">${
                domain.curseforge_configured
                  ? `当前状态：${domain.curseforge_source === 'environment' ? '已通过站点环境变量配置' : '已配置'}。域内启动器搜索 CurseForge 时由本站中转，Key 不会下发。`
                  : '未配置。配置后，处于本站域的启动器可直接搜索 CurseForge，无需玩家填写 Key；也可用环境变量 CURSEFORGE_API_KEY 配置。'
              }</small>
            </label>
            <label class="field full"><span>域描述</span><input name="description" maxlength="300" value="${escapeHtml(domain.description || '')}" /></label>
            <label class="field full"><span>公告</span><textarea name="announcement" rows="5" maxlength="2000" placeholder="启动器域页面展示的公告">${escapeHtml(domain.announcement || '')}</textarea></label>
          </form>
        </section>

        <section class="panel">
          <div class="panel-head">
            <div><p class="eyebrow">HOME LAYOUT</p><h3>首页卡片布局</h3></div>
            <div class="row" style="gap:8px; flex-wrap:wrap">
              <span class="badge ${homeLayoutConfigured ? 'badge-green' : 'badge-orange'}">${homeLayoutConfigured ? '已启用统一布局' : '未启用，使用用户本地布局'}</span>
              <button class="btn btn-ghost btn-sm" data-home-reset>${icon('refresh')}恢复默认</button>
              ${homeLayoutConfigured ? `<button class="btn btn-ghost btn-sm danger-text" data-home-clear>取消统一布局</button>` : ''}
              <button class="btn btn-primary btn-sm" data-home-save>${icon('check')}保存布局</button>
            </div>
          </div>
          <p class="field-hint">自由拖动卡片调整位置，拖动右下角手柄调整大小；靠近画布或其他卡片边缘会自动吸附对齐。拖动卡片贴住左/右/上边缘停留约 0.7 秒可固定到该边缘，用下方开关控制卡片显示或隐藏；保存后域内所有玩家统一使用该布局，启动器内不再允许拖动/缩放。</p>
          <div class="ld-home-editor">
            <div class="ld-home-toolbar">
              <strong>自由画布 1164 × 自适应</strong>
              <span><span class="ld-home-legend-dot"></span>拖动卡片移动</span>
              <span><span class="ld-home-legend-corner"></span>右下角调整大小</span>
              <span><span class="ld-home-legend-dock"></span>贴边停留固定</span>
              <span>自动吸附对齐</span>
              <span class="ld-home-status" data-home-status></span>
            </div>
            <div class="ld-home-vis-row" role="group" aria-label="卡片显示开关">
              <span class="ld-home-vis-label">显示卡片</span>
              ${HOME_CARDS.map(([id, label]) => `<button type="button" class="ld-home-vis-toggle" data-home-visible="${id}" aria-pressed="true" title="显示或隐藏${label}"><span class="ld-home-vis-dot"></span>${label}</button>`).join('')}
            </div>
            <div class="ld-home-canvas-shell">
              <div class="ld-home-canvas-bar">
                <span class="ld-home-dots"><i></i><i></i><i></i></span>
                <span>启动器 · 域首页预览</span>
                <span data-home-scale>100%</span>
              </div>
              <div class="ld-home-viewport" data-home-viewport>
                <div class="ld-home-viewport-inner" data-home-viewport-inner>
                  <div class="ld-home-stage" data-home-stage></div>
                </div>
              </div>
            </div>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head"><div><p class="eyebrow">PUBLISH TOKENS</p><h3>启动器发布令牌</h3></div><button class="btn btn-primary btn-sm" data-ld-add-token>${icon('plus')}生成令牌</button></div>
          <p class="field-hint">在启动器「版本管理 → 发布到域」中填写。令牌只显示一次，可随时吊销；持有令牌的人可以发布整合包版本。</p>
          ${
            tokens.length
              ? `<div class="table-panel"><table class="data-table" data-table-key="ld-tokens">
                  <thead><tr><th>名称</th><th>前缀</th><th>有效期</th><th>最后使用</th><th>状态</th><th class="table-actions-col">操作</th></tr></thead>
                  <tbody>${tokens
                    .map(
                      (token) => `<tr>
                        <td data-label="名称"><strong>${escapeHtml(token.name)}</strong></td>
                        <td data-label="前缀"><code>${escapeHtml(token.prefix)}…</code></td>
                        <td data-label="有效期">${token.expiresAt ? escapeHtml(String(token.expiresAt).slice(0, 10)) : '永久'}</td>
                        <td data-label="最后使用">${token.lastUsedAt ? escapeHtml(String(token.lastUsedAt).slice(0, 16).replace('T', ' ')) : '—'}</td>
                        <td data-label="状态">${token.revoked ? '<span class="status-pill offline">已吊销</span>' : '<span class="status-pill online">可用</span>'}</td>
                        <td data-label="操作" class="table-actions">
                          <button class="btn btn-ghost btn-sm danger-text" data-ld-delete-token="${escapeHtml(token.id)}">${icon('trash')}吊销</button>
                        </td>
                      </tr>`
                    )
                    .join('')}</tbody>
                </table></div>`
              : '<div class="ld-empty">还没有发布令牌。生成后到启动器里填写即可发布整合包。</div>'
          }
        </section>

        <section class="panel">
          <div class="panel-head"><div><p class="eyebrow">INSTANCE PACKS</p><h3>服务器整合包</h3></div><button class="btn btn-ghost btn-sm" data-ld-refresh-packs>${icon('refresh')}刷新</button></div>
          <p class="field-hint">由管理员在启动器「版本管理 → 发布到域」上传。每个服务器最多绑定一个整合包；同一实例再次发布只会上传变化文件。</p>
          ${
            packs.length
              ? `<div class="table-panel"><table class="data-table ld-pack-table" data-table-key="ld-packs">
                  <thead><tr><th>整合包</th><th>服务器</th><th>绑定方式</th><th>最低 Java</th><th>版本</th><th>大小</th><th>更新</th><th class="table-actions-col">操作</th></tr></thead>
                  <tbody>${packs
                    .map(
                      (pack) => `<tr>
                        <td data-label="整合包"><strong>${escapeHtml(pack.name)}</strong><small class="field-hint">${escapeHtml(pack.instance?.mcVersion || '')}${pack.instance?.loader ? ' · ' + escapeHtml(pack.instance.loader) : ''}</small></td>
                        <td data-label="服务器">${escapeHtml(pack.serverName || '未绑定')}</td>
                        <td data-label="绑定方式">${pack.policy === 'required' ? '<span class="status-pill online">必装</span>' : '<span class="status-pill offline">可选</span>'}</td>
                        <td data-label="最低 Java">${pack.minJava ? 'Java ' + pack.minJava + '+' : '不设置'}</td>
                        <td data-label="版本">${pack.latestVersion ? 'v' + pack.latestVersion + (pack.visible ? '' : ' · 隐藏') : '未发布'}</td>
                        <td data-label="大小">${formatBytes(pack.totalSize || 0)}</td>
                        <td data-label="更新">${escapeHtml(String(pack.latestCreatedAt || pack.updatedAt || '').slice(0, 10))}</td>
                        <td data-label="操作" class="table-actions">
                          <span class="ld-pack-actions">
                            <button class="btn btn-ghost btn-sm" data-ld-pack-versions="${escapeHtml(pack.id)}">${icon('layers')}版本</button>
                            <button class="btn btn-ghost btn-sm" data-ld-pack-visibility="${escapeHtml(pack.id)}" data-visible="${pack.visible ? '1' : '0'}">${pack.visible ? '隐藏' : '公开'}</button>
                            <button class="btn btn-ghost btn-sm danger-text" data-ld-pack-delete="${escapeHtml(pack.id)}">${icon('trash')}删除</button>
                          </span>
                        </td>
                      </tr>`
                    )
                    .join('')}</tbody>
                </table></div>`
              : '<div class="ld-empty">还没有整合包。请到启动器发布一个已有实例。</div>'
          }
        </section>

        <section class="panel">
          <div class="panel-head"><div><p class="eyebrow">SERVERS</p><h3>官方服务器</h3><small class="field-hint">数据来自 Minecraft 服务器插件；服务器名称、地址、端口、公开状态与排序请到插件页维护，修改后这里会自动同步。</small></div></div>
          ${
            servers.length
              ? `<div class="table-panel"><table class="data-table" data-table-key="ld-servers">
                  <thead><tr><th>服务器</th><th>地址</th><th>关联统计</th><th>公开</th><th>排序</th></tr></thead>
                  <tbody>${servers
                    .map(
                      (server) => `<tr>
                        <td data-label="服务器"><strong>${escapeHtml(server.name)}</strong>${
                          server.note ? `<small class="field-hint">${escapeHtml(server.note)}</small>` : ''
                        }</td>
                        <td data-label="地址"><code>${escapeHtml(server.host)}:${server.port}</code>${(() => {
                          try {
                            const n = JSON.parse(server.alt_hosts || '[]').length;
                            return n ? `<small class="field-hint">次 IP ${n} 个</small>` : '';
                          } catch { return ''; }
                        })()}</td>
                        <td data-label="关联统计">${server.minecraft_server_id ? `<code>${escapeHtml(server.minecraft_server_id)}</code>` : '—'}</td>
                        <td data-label="公开">${server.visible ? '<span class="status-pill online">公开</span>' : '<span class="status-pill offline">隐藏</span>'}</td>
                        <td data-label="排序">${server.sort_order || 0}</td>
                      </tr>`
                    )
                    .join('')}</tbody>
                </table></div>`
              : '<div class="ld-empty">还没有官方服务器。请先到 Minecraft 服务器插件添加服务器。</div>'
          }
        </section>

        <section class="panel">
          <div class="panel-head"><div><p class="eyebrow">LEGACY RESOURCES</p><h3>其他资源（旧版外链）</h3></div><button class="btn btn-ghost btn-sm" data-ld-add-resource>${icon('plus')}添加外链</button></div>
          <p class="field-hint">这里保留旧版资源包/光影外链；新整合包请用启动器发布。</p>
          ${
            resources.length
              ? `<div class="table-panel"><table class="data-table" data-table-key="ld-resources">
                  <thead><tr><th>资源</th><th>类型</th><th>版本</th><th>大小</th><th>公开</th><th class="table-actions-col">操作</th></tr></thead>
                  <tbody>${resources
                    .map(
                      (resource) => `<tr>
                        <td data-label="资源"><strong>${escapeHtml(resource.name)}</strong><small class="field-hint">${escapeHtml(resource.url)}</small></td>
                        <td data-label="类型">${escapeHtml(TYPE_LABEL[resource.type] || resource.type)}</td>
                        <td data-label="版本">${escapeHtml(resource.version || '—')}</td>
                        <td data-label="大小">${resource.size ? formatBytes(resource.size) : '—'}</td>
                        <td data-label="公开">${resource.visible ? '<span class="status-pill online">公开</span>' : '<span class="status-pill offline">隐藏</span>'}</td>
                        <td data-label="操作" class="table-actions">
                          <button class="btn btn-ghost btn-sm" data-ld-edit-resource="${escapeHtml(resource.id)}">${icon('edit')}编辑</button>
                          <button class="btn btn-ghost btn-sm danger-text" data-ld-delete-resource="${escapeHtml(resource.id)}">${icon('trash')}删除</button>
                        </td>
                      </tr>`
                    )
                    .join('')}</tbody>
                </table></div>`
              : '<div class="ld-empty">还没有资源。</div>'
          }
        </section>
      </section>`;

    const domainForm = root.querySelector('[data-ld-domain-form]');
    root.querySelector('[data-ld-save-domain]')?.addEventListener('click', async () => {
      if (!domainForm.reportValidity()) return;
      const form = new FormData(domainForm);
      try {
        const next = await api.post('/plugins/launcher-domain/admin/domain', Object.fromEntries(form.entries()));
        toast('域资料已保存');
        adminView(next);
      } catch (error) {
        toast(error.message, 'error');
      }
    });

    root.querySelector('[data-ld-add-resource]')?.addEventListener('click', () => openResourceEditor(null));
    root.querySelectorAll('[data-ld-edit-resource]').forEach((button) => {
      button.addEventListener('click', () => {
        const resource = resources.find((item) => item.id === button.dataset.ldEditResource);
        if (resource) openResourceEditor(resource);
      });
    });
    root.querySelectorAll('[data-ld-delete-resource]').forEach((button) => {
      button.addEventListener('click', async () => {
        const confirmed = await ui.confirmDialog({
          title: '删除资源',
          message: '删除后启动器将不再显示该资源，确定继续吗？',
          confirmText: '删除',
          danger: true,
        });
        if (!confirmed) return;
        try {
          const next = await api.post('/plugins/launcher-domain/admin/resource/delete', { id: button.dataset.ldDeleteResource });
          toast('资源已删除');
          adminView(next);
        } catch (error) {
          toast(error.message, 'error');
        }
      });
    });

    const homeStage = root.querySelector('[data-home-stage]');
    const homeViewport = root.querySelector('[data-home-viewport]');
    const homeViewportInner = root.querySelector('[data-home-viewport-inner]');
    const homeStatusEl = root.querySelector('[data-home-status]');
    const homeScaleEl = root.querySelector('[data-home-scale]');
    let homeGuides = null;
    let homeDraft = homeCardsFromLayout(data.homeLayout);
    let homeDirty = false;
    let homeScale = 1;
    let homeObservedWidth = 0;
    let gesture = null;

    const syncHomeStatus = () => {
      if (!homeStatusEl) return;
      const visibleCount = HOME_CARDS.filter(([id]) => homeDraft[id] && homeDraft[id].visible !== false).length;
      homeStatusEl.dataset.dirty = homeDirty ? '1' : '0';
      const summary = `显示 ${visibleCount}/${HOME_CARDS.length}`;
      homeStatusEl.textContent = homeDirty
        ? `有未保存的修改 · ${summary}`
        : homeLayoutConfigured
          ? `已启用统一布局 · ${summary}`
          : `默认布局 · ${summary}`;
    };

    const syncHomeVisibilityButtons = () => {
      root.querySelectorAll('[data-home-visible]').forEach((button) => {
        const id = button.dataset.homeVisible;
        const visible = !homeDraft[id] || homeDraft[id].visible !== false;
        button.setAttribute('aria-pressed', visible ? 'true' : 'false');
        button.title = `${visible ? '隐藏' : '显示'}${HOME_CARD_LABELS[id] || id}`;
      });
    };

    const setCardRect = (el, rect) => {
      if (!el) return;
      el.style.left = rect.x + 'px';
      el.style.top = rect.y + 'px';
      el.style.width = rect.w + 'px';
      el.style.height = rect.h + 'px';
    };

    const setCardDockDom = (el, id, dock) => {
      if (!el) return;
      const draft = homeDraft[id] || {};
      const hidden = draft.visible === false;
      el.classList.toggle('is-hidden-preview', hidden);
      el.classList.toggle('is-docked', Boolean(dock));
      el.classList.remove('dock-left', 'dock-right', 'dock-top');
      if (dock) {
        el.classList.add(`dock-${dock}`);
        el.dataset.dock = dock;
      } else {
        el.dataset.dock = '';
      }
      const label = HOME_CARD_LABELS[id] || id;
      el.title = hidden
        ? `${label}（已隐藏）：拖动移动，右下角手柄调整大小`
        : dock
          ? `${label}（已固定${HOME_DOCK_LABELS[dock]}边缘）：拖动移动，右下角手柄调整大小`
          : `${label}：拖动移动，右下角手柄调整大小`;
      const tag = el.querySelector('.ld-home-card-tag');
      if (tag) {
        tag.textContent = dock
          ? `${hidden ? '已隐藏 · ' : ''}固定 · ${HOME_DOCK_LABELS[dock]}`
          : hidden
            ? '已隐藏'
            : id;
      }
    };

    const updateHomeStageSize = () => {
      if (!homeStage || !homeViewportInner) return;
      let maxBottom = 0;
      for (const el of homeStage.querySelectorAll('.ld-home-card')) {
        maxBottom = Math.max(maxBottom, (parseFloat(el.style.top) || 0) + (parseFloat(el.style.height) || 0));
      }
      const height = Math.max(540, maxBottom + 28);
      homeStage.style.height = height + 'px';
      homeViewportInner.style.height = Math.round(height * homeScale) + 'px';
    };

    const updateHomeScale = () => {
      if (!homeViewport || !homeStage || !homeViewportInner) return;
      const width = homeViewport.clientWidth || 0;
      if (!width) return;
      const scale = Math.min(1.15, Math.max(0.52, width / HOME_REF_WIDTH));
      homeScale = scale;
      homeStage.style.transform = `scale(${scale})`;
      homeViewportInner.style.width = Math.round(HOME_REF_WIDTH * scale) + 'px';
      if (homeScaleEl) homeScaleEl.textContent = Math.round(scale * 100) + '%';
      updateHomeStageSize();
    };

    const renderHomeCards = () => {
      if (!homeStage) return;
      homeStage.innerHTML = '';
      for (const [id, label] of HOME_CARDS) {
        const el = document.createElement('div');
        el.className = 'ld-home-card';
        el.dataset.homeCard = id;
        el.innerHTML = `<div class="ld-home-card-head"><span class="ld-home-card-dot"></span><strong>${label}</strong><span class="ld-home-card-tag">${id}</span></div><div class="ld-home-card-body">${homePreviewBody(id, domain, escapeHtml)}</div><button type="button" class="ld-home-resize" data-home-resize aria-label="调整${label}大小" title="拖动调整大小"></button>`;
        setCardRect(el, homeDraft[id]);
        setCardDockDom(el, id, homeDraft[id].dock || null);
        homeStage.append(el);
      }
      homeGuides = document.createElement('div');
      homeGuides.className = 'ld-home-guides';
      homeStage.append(homeGuides);
      updateHomeStageSize();
      syncHomeVisibilityButtons();
    };

    const drawGuides = (xGuide, yGuide) => {
      if (!homeGuides) return;
      homeGuides.innerHTML = '';
      if (Number.isFinite(xGuide)) {
        const line = document.createElement('div');
        line.className = 'ld-home-guide-v';
        line.style.left = xGuide + 'px';
        homeGuides.append(line);
      }
      if (Number.isFinite(yGuide)) {
        const line = document.createElement('div');
        line.className = 'ld-home-guide-h';
        line.style.top = yGuide + 'px';
        homeGuides.append(line);
      }
    };

    const clearGuides = () => {
      if (homeGuides) homeGuides.innerHTML = '';
    };

    const overlappingCardName = (id, rect) => {
      for (const [otherId] of HOME_CARDS) {
        if (otherId === id) continue;
        const other = homeDraft[otherId];
        if (!other || other.visible === false) continue;
        if (homeRectsOverlap(rect, other)) return HOME_CARD_LABELS[otherId] || otherId;
      }
      return null;
    };

    const findSnap = (value, targets) => {
      let best = null;
      for (const target of targets) {
        if (!Number.isFinite(target.value)) continue;
        const distance = Math.abs(value - target.value);
        if (distance <= 8 && (!best || distance < best.distance)) best = { ...target, distance };
      }
      return best;
    };

    const snappedMove = (id, start, rawX, rawY) => {
      const maxX = HOME_REF_WIDTH - start.w;
      let x = Math.max(0, Math.min(maxX, rawX));
      let y = Math.max(0, rawY);
      const xTargets = [{ value: 0, guide: 0 }, { value: maxX, guide: HOME_REF_WIDTH }];
      const yTargets = [{ value: 0, guide: 0 }];
      for (const [otherId] of HOME_CARDS) {
        if (otherId === id) continue;
        const o = homeDraft[otherId];
        xTargets.push(
          { value: o.x, guide: o.x },
          { value: o.x + o.w - start.w, guide: o.x + o.w },
          { value: o.x + o.w + HOME_GAP, guide: o.x + o.w },
          { value: o.x - start.w - HOME_GAP, guide: o.x },
          { value: o.x + (o.w - start.w) / 2, guide: o.x + o.w / 2 },
        );
        yTargets.push(
          { value: o.y, guide: o.y },
          { value: o.y + o.h - start.h, guide: o.y + o.h },
          { value: o.y + o.h + HOME_GAP, guide: o.y + o.h },
          { value: o.y - start.h - HOME_GAP, guide: o.y },
          { value: o.y + (o.h - start.h) / 2, guide: o.y + o.h / 2 },
        );
      }
      const snapX = findSnap(x, xTargets.filter((t) => t.value >= 0 && t.value <= maxX));
      if (snapX) x = snapX.value;
      const snapY = findSnap(y, yTargets.filter((t) => t.value >= 0));
      if (snapY) y = snapY.value;
      return {
        rect: {
          x: Math.round(Math.max(0, Math.min(maxX, x))),
          y: Math.round(Math.max(0, y)),
          w: start.w,
          h: start.h,
        },
        xGuide: snapX ? snapX.guide : null,
        yGuide: snapY ? snapY.guide : null,
      };
    };

    const snappedResize = (id, start, rawW, rawH) => {
      const maxW = HOME_REF_WIDTH - start.x;
      let w = Math.max(HOME_MIN_W, Math.min(maxW, rawW));
      let h = Math.max(HOME_MIN_H, Math.min(HOME_MAX_H, rawH));
      const right = start.x + w;
      const bottom = start.y + h;
      const rightTargets = [{ value: HOME_REF_WIDTH, guide: HOME_REF_WIDTH }];
      const bottomTargets = [];
      for (const [otherId] of HOME_CARDS) {
        if (otherId === id) continue;
        const o = homeDraft[otherId];
        rightTargets.push(
          { value: o.x, guide: o.x },
          { value: o.x + o.w, guide: o.x + o.w },
          { value: o.x - HOME_GAP, guide: o.x - HOME_GAP },
        );
        bottomTargets.push(
          { value: o.y, guide: o.y },
          { value: o.y + o.h, guide: o.y + o.h },
          { value: o.y - HOME_GAP, guide: o.y - HOME_GAP },
        );
      }
      const snapRight = findSnap(right, rightTargets.filter((t) => t.value >= start.x + HOME_MIN_W && t.value <= HOME_REF_WIDTH));
      if (snapRight) w = snapRight.value - start.x;
      const snapBottom = findSnap(bottom, bottomTargets.filter((t) => t.value >= start.y + HOME_MIN_H));
      if (snapBottom) h = snapBottom.value - start.y;
      return {
        rect: {
          x: start.x,
          y: start.y,
          w: Math.round(Math.max(HOME_MIN_W, Math.min(maxW, w))),
          h: Math.round(Math.max(HOME_MIN_H, Math.min(HOME_MAX_H, h))),
        },
        xGuide: snapRight ? snapRight.guide : null,
        yGuide: snapBottom ? snapBottom.guide : null,
      };
    };

    const dockEdgeFor = (rect, rawX, rawY) => {
      const edges = [];
      if (rect.x <= HOME_EDGE_TOLERANCE) edges.push({ edge: 'left', dist: rect.x, over: Math.max(0, -rawX) });
      if (rect.x + rect.w >= HOME_REF_WIDTH - HOME_EDGE_TOLERANCE) {
        edges.push({
          edge: 'right',
          dist: Math.max(0, HOME_REF_WIDTH - (rect.x + rect.w)),
          over: Math.max(0, rawX + rect.w - HOME_REF_WIDTH),
        });
      }
      if (rect.y <= HOME_EDGE_TOLERANCE) edges.push({ edge: 'top', dist: rect.y, over: Math.max(0, -rawY) });
      edges.sort((a, b) => a.dist - b.dist || b.over - a.over);
      return edges[0] ? edges[0].edge : null;
    };

    if (homeStage) {
      const scheduleDock = (g, edge) => {
        if (g.mode !== 'move') return;
        const activeEdge = edge && !g.invalid ? edge : null;
        if (g.dock && g.dock !== activeEdge) {
          g.dock = null;
          setCardDockDom(g.cardEl, g.id, null);
        }
        if (!activeEdge) {
          if (g.dockTimer) {
            clearTimeout(g.dockTimer);
            g.dockTimer = null;
          }
          g.waitEdge = null;
          g.cardEl.classList.remove('is-dock-waiting');
          return;
        }
        if (g.dock) {
          if (g.dockTimer) {
            clearTimeout(g.dockTimer);
            g.dockTimer = null;
          }
          g.waitEdge = activeEdge;
          g.cardEl.classList.remove('is-dock-waiting');
          setCardDockDom(g.cardEl, g.id, g.dock);
          return;
        }
        if (g.waitEdge !== activeEdge) {
          if (g.dockTimer) clearTimeout(g.dockTimer);
          g.waitEdge = activeEdge;
          g.cardEl.classList.add('is-dock-waiting');
          g.dockTimer = setTimeout(() => {
            if (!g.dockTimer || gesture !== g || g.mode !== 'move' || g.waitEdge !== activeEdge || g.invalid) return;
            g.dockTimer = null;
            g.dock = activeEdge;
            g.cardEl.classList.remove('is-dock-waiting');
            setCardDockDom(g.cardEl, g.id, activeEdge);
          }, HOME_DOCK_MS);
        }
      };

      homeStage.addEventListener('pointerdown', (event) => {
        if (gesture) return;
        if (event.pointerType === 'mouse' && event.button !== 0) return;
        const cardEl = event.target.closest('.ld-home-card');
        if (!cardEl || !homeStage.contains(cardEl)) return;
        const id = cardEl.dataset.homeCard;
        if (!HOME_DEFAULT_CARDS[id]) return;
        const draft = homeDraft[id];
        const startRect = { x: draft.x, y: draft.y, w: draft.w, h: draft.h };
        gesture = {
          id,
          cardEl,
          mode: event.target.closest('.ld-home-resize') ? 'resize' : 'move',
          pointerId: event.pointerId,
          startX: event.clientX,
          startY: event.clientY,
          startRect,
          startDock: draft.dock || null,
          dock: draft.dock || null,
          waitEdge: null,
          dockTimer: null,
          current: { ...startRect },
          invalid: false,
          invalidLabel: null,
        };
        cardEl.classList.add(gesture.mode === 'resize' ? 'is-resizing' : 'is-dragging');
        try {
          cardEl.setPointerCapture(event.pointerId);
        } catch {}
        event.preventDefault();
      });

      homeStage.addEventListener('pointermove', (event) => {
        if (!gesture || event.pointerId !== gesture.pointerId) return;
        const scale = homeScale || 1;
        const dx = (event.clientX - gesture.startX) / scale;
        const dy = (event.clientY - gesture.startY) / scale;
        const rawX = gesture.startRect.x + dx;
        const rawY = gesture.startRect.y + dy;
        const result =
          gesture.mode === 'resize'
            ? snappedResize(gesture.id, gesture.startRect, gesture.startRect.w + dx, gesture.startRect.h + dy)
            : snappedMove(gesture.id, gesture.startRect, rawX, rawY);
        gesture.current = result.rect;
        const conflict = overlappingCardName(gesture.id, result.rect);
        const selfHidden = homeDraft[gesture.id] && homeDraft[gesture.id].visible === false;
        gesture.invalid = !selfHidden && Boolean(conflict);
        gesture.invalidLabel = conflict;
        setCardRect(gesture.cardEl, result.rect);
        gesture.cardEl.classList.toggle('is-invalid', gesture.invalid);
        drawGuides(result.xGuide, result.yGuide);
        if (gesture.mode === 'move') scheduleDock(gesture, dockEdgeFor(result.rect, rawX, rawY));
        updateHomeStageSize();
        event.preventDefault();
      });

      const finishGesture = (event) => {
        if (!gesture || (event && event.pointerId !== gesture.pointerId)) return;
        const active = gesture;
        gesture = null;
        if (active.dockTimer) {
          clearTimeout(active.dockTimer);
          active.dockTimer = null;
        }
        try {
          if (active.cardEl.hasPointerCapture(active.pointerId)) active.cardEl.releasePointerCapture(active.pointerId);
        } catch {}
        active.cardEl.classList.remove('is-dragging', 'is-resizing', 'is-invalid', 'is-dock-waiting');
        clearGuides();
        if (active.invalid) {
          setCardRect(active.cardEl, active.startRect);
          setCardDockDom(active.cardEl, active.id, homeDraft[active.id].dock || null);
          updateHomeStageSize();
          toast(`卡片不能与「${active.invalidLabel || '其他卡片'}」重叠，已恢复原位置`, 'error');
          return;
        }
        const moved =
          active.current.x !== active.startRect.x ||
          active.current.y !== active.startRect.y ||
          active.current.w !== active.startRect.w ||
          active.current.h !== active.startRect.h;
        const dockChanged = active.mode === 'move' && (active.dock || null) !== (active.startDock || null);
        if (!moved && !dockChanged) {
          setCardRect(active.cardEl, active.startRect);
          setCardDockDom(active.cardEl, active.id, homeDraft[active.id].dock || null);
          return;
        }
        const next = { ...homeDraft[active.id], ...active.current };
        next.dock =
          active.mode === 'resize'
            ? active.startDock === 'right'
              ? null
              : active.startDock || null
            : active.dock || null;
        if (next.dock === 'left') next.x = 0;
        else if (next.dock === 'right') next.x = Math.max(0, HOME_REF_WIDTH - next.w);
        else if (next.dock === 'top') next.y = 0;
        homeDraft[active.id] = next;
        setCardRect(active.cardEl, next);
        setCardDockDom(active.cardEl, active.id, next.dock);
        homeDirty = true;
        syncHomeStatus();
      };

      homeStage.addEventListener('pointerup', finishGesture);
      homeStage.addEventListener('pointercancel', finishGesture);
      homeStage.addEventListener('lostpointercapture', finishGesture);
    }

    renderHomeCards();
    syncHomeStatus();
    updateHomeScale();

    homeClockTimer = setInterval(() => {
      if (disposed || !root.isConnected) {
        clearInterval(homeClockTimer);
        homeClockTimer = null;
        return;
      }
      const now = new Date();
      const pad = (value) => String(value).padStart(2, '0');
      const timeEl = root.querySelector('[data-home-clock-time]');
      if (timeEl) timeEl.textContent = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`;
      const dateEl = root.querySelector('[data-home-clock-date]');
      if (dateEl) {
        dateEl.textContent = `${now.getFullYear()}年${pad(now.getMonth() + 1)}月${pad(now.getDate())}日 · 星期${'日一二三四五六'[now.getDay()]}`;
      }
    }, 1000);

    if (typeof ResizeObserver !== 'undefined' && homeViewport) {
      homeObservedWidth = homeViewport.clientWidth;
      homeResizeObserver = new ResizeObserver(() => {
        const width = homeViewport.clientWidth;
        if (!width || width === homeObservedWidth) return;
        homeObservedWidth = width;
        updateHomeScale();
      });
      homeResizeObserver.observe(homeViewport);
    }

    root.querySelectorAll('[data-home-visible]').forEach((button) => {
      button.addEventListener('click', () => {
        if (gesture) return;
        const id = button.dataset.homeVisible;
        const card = homeDraft[id];
        if (!card) return;
        const el = homeStage ? homeStage.querySelector(`.ld-home-card[data-home-card="${id}"]`) : null;
        if (card.visible !== false) {
          card.visible = false;
          if (el) setCardDockDom(el, id, card.dock || null);
          homeDirty = true;
        } else {
          const conflict = overlappingCardName(id, card);
          if (conflict) {
            toast(`「${HOME_CARD_LABELS[id] || id}」与「${conflict}」重叠，请先移开卡片再显示`, 'error');
            return;
          }
          card.visible = true;
          if (el) setCardDockDom(el, id, card.dock || null);
          homeDirty = true;
        }
        syncHomeVisibilityButtons();
        syncHomeStatus();
      });
    });

    root.querySelector('[data-home-reset]')?.addEventListener('click', () => {
      if (gesture) return;
      homeDraft = defaultHomeCards();
      homeDirty = true;
      renderHomeCards();
      syncHomeStatus();
      updateHomeScale();
    });

    root.querySelector('[data-home-save]')?.addEventListener('click', async () => {
      if (gesture) return;
      try {
        const next = await api.post('/plugins/launcher-domain/admin/home-layout', {
          homeLayout: homeLayoutFromCards(homeDraft),
        });
        toast('首页卡片布局已保存');
        adminView(next);
      } catch (error) {
        toast(error.message, 'error');
      }
    });

    root.querySelector('[data-home-clear]')?.addEventListener('click', async () => {
      if (!homeLayoutConfigured) {
        adminView(data);
        return;
      }
      const confirmed = await ui.confirmDialog({
        title: '取消统一布局',
        message: '取消后，玩家将恢复各自启动器里的本地卡片布局。确定继续吗？',
        confirmText: '取消统一布局',
        danger: true,
      });
      if (!confirmed) return;
      try {
        const next = await api.post('/plugins/launcher-domain/admin/home-layout', { clear: true });
        toast('已取消统一布局');
        adminView(next);
      } catch (error) {
        toast(error.message, 'error');
      }
    });

    async function reloadAdmin() {
      try {
        adminView(await api.get('/plugins/launcher-domain/admin/overview'));
      } catch (error) {
        toast(error.message, 'error');
      }
    }

    root.querySelector('[data-ld-refresh-packs]')?.addEventListener('click', () => reloadAdmin());

    root.querySelector('[data-ld-add-token]')?.addEventListener('click', () => {
      const content = document.createElement('div');
      content.innerHTML = `
        <form class="form-stack">
          <label class="field"><span>令牌名称</span><input name="name" maxlength="40" value="启动器发布令牌" required /></label>
          <label class="field"><span>有效期</span>
            <select name="expiresInDays">
              <option value="30">30 天</option>
              <option value="90" selected>90 天</option>
              <option value="365">1 年</option>
              <option value="0">永久</option>
            </select>
          </label>
          <p class="field-hint">生成后只显示一次，请立即复制到启动器。</p>
        </form>`;
      ui.openModal({
        title: '生成发布令牌',
        content,
        size: 'sm',
        actions: [
          { label: '取消', className: 'btn-ghost' },
          {
            label: '生成',
            className: 'btn-primary',
            onClick: async ({ close, button }) => {
              const form = content.querySelector('form');
              if (!form.reportValidity()) return false;
              ui.setButtonLoading(button, true, '生成中…');
              try {
                const result = await api.post('/plugins/launcher-domain/admin/pack/token', {
                  name: form.elements.name.value.trim(),
                  expiresInDays: Number(form.elements.expiresInDays.value),
                });
                ui.setButtonLoading(button, false);
                close();
                reloadAdmin();
                const tokenContent = document.createElement('div');
                tokenContent.innerHTML = `
                  <p class="field-hint">把下面的令牌填写到启动器「版本管理 → 发布到域」中。关闭后无法再次查看。</p>
                  <div class="device-code-box" style="margin-top:10px"><code style="word-break:break-all">${escapeHtml(result.token)}</code></div>`;
                ui.openModal({
                  title: '发布令牌已生成',
                  content: tokenContent,
                  actions: [
                    { label: '关闭', className: 'btn-ghost' },
                    { label: '复制令牌', className: 'btn-primary', onClick: () => ui.copyText(result.token, '发布令牌已复制') },
                  ],
                });
              } catch (error) {
                ui.setButtonLoading(button, false);
                toast(error.message, 'error');
                return false;
              }
              return true;
            },
          },
        ],
      });
    });

    root.querySelectorAll('[data-ld-delete-token]').forEach((button) => {
      button.addEventListener('click', async () => {
        const confirmed = await ui.confirmDialog({
          title: '吊销发布令牌',
          message: '吊销后使用该令牌的启动器将无法继续发布，确定继续吗？',
          confirmText: '吊销',
          danger: true,
        });
        if (!confirmed) return;
        try {
          await api.post('/plugins/launcher-domain/admin/pack/token/delete', { id: button.dataset.ldDeleteToken });
          toast('发布令牌已吊销');
          reloadAdmin();
        } catch (error) {
          toast(error.message, 'error');
        }
      });
    });

    root.querySelectorAll('[data-ld-pack-versions]').forEach((button) => {
      button.addEventListener('click', async () => {
        const pack = packs.find((item) => item.id === button.dataset.ldPackVersions);
        if (!pack) return;
        try {
          const data = await api.get(`/plugins/launcher-domain/admin/pack/versions?id=${encodeURIComponent(pack.id)}`);
          const versions = data.versions || [];
          const content = document.createElement('div');
          content.innerHTML = versions.length
            ? `<div class="table-panel"><table class="data-table" data-table-key="ld-pack-versions">
                <thead><tr><th>版本</th><th>文件</th><th>大小</th><th>说明</th><th>发布时间</th><th class="table-actions-col">操作</th></tr></thead>
                <tbody>${versions
                  .map(
                    (version) => `<tr>
                      <td data-label="版本"><strong>v${version.version_no}</strong>${version.version_no === pack.latestVersion ? ' <span class="status-pill online">当前</span>' : ''}</td>
                      <td data-label="文件">${version.file_count}</td>
                      <td data-label="大小">${formatBytes(version.total_size)}</td>
                      <td data-label="说明">${escapeHtml(version.notes || '—')}</td>
                      <td data-label="发布时间">${escapeHtml(String(version.created_at || '').slice(0, 16).replace('T', ' '))}</td>
                      <td data-label="操作" class="table-actions">
                        ${version.version_no === pack.latestVersion ? '' : `<button class="btn btn-ghost btn-sm" data-ld-rollback-version="${version.version_no}">回滚到此版本</button>`}
                      </td>
                    </tr>`
                  )
                  .join('')}</tbody>
              </table></div>`
            : '<div class="ld-empty">还没有发布版本。</div>';
          const modal = ui.openModal({
            title: `版本历史 · ${pack.name}`,
            content,
            size: 'lg',
            actions: [{ label: '关闭', className: 'btn-ghost' }],
          });
          content.querySelectorAll('[data-ld-rollback-version]').forEach((rollbackButton) => {
            rollbackButton.addEventListener('click', async () => {
              const version = Number(rollbackButton.dataset.ldRollbackVersion);
              const confirmed = await ui.confirmDialog({
                title: '回滚整合包',
                message: `将最新版本切换到 v${version}？玩家下次进服会更新到该版本。`,
                confirmText: '回滚',
              });
              if (!confirmed) return;
              try {
                await api.post('/plugins/launcher-domain/admin/pack/update', {
                  id: pack.id,
                  action: 'rollback',
                  version,
                });
                toast(`已回滚到 v${version}`);
                if (modal && modal.close) modal.close();
                reloadAdmin();
              } catch (error) {
                toast(error.message, 'error');
              }
            });
          });
        } catch (error) {
          toast(error.message, 'error');
        }
      });
    });

    root.querySelectorAll('[data-ld-pack-visibility]').forEach((button) => {
      button.addEventListener('click', async () => {
        const visible = button.dataset.visible === '1';
        try {
          await api.post('/plugins/launcher-domain/admin/pack/update', {
            id: button.dataset.ldPackVisibility,
            action: 'visibility',
            visible: !visible,
          });
          toast(visible ? '已隐藏整合包' : '已公开整合包');
          reloadAdmin();
        } catch (error) {
          toast(error.message, 'error');
        }
      });
    });

    root.querySelectorAll('[data-ld-pack-delete]').forEach((button) => {
      button.addEventListener('click', async () => {
        const confirmed = await ui.confirmDialog({
          title: '删除整合包',
          message: '删除后该服务器不再提供整合包，玩家无法再安装或更新。确定继续吗？',
          confirmText: '删除',
          danger: true,
        });
        if (!confirmed) return;
        try {
          await api.post('/plugins/launcher-domain/admin/pack/update', {
            id: button.dataset.ldPackDelete,
            action: 'delete',
          });
          toast('整合包已删除');
          reloadAdmin();
        } catch (error) {
          toast(error.message, 'error');
        }
      });
    });

    function openResourceEditor(resource) {
      const content = document.createElement('div');
      content.innerHTML = `
        <form class="form-stack">
          <input type="hidden" name="id" value="${escapeHtml(resource?.id || '')}" />
          <label class="field"><span>名称</span><input name="name" maxlength="80" required value="${escapeHtml(resource?.name || '')}" /></label>
          <div class="form-grid two">
            <label class="field"><span>类型</span><select name="type">${Object.entries(TYPE_LABEL)
              .map(
                ([value, label]) =>
                  `<option value="${value}" ${(resource?.type || 'other') === value ? 'selected' : ''}>${label}</option>`
              )
              .join('')}</select></label>
            <label class="field"><span>版本</span><input name="version" maxlength="40" value="${escapeHtml(resource?.version || '')}" /></label>
          </div>
          <label class="field"><span>下载地址</span><input name="url" maxlength="1000" required placeholder="https://... 或 /path" value="${escapeHtml(resource?.url || '')}" /></label>
          <div class="form-grid two">
            <label class="field"><span>SHA-256</span><input name="sha256" maxlength="64" placeholder="可选" value="${escapeHtml(resource?.sha256 || '')}" /></label>
            <label class="field"><span>大小（字节）</span><input name="size" type="number" min="0" value="${resource?.size || 0}" /></label>
          </div>
          <div class="form-grid two">
            <label class="field"><span>图标地址</span><input name="icon" maxlength="500" value="${escapeHtml(resource?.icon || '')}" /></label>
            <label class="field"><span>排序</span><input name="sortOrder" type="number" min="0" max="9999" value="${resource?.sort_order || 0}" /></label>
          </div>
          <label class="field"><span>描述</span><textarea name="description" rows="3" maxlength="500">${escapeHtml(resource?.description || '')}</textarea></label>
          <label class="switch-field"><span><strong>公开显示</strong><small>关闭后不进入启动器清单</small></span><input type="checkbox" name="visible" ${resource?.visible !== false ? 'checked' : ''} /></label>
        </form>`;
      ui.openModal({
        title: resource ? '编辑资源' : '添加资源',
        content,
        size: 'md',
        actions: [
          { label: '取消', className: 'btn-ghost' },
          {
            label: '保存',
            className: 'btn-primary',
            onClick: async ({ close, button }) => {
              const form = content.querySelector('form');
              if (!form.reportValidity()) return false;
              const body = Object.fromEntries(new FormData(form).entries());
              body.size = Number(body.size);
              body.sortOrder = Number(body.sortOrder);
              body.visible = form.elements.visible.checked;
              ui.setButtonLoading(button, true, '保存中…');
              try {
                const next = await api.post('/plugins/launcher-domain/admin/resource', body);
                ui.setButtonLoading(button, false);
                toast('资源已保存');
                close();
                adminView(next);
              } catch (error) {
                ui.setButtonLoading(button, false);
                toast(error.message, 'error');
                return false;
              }
              return true;
            },
          },
        ],
      });
    }
  }

  async function load() {
    try {
      if (adminMode) {
        if (!user?.isAdmin) {
          root.innerHTML = `${STYLE}<div class="empty-state"><h3>需要管理员权限</h3><p>只有管理员可以维护启动器域。</p></div>`;
          return;
        }
        const data = await api.get('/plugins/launcher-domain/admin/overview');
        if (!disposed) adminView(data);
      } else {
        const data = await api.get('/plugins/launcher-domain/manifest');
        if (!disposed) publicView(data);
      }
    } catch (error) {
      if (!disposed) {
        root.innerHTML = `${STYLE}<div class="empty-state"><span class="empty-icon">${icon('layers')}</span><h3>域信息读取失败</h3><p>${escapeHtml(
          error.message
        )}</p></div>`;
      }
    }
  }

  await load();
  return () => {
    disposed = true;
    if (homeClockTimer) {
      clearInterval(homeClockTimer);
      homeClockTimer = null;
    }
    if (homeResizeObserver) {
      homeResizeObserver.disconnect();
      homeResizeObserver = null;
    }
  };
}
