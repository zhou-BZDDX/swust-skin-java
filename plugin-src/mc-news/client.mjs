const BASE = '/plugins/mc-news';

const SOURCE_TYPES = [
  ['mcnet', 'minecraft.net 文章列表'],
  ['zendesk', 'Zendesk 帮助中心'],
];
const SOURCE_TYPE_LABELS = Object.fromEntries(SOURCE_TYPES);
const PUSH_STATES = {
  '': ['待推送', 'is-pending'],
  pushed: ['已推送', 'is-pushed'],
  failed: ['推送失败', 'is-failed'],
  skipped: ['未推送', 'is-skipped'],
  deduped: ['重复', 'is-deduped'],
  ignored: ['已忽略', 'is-skipped'],
  crawlOnly: ['仅爬取', 'is-skipped'],
};
const MODE_LABELS = {
  poll: '定时轮询',
  manual: '手动轮询',
  push: '手动推送',
  test: '测试',
};

const KEYWORD_ACTION_OPTIONS = [
  ['include', '收录'],
  ['exclude', '排除'],
];
const KEYWORD_SCOPE_OPTIONS = [
  ['any', '标题或摘要'],
  ['title', '标题'],
  ['summary', '摘要'],
  ['url', '链接'],
];
const KEYWORD_MODE_OPTIONS = [
  ['contain', '包含这几个字'],
  ['wildcard', '通配符匹配'],
  ['regex', '正则表达式'],
];
const SCOPE_LABELS = { any: '标题或摘要', title: '标题', summary: '摘要', url: '链接' };
const SCOPE_TOKENS = { any: 'any', all: 'any', title: 'title', summary: 'summary', desc: 'summary', url: 'url', link: 'url' };
const MODE_TOKENS = { text: 'contain', word: 'contain', literal: 'contain', re: 'regex', regex: 'regex', regexp: 'regex', glob: 'wildcard', wildcard: 'wildcard' };
const SCOPE_PREFIX = { any: '', title: 'title:', summary: 'summary:', url: 'url:' };
const MODE_LABELS_INTERNAL = { contain: '包含这几个字', wildcard: '通配符匹配', regex: '正则表达式' };
const SLASH_FLAG_CHARS = 'imsu';
const MAX_KEYWORD_RULES = 40;
const MAX_KEYWORD_PATTERN_LENGTH = 300;

function emptyKeywordDraft() {
  return { action: 'include', scope: 'any', mode: 'contain', pattern: '', flags: '', category: '', autoPush: true };
}

function parseKeywordDraft(raw) {
  const draft = emptyKeywordDraft();
  let text = String(raw ?? '').trim();
  if (text.startsWith('!') || text.startsWith('！')) {
    draft.action = 'exclude';
    text = text.slice(1).trim();
  }
  while (true) {
    const colon = text.indexOf(':');
    if (colon <= 0) break;
    const token = text.slice(0, colon).trim().toLowerCase();
    if (['nopush', 'crawlonly', 'crawl'].includes(token)) {
      draft.autoPush = false;
      text = text.slice(colon + 1).trim();
      continue;
    }
    if (token === 'cat' || token === 'category') {
      const end = text.indexOf(':', colon + 1);
      if (end < 0) break;
      const value = text.slice(colon + 1, end).trim();
      if (value) draft.category = value;
      text = text.slice(end + 1).trim();
      continue;
    }
    const scope = SCOPE_TOKENS[token];
    const mode = MODE_TOKENS[token];
    if (!scope && !mode) break;
    if (scope) draft.scope = scope;
    else if (mode) draft.mode = mode;
    text = text.slice(colon + 1).trim();
  }
  if (draft.mode === 'contain' && text.length >= 3 && text.startsWith('/')) {
    const end = text.lastIndexOf('/');
    const flagText = text.slice(end + 1).trim();
    if (end > 0 && [...flagText].every((char) => SLASH_FLAG_CHARS.includes(char))) {
      draft.mode = 'regex';
      draft.pattern = text.slice(1, end);
      draft.flags = flagText;
      return draft;
    }
  }
  draft.pattern = text;
  return draft;
}

function serializeKeywordDraft(draft) {
  const pattern = String(draft.pattern ?? '').trim();
  if (!pattern) return '';
  const bang = draft.action === 'exclude' ? '!' : '';
  const category = String(draft.category ?? '').trim();
  const crawlOnly = draft.action === 'include' && draft.autoPush === false ? 'nopush:' : '';
  const categoryPrefix = draft.action === 'include' && category ? `cat:${category}:` : '';
  const scope = SCOPE_PREFIX[draft.scope] ?? '';
  if (draft.mode === 'regex') {
    const flags = String(draft.flags ?? '').trim();
    return `${bang}${crawlOnly}${categoryPrefix}${scope}${flags ? `/${pattern}/${flags}` : `re:${pattern}`}`;
  }
  if (draft.mode === 'wildcard') return `${bang}${crawlOnly}${categoryPrefix}${scope}glob:${pattern}`;
  return `${bang}${crawlOnly}${categoryPrefix}${scope}${pattern}`;
}

function describeKeywordDraft(draft) {
  const where = `${SCOPE_LABELS[draft.scope] ?? SCOPE_LABELS.any}里`;
  const pattern = String(draft.pattern ?? '').trim();
  let text;
  if (!pattern) {
    text = draft.action === 'exclude' ? '填好内容后，命中的新闻会被丢弃' : '填好内容后，命中的新闻会被收录';
  }
  else {
    const tail = draft.action === 'exclude' ? '就丢弃' : '就收录';
    if (draft.mode === 'contain') text = `${where}出现「${pattern}」${tail}`;
    else if (draft.mode === 'wildcard') text = `${where}符合「${pattern}」${tail}（* 代表任意内容，? 代表一个字）`;
    else {
      const flags = String(draft.flags ?? '').trim();
      text = `${where}符合正则 /${pattern}/${flags} ${tail}`;
    }
  }
  if (draft.action === 'include') {
    const category = String(draft.category ?? '').trim();
    if (category) text += `，归类为「${category}」`;
    if (draft.autoPush === false) text += '，仅爬取不自动推送';
  }
  return text;
}

function checkKeywordDraft(draft) {
  const pattern = String(draft.pattern ?? '').trim();
  const pass = { ok: true, error: '', warning: '' };
  const warn = (message) => ({ ok: true, error: '', warning: message });
  const fail = (message) => ({ ok: false, error: message, warning: '' });
  const category = String(draft.category ?? '').trim();
  if (draft.action === 'include' && category) {
    if (category.length > 20) return fail('分类名称最多 20 个字符');
    if (category.includes(':') || /[\r\n]/.test(category)) return fail('分类名称不能包含冒号或换行');
  }
  if (!pattern) return pass;
  if (/[\r\n]/.test(draft.pattern)) return fail('一格只能填一行内容');
  if (pattern.length > MAX_KEYWORD_PATTERN_LENGTH) return fail(`内容太长（上限 ${MAX_KEYWORD_PATTERN_LENGTH} 个字符）`);
  if (draft.mode === 'regex') {
    const flags = String(draft.flags ?? '').trim();
    const badFlag = [...flags].find((char) => !SLASH_FLAG_CHARS.includes(char));
    if (badFlag) return fail(`标志只能填 i、m、s、u（当前有「${badFlag}」），不确定就留空`);
    try {
      // eslint-disable-next-line no-new
      new RegExp(pattern, flags);
    } catch (error) {
      return fail(`正则写法有误：${String(error?.message || '').replace(/^Invalid regular expression:\s*/i, '')}`);
    }
    return pass;
  }
  if (draft.mode === 'wildcard' && !pattern.includes('*') && !pattern.includes('?')) {
    return warn('没有写 * 或 ?，效果和「包含这几个字」一样');
  }
  const colon = pattern.indexOf(':');
  if (colon > 0) {
    const token = pattern.slice(0, colon).trim().toLowerCase();
    const mode = MODE_TOKENS[token];
    if (mode) return warn(`内容以「${token}:」开头，会被当成匹配方式（相当于选了「${MODE_LABELS_INTERNAL[mode]}」），并不是要匹配的文字`);
    const scope = SCOPE_TOKENS[token];
    if (scope) return warn(`内容以「${token}:」开头，会被当成匹配范围（相当于选了「${SCOPE_LABELS[scope]}」），并不是要匹配的文字`);
  }
  if (draft.scope === 'any' && (pattern.startsWith('!') || pattern.startsWith('！'))) {
    return warn('内容以「!」开头，会被当成「排除」标记；想收录这种内容请改选「标题」「摘要」或「链接」范围');
  }
  return pass;
}

const KEYWORD_PRESETS = [
  { label: '快照', description: '标题或摘要里出现 Snapshot 就收录', draft: { action: 'include', scope: 'any', mode: 'contain', pattern: 'Snapshot', flags: '' } },
  { label: '版本发布', description: '标题或摘要里出现 Release 就收录', draft: { action: 'include', scope: 'any', mode: 'contain', pattern: 'Release', flags: '' } },
  { label: '版本号（正则）', description: '用正则匹配 Version 加版本号的写法', draft: { action: 'include', scope: 'any', mode: 'regex', pattern: 'Version\\s+\\d+(\\.\\d+)*', flags: '' } },
  { label: '不要基岩版', description: '标题或摘要里出现 Bedrock 就丢弃', draft: { action: 'exclude', scope: 'any', mode: 'contain', pattern: 'Bedrock', flags: '' } },
  { label: '不要市场内容', description: '标题或摘要里出现 Marketplace 就丢弃', draft: { action: 'exclude', scope: 'any', mode: 'contain', pattern: 'Marketplace', flags: '' } },
];

const STYLE = `
.mcnews { --mcnews-line: var(--line); }
.mcnews-poll-toggle { white-space: nowrap; padding: 7px 12px; border: 1px solid var(--line); border-radius: 999px; background: var(--paper); }
.mcnews-poll-toggle input { accent-color: var(--navy); }
.mcnews-tabs { display: inline-flex; flex-wrap: wrap; gap: 6px; padding: 4px; border-radius: 999px; background: var(--paper); border: 1px solid var(--line); margin-bottom: 20px; }
.mcnews-tab { border: 0; background: transparent; padding: 8px 16px; border-radius: 999px; font-size: 12.5px; color: var(--muted); cursor: pointer; transition: background .18s var(--ease), color .18s var(--ease); }
.mcnews-tab:hover { color: var(--navy); }
.mcnews-tab.is-active { background: var(--navy); color: #fff; }
.mcnews-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 18px; }
.mcnews-toolbar-left, .mcnews-toolbar-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mcnews-toolbar .select-box select { min-width: 150px; }
.mcnews-toolbar .select-box .custom-select-panel { left: 0; right: auto; transform-origin: top left; max-width: min(340px, calc(100vw - 40px)); }
.mcnews-toolbar .select-box .custom-select.is-up .custom-select-panel { transform-origin: bottom left; }
.mcnews-toolbar .search-box { min-width: 220px; }
.mcnews-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 14px; }
.mcnews-card { display: flex; flex-direction: column; overflow: hidden; border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.88); cursor: pointer; transition: transform .18s var(--ease), box-shadow .18s var(--ease), border-color .18s var(--ease); }
.mcnews-card:focus-visible { outline: 2px solid var(--navy); outline-offset: 3px; }
.mcnews-card:hover { transform: translateY(-2px); box-shadow: var(--shadow-sm); border-color: var(--line-strong); }
.mcnews-card-body { display: flex; flex-direction: column; gap: 8px; padding: 18px 20px 16px; flex: 1; }
.mcnews-meta { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 10.5px; color: var(--muted); letter-spacing: .03em; }
.mcnews-chip { padding: 1px 8px; border-radius: 999px; border: 1px solid rgba(44,76,102,.14); background: rgba(220,232,243,.55); color: var(--navy); font-size: 9.5px; white-space: nowrap; }
.mcnews-chip.is-category { background: rgba(110,200,150,.14); border-color: rgba(70,160,110,.22); color: #1f6b45; }
.mcnews-chip.is-crawl { background: rgba(240,205,120,.18); border-color: rgba(200,150,40,.28); color: #7a5a14; }
.mcnews-card h3 { margin: 0; font-family: var(--font-display); font-size: 16px; line-height: 1.5; color: var(--navy); overflow-wrap: anywhere; }
.mcnews-card p { margin: 0; font-size: 12.5px; line-height: 1.75; color: var(--muted); display: -webkit-box; -webkit-line-clamp: 4; -webkit-box-orient: vertical; overflow: hidden; white-space: pre-wrap; }
.mcnews-card-foot { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: auto; padding-top: 10px; border-top: 1px dashed var(--line); font-size: 10.5px; color: var(--muted); flex-wrap: wrap; }
.mcnews-card-actions { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.mcnews-state { display: inline-flex; align-items: center; white-space: nowrap; padding: 2px 8px; border-radius: 999px; font-size: 9.5px; border: 1px solid transparent; flex: 0 0 auto; }
.mcnews-state.is-pending { color: #8a6d1f; background: rgba(240, 205, 120, .22); }
.mcnews-state.is-pushed { color: #1f6b45; background: rgba(110, 200, 150, .2); }
.mcnews-state.is-failed { color: #9b2d2d; background: rgba(230, 130, 130, .18); }
.mcnews-state.is-skipped { color: #5b6675; background: rgba(150, 165, 180, .18); }
.mcnews-state.is-deduped { color: #4b5a86; background: rgba(120, 150, 220, .16); }
.mcnews-empty { padding: 56px 24px; text-align: center; border-radius: var(--radius); border: 1px dashed var(--line-strong); background: rgba(255,255,255,.6); color: var(--muted); }
.mcnews-empty h3 { font-family: var(--font-display); font-size: 22px; color: var(--navy); margin: 0 0 8px; }
.mcnews-empty p { font-size: 12.5px; margin: 0 auto 16px; max-width: 520px; line-height: 1.8; }
.mcnews-pager { display: flex; align-items: center; justify-content: center; gap: 12px; margin-top: 20px; font-size: 12px; color: var(--muted); flex-wrap: wrap; }
.mcnews-table-wrap { overflow: auto; border-radius: 12px; border: 1px solid var(--line); background: #fff; }
.mcnews-table { width: 100%; border-collapse: collapse; font-size: 12px; min-width: 820px; }
.mcnews-table th { text-align: left; padding: 10px 12px; background: var(--paper); color: var(--muted); font-size: 10px; letter-spacing: .08em; text-transform: uppercase; white-space: nowrap; }
.mcnews-table td { padding: 11px 12px; border-top: 1px solid var(--line); vertical-align: middle; }
.mcnews-table tr:hover td { background: rgba(156,195,230,.07); }
.mcnews-table .mcnews-url { max-width: 340px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; display: block; font-family: var(--font-mono); font-size: 10.5px; color: var(--muted); }
.mcnews-table .mcnews-title-cell { max-width: 360px; }
.mcnews-table .mcnews-title-cell strong { display: block; color: var(--navy); font-size: 12.5px; line-height: 1.45; overflow-wrap: anywhere; }
.mcnews-table .mcnews-title-cell small { display: block; color: var(--muted); margin-top: 2px; font-size: 10px; }
.mcnews-actions { display: flex; gap: 6px; flex-wrap: wrap; }
.mcnews-stat-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 12px; margin-bottom: 20px; }
.mcnews-stat { border-radius: 12px; border: 1px solid var(--line); background: rgba(255,255,255,.82); padding: 14px 16px; display: flex; flex-direction: column; gap: 4px; }
.mcnews-stat span { font-size: 10px; color: var(--muted); letter-spacing: .08em; text-transform: uppercase; }
.mcnews-stat strong { font-family: var(--font-display); font-size: 24px; color: var(--navy); }
.mcnews-stat small { font-size: 11px; color: var(--muted); }
.mcnews-section { margin-top: 22px; }
.mcnews-section-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
.mcnews-section-head h2 { margin: 0; font-family: var(--font-display); font-size: 20px; color: var(--navy); }
.mcnews-section-head p { margin: 4px 0 0; font-size: 12px; color: var(--muted); }
.mcnews-form { display: grid; gap: 14px; }
.mcnews-settings { width: 100%; max-width: none; }
.mcnews-form-section { display: grid; gap: 14px; padding: 18px; border: 1px solid var(--line); border-radius: 16px; background: rgba(255,255,255,.58); }
.mcnews-form-section > .mcnews-section-head { margin-bottom: 0; }
.mcnews-form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.mcnews-form-grid.is-3 { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; align-items: start; }
.mcnews-form-grid.is-3 .mcnews-form-row input { max-width: none; }
.mcnews-crawl-hint { margin-top: -4px; }
.mcnews-form-grid .mcnews-form-row input { max-width: 280px; }
.mcnews-form-row { display: grid; gap: 6px; }
.mcnews-form-row > label { font-size: 11px; color: var(--muted); letter-spacing: .04em; }
.mcnews-form-row input[type=text],
.mcnews-form-row input[type=number],
.mcnews-form-row input[type=password],
.mcnews-form-row select,
.mcnews-form-row textarea {
  width: 100%;
  min-height: 44px;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
  color: var(--text);
  font-size: 13.5px;
  line-height: 1.55;
  transition: border-color .2s var(--ease), box-shadow .2s var(--ease), background .2s var(--ease);
}
.mcnews-form-row input[type=text]:focus,
.mcnews-form-row input[type=number]:focus,
.mcnews-form-row input[type=password]:focus,
.mcnews-form-row select:focus,
.mcnews-form-row textarea:focus {
  outline: none;
  border-color: rgba(44, 76, 102, .5);
  box-shadow: 0 0 0 4px rgba(44, 76, 102, .08);
  background: #fff;
}
.mcnews-form-row input::placeholder,
.mcnews-form-row textarea::placeholder { color: var(--muted-2); }
.mcnews-form-row select {
  appearance: none;
  padding-right: 38px;
  background-image: linear-gradient(45deg, transparent 50%, var(--muted) 50%), linear-gradient(135deg, var(--muted) 50%, transparent 50%);
  background-position: calc(100% - 19px) 50%, calc(100% - 14px) 50%;
  background-size: 5px 5px, 5px 5px;
  background-repeat: no-repeat;
}
.mcnews-form-row textarea { min-height: 104px; resize: vertical; line-height: 1.65; }
.mcnews-form-hint { font-size: 11px; color: var(--muted-2); line-height: 1.65; }
.mcnews-form-hint.is-error { color: #9b2d2d; }
.mcnews-inline { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mcnews-check { display: inline-flex; align-items: center; gap: 7px; font-size: 12px; color: var(--text); }
.mcnews-vars { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 6px; }
.mcnews-vars code { padding: 2px 7px; border-radius: 6px; background: var(--paper); border: 1px solid var(--line); font-size: 10px; color: var(--muted); cursor: pointer; }
.mcnews-vars code:hover { color: var(--navy); border-color: var(--line-strong); }
.mcnews-preview { margin-top: 10px; padding: 12px 14px; border-radius: 10px; border: 1px dashed var(--line-strong); background: var(--paper); font-size: 12px; line-height: 1.7; color: var(--text); white-space: pre-wrap; }
.mcnews-ai-summary { margin-bottom: 12px; padding: 14px 16px; border-radius: 12px; border: 1px solid rgba(70,160,110,.24); background: rgba(110,200,150,.1); }
.mcnews-ai-summary-head { margin-bottom: 6px; font-size: 10px; letter-spacing: .1em; text-transform: uppercase; color: #1f6b45; font-weight: 700; }
.mcnews-ai-summary-body { font-size: 13.5px; line-height: 1.85; color: var(--text); }
.mcnews-ai-summary-body p { margin: 0 0 8px; }
.mcnews-ai-summary-body ul { margin: 0 0 8px; padding-left: 20px; }
.mcnews-ai-summary-body strong { color: var(--navy); }
.mcnews-article-content { max-height: 58vh; overflow: auto; padding: 16px 18px; border-radius: 12px; border: 1px solid var(--line); background: rgba(255,255,255,.82); font-size: 15px; line-height: 1.9; color: var(--text); overflow-wrap: anywhere; }
.mcnews-article-content h1 { margin: 4px 0 12px; font-family: var(--font-display); font-size: 22px; line-height: 1.5; color: var(--navy); }
.mcnews-article-content h2 { margin: 18px 0 8px; font-family: var(--font-display); font-size: 19px; line-height: 1.5; color: var(--navy); }
.mcnews-article-content h3 { margin: 14px 0 6px; font-size: 16px; color: var(--navy); }
.mcnews-article-content h4 { margin: 12px 0 6px; font-size: 15px; color: var(--navy); }
.mcnews-article-content p { margin: 0 0 10px; }
.mcnews-article-content ul { margin: 0 0 10px; padding-left: 22px; }
.mcnews-article-content li { margin: 3px 0; }
.mcnews-article-content strong { color: var(--navy); font-weight: 700; }
.mcnews-article-page .mcnews-article-content { max-height: none; overflow: visible; padding: 20px 22px; }
.mcnews-detail-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 18px; flex-wrap: wrap; }
.mcnews-detail-title { margin: 6px 0 8px; font-family: var(--font-display); font-size: 30px; line-height: 1.35; color: var(--navy); overflow-wrap: anywhere; }
.mcnews-detail-meta { margin-bottom: 16px; font-size: 12px; color: var(--muted); }
.mcnews-detail-actions { margin-top: 16px; display: flex; gap: 8px; flex-wrap: wrap; }
.mcnews-content-image { display: block; max-width: 100%; height: auto; margin: 14px auto; border-radius: 10px; border: 1px solid var(--line); background: #fff; }
.mcnews-video { display: block; width: 100%; max-height: 70vh; margin: 14px 0; border-radius: 12px; background: #000; }
.mcnews-content-block { margin: 22px 0; }
.mcnews-content-block > h1 { margin: 0 0 10px; font-family: var(--font-display); font-size: 26px; line-height: 1.4; color: var(--navy); }
.mcnews-content-block-body { font-size: 15px; line-height: 1.9; }
.mcnews-content-section { margin: 8px 0; border: 1px solid var(--line); border-radius: 12px; background: rgba(255,255,255,.55); overflow: hidden; transition: border-color .18s var(--ease), background .18s var(--ease), box-shadow .18s var(--ease); }
.mcnews-content-section > summary { display: flex; align-items: center; gap: 10px; cursor: pointer; padding: 12px 14px; font-family: var(--font-display); font-size: 16px; color: var(--navy); background: transparent; list-style: none; transition: background .18s var(--ease); }
.mcnews-content-section > summary::-webkit-details-marker { display: none; }
.mcnews-content-section > summary::before { content: ""; flex: 0 0 auto; width: 7px; height: 7px; border-right: 2px solid var(--muted); border-bottom: 2px solid var(--muted); transform: rotate(-45deg); transition: transform .2s var(--ease); }
.mcnews-content-section[open] { background: rgba(255,255,255,.92); border-color: var(--line-strong); box-shadow: 0 4px 14px rgba(20,40,70,.05); }
.mcnews-content-section[open] > summary { border-bottom: 1px solid var(--line); background: rgba(220,232,243,.22); }
.mcnews-content-section[open] > summary::before { transform: rotate(45deg); }
.mcnews-content-section > summary:hover { background: rgba(220,232,243,.35); }
.mcnews-content-section-body { padding: 12px 16px 8px; }
.mcnews-content-section-body p:last-child, .mcnews-content-section-body ul:last-child { margin-bottom: 8px; }
.mcnews-video-embed { position: relative; width: 100%; aspect-ratio: 16 / 9; margin: 14px 0; border-radius: 12px; overflow: hidden; background: #000; }
.mcnews-video-embed iframe { position: absolute; inset: 0; display: block; width: 100%; height: 100%; border: 0; }
.mcnews-video-poster { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; }
.mcnews-translate-bar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin: 14px 0 6px; padding: 8px 10px; border-radius: 12px; border: 1px solid var(--line); background: var(--paper); }
.mcnews-translate-label { font-size: 10px; color: var(--muted); letter-spacing: .08em; text-transform: uppercase; }
.mcnews-translate-bar .btn.is-active { background: var(--navy); color: #fff; border-color: var(--navy); }
.mcnews-translate-note { margin: 0 0 10px; font-size: 11px; color: #8a6d1f; }
.mcnews-translation-segment { padding: 10px 0 12px; border-bottom: 1px dashed var(--line); }
.mcnews-translation-segment:last-child { border-bottom: 0; }
.mcnews-translation-original { font-size: 13.5px; line-height: 1.85; color: var(--muted); }
.mcnews-translation-text { margin-top: 6px; padding-left: 12px; border-left: 2px solid rgba(70,160,110,.35); font-size: 14.5px; line-height: 1.9; color: var(--text); }
.mcnews-compare-head { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; padding: 8px 0; font-size: 10px; letter-spacing: .08em; text-transform: uppercase; color: var(--muted); border-bottom: 1px solid var(--line); }
.mcnews-compare-row { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; padding: 10px 0; border-bottom: 1px dashed var(--line); }
.mcnews-compare-media { padding: 10px 0; border-bottom: 1px dashed var(--line); }
.mcnews-compare-media .mcnews-content-image { width: 100%; margin: 4px 0; }
.mcnews-compare-cell { font-size: 14px; line-height: 1.85; }
.mcnews-compare-cell .mcnews-content-image { width: 100%; margin: 6px 0; }
.mcnews-compare-cell.is-translation { color: var(--navy); }
.mcnews-article-content ul,
.mcnews-ai-summary-body ul,
.mcnews-content-section-body ul,
.mcnews-content-block-body ul,
.mcnews-translation-original ul,
.mcnews-translation-text ul,
.mcnews-compare-cell ul { list-style: disc; padding-left: 22px; }
@media (max-width: 760px) {
  .mcnews-compare-head, .mcnews-compare-row { grid-template-columns: 1fr; }
}
.mcnews-tips { padding: 14px 16px; border-radius: 12px; border: 1px solid rgba(76,140,190,.22); background: rgba(156,195,230,.1); font-size: 12px; line-height: 1.75; color: var(--muted); }
.mcnews-tips.is-warn { border-color: rgba(200,150,40,.36); background: rgba(240,205,120,.16); color: #7a5a14; }
.mcnews-danger { color: #9b2d2d !important; }
.mcnews-rule-list { display: grid; gap: 10px; margin-top: 10px; }
.mcnews-rule-card { display: grid; gap: 8px; padding: 12px; border: 1px solid var(--line); border-radius: 12px; background: rgba(255,255,255,.78); }
.mcnews-rule-card.is-error { border-color: rgba(190, 60, 60, .42); background: rgba(240, 120, 120, .06); }
.mcnews-rule-head { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; align-items: center; }
.mcnews-rule-ctrl { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; }
.mcnews-rule-ctrl select { min-height: 34px; padding: 5px 30px 5px 10px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 11.5px; color: var(--navy); width: auto; }
.mcnews-rule-ctrl input { width: 76px; min-height: 34px; padding: 5px 10px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 11.5px; }
.mcnews-rule-ctrl span { font-size: 11px; color: var(--muted); }
.mcnews-rule-meta { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.mcnews-rule-meta-field { display: inline-flex; align-items: center; gap: 6px; font-size: 11px; color: var(--muted); }
.mcnews-rule-meta-field input { width: 150px; min-height: 34px; padding: 5px 10px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 11.5px; }
.mcnews-rule-desc { font-size: 11px; line-height: 1.6; color: var(--muted); }
.mcnews-rule-desc.is-error { color: #9b2d2d; }
.mcnews-rule-desc.is-warn { color: #8a6d1f; }
.mcnews-rule-chips { display: flex; flex-wrap: wrap; gap: 5px; }
.mcnews-rule-chip { max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; padding: 2px 8px; border-radius: 999px; border: 1px solid var(--line); background: var(--paper); font-size: 10px; color: var(--muted); }
.mcnews-rule-chip.is-exclude { color: #9b2d2d; border-color: rgba(190, 60, 60, .28); background: rgba(240, 120, 120, .08); }
.mcnews-rule-chip.is-invalid { color: #9b2d2d; border-color: rgba(190, 60, 60, .42); }
.mcnews-rule-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 10px; }
.mcnews-rule-presets { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.mcnews-rule-presets button { border: 1px solid var(--line); border-radius: 999px; background: var(--paper); color: var(--navy); font-size: 10.5px; padding: 3px 9px; cursor: pointer; }
.mcnews-rule-presets button:hover { border-color: var(--line-strong); }
.mcnews-rule-help { margin-top: 10px; padding: 10px 12px; border-radius: 10px; border: 1px dashed var(--line-strong); background: var(--paper); font-size: 11px; line-height: 1.7; color: var(--muted); }
.mcnews-rule-help summary { cursor: pointer; color: var(--navy); }
.mcnews-rule-help p { margin: 8px 0 0; }
.mcnews-rule-help code { padding: 1px 5px; border-radius: 5px; background: #fff; border: 1px solid var(--line); font-size: 10px; }
.mcnews-local-webhook { display: flex; align-items: center; justify-content: space-between; gap: 14px; flex-wrap: wrap; padding: 14px 16px; margin-bottom: 16px; border-radius: 12px; border: 1px solid rgba(76,140,190,.24); background: rgba(156,195,230,.1); }
.mcnews-local-webhook strong { color: var(--navy); font-size: 13px; }
.mcnews-local-webhook p { margin: 4px 0 6px; font-size: 11px; line-height: 1.65; color: var(--muted); }
.mcnews-local-webhook code { display: inline-block; max-width: 100%; overflow-wrap: anywhere; padding: 3px 8px; border-radius: 7px; background: #fff; border: 1px solid var(--line); font-size: 10.5px; color: var(--navy); }
.mcnews-inbox-entry { padding: 10px 12px; border: 1px solid var(--line); border-radius: 10px; background: rgba(255,255,255,.8); display: grid; gap: 4px; }
.mcnews-inbox-entry strong { font-size: 12.5px; color: var(--navy); overflow-wrap: anywhere; }
.mcnews-inbox-entry p { margin: 0; font-size: 11px; line-height: 1.65; color: var(--muted); white-space: pre-wrap; }
.mcnews-inbox-details summary { cursor: pointer; font-size: 11px; color: var(--navy); }
.mcnews-inbox-details p { margin: 6px 0 0; max-height: 34vh; overflow: auto; }
.mcnews-inbox-list { display: grid; gap: 8px; max-height: 52vh; overflow: auto; }
.mcnews-log-details { font-size: 11px; color: var(--muted); }
.mcnews-log-details summary { cursor: pointer; color: var(--navy); }
.mcnews-log-details ul { margin: 6px 0 0; padding-left: 16px; }
@media (max-width: 640px) {
  .mcnews-grid { grid-template-columns: 1fr; }
  .mcnews-toolbar { align-items: stretch; }
  .mcnews-toolbar .search-box { min-width: 0; width: 100%; }
  .mcnews-form-grid { grid-template-columns: 1fr; }
  .mcnews-form-grid.is-3 { grid-template-columns: 1fr; }
  .mcnews-form-grid .mcnews-form-row input { max-width: none; }
}
`;

function esc(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function isVideoMarkdown(label, url) {
  return /播放视频|观看视频/.test(label) || /\.(mp4|webm|ogg|m3u8)(\?|#|$)/i.test(url);
}

function rawMediaUrl(url) {
  return String(url ?? '')
    .replace(/&amp;/g, '&')
    .replace(/&#39;/g, "'")
    .replace(/&quot;/g, '"');
}

/** 服务端媒体代理：访问者网络无法直连官网图床时也能显示正文图片和视频。 */
function mediaSrc(url) {
  const raw = rawMediaUrl(url);
  if (!/^https?:\/\//i.test(raw)) return raw;
  return `/api${BASE}/media?url=${encodeURIComponent(raw)}`;
}

function youtubePoster(url) {
  const match = /(?:youtube\.com\/(?:embed|watch\?v=)|youtu\.be\/)([A-Za-z0-9_-]{6,})/i.exec(rawMediaUrl(url));
  return match ? `https://i.ytimg.com/vi/${match[1]}/hqdefault.jpg` : '';
}

/** 直接视频用原生播放器；嵌入页（YouTube / Vimeo 等）用受限 iframe，并垫一张代理封面。 */
function videoMarkdownHtml(label, url) {
  if (/观看视频/.test(label) && !/\.(mp4|webm|ogg|m3u8)(\?|#|$)/i.test(url)) {
    const poster = youtubePoster(url);
    const posterHtml = poster
      ? `<img class="mcnews-video-poster" src="${mediaSrc(poster)}" alt="视频封面" loading="lazy">`
      : '';
    return `<div class="mcnews-video-embed">${posterHtml}<iframe src="${url}" title="视频" loading="lazy" allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share" allowfullscreen referrerpolicy="no-referrer" sandbox="allow-scripts allow-same-origin allow-presentation allow-popups allow-popups-to-escape-sandbox"></iframe></div>`;
  }
  return `<video class="mcnews-video" controls preload="metadata" playsinline src="${mediaSrc(url)}"></video>`;
}

function inlineMarkdown(text) {
  let html = text.replace(/!\[([^\]]*)\]\((https?:\/\/[^)\s]+)\)/g, (match, alt, url) =>
    `<img class="mcnews-content-image" src="${mediaSrc(url)}" alt="${alt}" loading="lazy" decoding="async" referrerpolicy="no-referrer">`);
  html = html.replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, (match, label, url) => {
    if (isVideoMarkdown(label, url)) {
      return videoMarkdownHtml(label, url);
    }
    return `<a href="${url}" target="_blank" rel="noopener">${label}</a>`;
  });
  return html.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>');
}

/** 只渲染正文用到的 Markdown：标题、加粗、列表、段落、图片与视频；先转义 HTML，避免外部内容注入。 */
function renderMarkdown(markdown) {
  const lines = esc(String(markdown ?? '').replace(/\r\n/g, '\n')).split('\n');
  let html = '';
  let listOpen = false;
  const closeList = () => {
    if (listOpen) {
      html += '</ul>';
      listOpen = false;
    }
  };
  for (const raw of lines) {
    const trimmed = raw.trim();
    if (!trimmed) {
      closeList();
      continue;
    }
    const imageLine = /^!\[([^\]]*)\]\((https?:\/\/[^)\s]+)\)$/.exec(trimmed);
    if (imageLine) {
      closeList();
      html += `<img class="mcnews-content-image" src="${mediaSrc(imageLine[2])}" alt="${imageLine[1]}" loading="lazy" decoding="async" referrerpolicy="no-referrer">`;
      continue;
    }
    const videoLine = /^\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)$/.exec(trimmed);
    if (videoLine && isVideoMarkdown(videoLine[1], videoLine[2])) {
      closeList();
      html += videoMarkdownHtml(videoLine[1], videoLine[2]);
      continue;
    }
    const heading = /^(#{1,4})\s+(.*)$/.exec(trimmed);
    if (heading) {
      closeList();
      const level = heading[1].length;
      html += `<h${level}>${inlineMarkdown(heading[2])}</h${level}>`;
      continue;
    }
    const item = /^[-*•]\s+(.*)$/.exec(trimmed);
    if (item) {
      if (!listOpen) {
        html += '<ul>';
        listOpen = true;
      }
      html += `<li>${inlineMarkdown(item[1])}</li>`;
      continue;
    }
    closeList();
    html += `<p>${inlineMarkdown(trimmed)}</p>`;
  }
  closeList();
  return html || '<p>（正文为空）</p>';
}

/**
 * 独立正文页：一级标题及其内容始终展开；二级标题拆成可折叠区块，首个二级区块默认展开。
 */
function renderArticleSections(markdown) {
  const lines = String(markdown ?? '').replace(/\r\n/g, '\n').split('\n');
  const blocks = [];
  let current = { level: 0, title: '', lines: [] };
  const hasContent = (block) => block.lines.some((line) => line.trim());
  for (const line of lines) {
    const heading = /^(#{1,2})\s+(.+)$/.exec(line.trim());
    if (heading) {
      if (current.level > 0 || hasContent(current)) {
        blocks.push(current);
      }
      current = { level: heading[1].length, title: heading[2], lines: [] };
      continue;
    }
    current.lines.push(line);
  }
  if (current.level > 0 || hasContent(current)) {
    blocks.push(current);
  }
  if (!blocks.some((block) => block.level > 0)) {
    return renderMarkdown(markdown);
  }
  let html = '';
  let firstH2 = true;
  for (const block of blocks) {
    const body = block.lines.join('\n').trim();
    if (block.level === 0) {
      if (body) html += renderMarkdown(body);
      continue;
    }
    if (block.level === 1) {
      html += `
        <section class="mcnews-content-block">
          <h1>${inlineMarkdown(esc(block.title))}</h1>
          ${body ? `<div class="mcnews-content-block-body">${renderMarkdown(body)}</div>` : ''}
        </section>`;
      continue;
    }
    html += `
      <details class="mcnews-content-section" ${firstH2 ? 'open' : ''}>
        <summary><span>${inlineMarkdown(esc(block.title))}</span></summary>
        ${body ? `<div class="mcnews-content-section-body">${renderMarkdown(body)}</div>` : ''}
      </details>`;
    firstH2 = false;
  }
  return html;
}

async function renderArticlePage(root, ctx, articleId) {
  const { api, ui, toast, settings } = ctx;
  root.innerHTML = `
    <section class="mcnews plugin-shell mcnews-article-page">
      <div class="mcnews-detail-head">
        <a class="btn btn-ghost btn-sm" href="#/plugin/mc-news">← 返回新闻</a>
        <a class="btn btn-ghost btn-sm" data-original-link target="_blank" rel="noopener" hidden>原文</a>
      </div>
      <div data-article-detail>${ui.loadingBlock ? ui.loadingBlock('正在加载正文…') : '<div class="plugin-loading">正在加载正文…</div>'}</div>
    </section>
  `;
  const detail = root.querySelector('[data-article-detail]');
  try {
    const data = await api.get(`${BASE}/news/content`, { id: articleId });
    const aiSummary = data.aiSummary
      ? `<div class="mcnews-ai-summary"><div class="mcnews-ai-summary-head">AI 摘要</div><div class="mcnews-ai-summary-body">${renderMarkdown(data.aiSummary)}</div></div>`
      : '';
    const meta = [data.sourceName, data.keywordCategory || data.category]
      .filter(Boolean)
      .map((value) => esc(value))
      .join(' · ');
    detail.innerHTML = `
      <p class="eyebrow">MC NEWS · ARTICLE</p>
      <h1 class="mcnews-detail-title">${esc(data.title || '')}</h1>
      <div class="mcnews-detail-meta">${meta}</div>
      ${aiSummary}
      ${data.available ? `
        <div class="mcnews-translate-bar" ${data.translationEnabled ? '' : 'hidden'}>
          <span class="mcnews-translate-label">AI 翻译</span>
          <button type="button" class="btn btn-ghost btn-sm is-active" data-translate-mode="original">原文</button>
          <button type="button" class="btn btn-ghost btn-sm" data-translate-mode="full">全文翻译</button>
          <button type="button" class="btn btn-ghost btn-sm" data-translate-mode="segments">逐段翻译</button>
          <button type="button" class="btn btn-ghost btn-sm" data-translate-mode="compare">双文对比</button>
        </div>
        <div class="mcnews-translate-note" data-translate-note hidden>中文翻译由AI提供，不保证准确率，相关译名请以官方为准</div>
        <div class="mcnews-article-content" data-article-content>${renderArticleSections(data.content)}</div>
      ` : emptyHtml('未能获取正文', '该来源没有返回正文，或页面结构无法解析。可点击「原文」查看完整页面。')}
    `;
    const original = root.querySelector('[data-original-link]');
    if (data.url) {
      original.href = data.url;
      original.hidden = false;
    }
    // 宿主插件外壳可能在本次渲染后替换/重排节点，延后一帧绑定翻译按钮。
    setTimeout(() => bindTranslation(detail, data, articleId, ctx), 0);
    document.title = `${data.title || 'MC 新闻'} · ${settings?.site_short_name || '星空社'}`;
  } catch (error) {
    detail.innerHTML = emptyHtml('读取正文失败', error.message || '未知错误');
    toast(error.message || '读取正文失败', 'error');
  }
}

function bindTranslation(detail, data, articleId, ctx) {
  if (detail.dataset.translateBound === '1') return;
  detail.dataset.translateBound = '1';
  const { api, ui, toast } = ctx;
  let translation = null;
  let mode = 'original';
  const getContent = () => detail.querySelector('[data-article-content]');
  const getNote = () => detail.querySelector('[data-translate-note]');
  const setActive = (next) => {
    mode = next;
    detail.querySelectorAll('[data-translate-mode]').forEach((button) => {
      button.classList.toggle('is-active', button.dataset.translateMode === next);
    });
  };
  const loading = () => {
    const contentEl = getContent();
    if (!contentEl) return;
    contentEl.innerHTML = ui.loadingBlock ? ui.loadingBlock('正在翻译…') : '<div class="plugin-loading">正在翻译…</div>';
  };
  const showOriginal = () => {
    const contentEl = getContent();
    if (contentEl) contentEl.innerHTML = renderArticleSections(data.content);
    setActive('original');
    lastRenderKey = '';
    const note = getNote();
    if (note) note.hidden = true;
  };

  // 事件委托：宿主可能在插件挂载后重排节点，按钮晚于本函数出现也能正常响应。
  let requestSeq = 0;
  let lastRenderKey = '';
  const renderHtml = (html) => {
    const contentEl = getContent();
    if (!contentEl) return;
    const before = [...contentEl.querySelectorAll('details.mcnews-content-section')];
    const openKeys = new Set(before
      .filter((detail) => detail.open)
      .map((detail) => detail.querySelector('summary')?.textContent?.trim() || ''));
    contentEl.innerHTML = html;
    const after = [...contentEl.querySelectorAll('details.mcnews-content-section')];
    // 翻译轮询会反复替换正文；按标题恢复用户手动展开/收起的状态，避免刚展开就被折叠。
    if (before.length) {
      after.forEach((detail) => {
        const key = detail.querySelector('summary')?.textContent?.trim() || '';
        detail.open = openKeys.has(key);
      });
    }
  };
  const renderResult = (result, next) => {
    const segments = [...(result?.segments || [])]
      .sort((a, b) => (Number(a.index) || 0) - (Number(b.index) || 0));
    const renderKey = `${next}|${result?.status || ''}|${result?.completed ?? 0}|${segments.length}`;
    if (renderKey === lastRenderKey) return;
    lastRenderKey = renderKey;
    const contentEl = getContent();
    if (!contentEl) return;
    if (next === 'full') {
      const fullText = segments.length ? translatedArticleMarkdown(segments) : (result?.translation || '');
      if (fullText.trim()) {
        renderHtml(renderArticleSections(fullText));
      }
      else {
        loading();
      }
      return;
    }
    if (!segments.length) {
      loading();
      return;
    }
    contentEl.innerHTML = next === 'compare'
      ? renderCompareSegments(segments)
      : renderStackedSegments(segments);
  };
  const load = async (seq, next) => {
    try {
      const result = await api.post(`${BASE}/news/translate`, { id: articleId, mode: 'segments' });
      if (seq !== requestSeq) return;
      translation = result;
      if (result.status === 'error') {
        throw new Error(result.error || 'AI 翻译失败');
      }
      renderResult(result, next);
      if (result.status === 'running') {
        // 后端只生成一份逐段译文；这里轮询同一任务，已完成段落先渲染。
        setTimeout(() => {
          if (seq === requestSeq) load(seq, next);
        }, 700);
      }
    }
    catch (error) {
      if (seq !== requestSeq) return;
      // 失败时恢复原文，不把正文区替换成错误块；错误只在右下角提示。
      showOriginal();
      toast(error.message || '翻译失败', 'error');
    }
  };
  detail.addEventListener('click', async (event) => {
    const button = event.target.closest('[data-translate-mode]');
    if (!button || !detail.contains(button)) return;
    const next = button.dataset.translateMode;
    if (next === mode) return;
    if (next === 'original') {
      requestSeq++;
      showOriginal();
      return;
    }
    if (!getContent()) return;
    const seq = ++requestSeq;
    lastRenderKey = '';
    setActive(next);
    const note = getNote();
    if (note) note.hidden = false;
    if (translation?.status === 'done') {
      renderResult(translation, next);
      return;
    }
    renderResult(translation, next);
    load(seq, next);
  });
}

function renderStackedSegments(segments) {
  return segments.map((segment) => `
    <div class="mcnews-translation-segment">
      <div class="mcnews-translation-original">${renderMarkdown(segment.original)}</div>
      <div class="mcnews-translation-text">${renderMarkdown(preserveMarkdownPrefix(segment.original, segment.translation))}</div>
    </div>`).join('');
}

/** 保留原文的标题层级与列表前缀，避免 AI 译文丢失结构后整篇变成纯段落。 */
function preserveMarkdownPrefix(original, translation) {
  const text = String(translation ?? '').trim();
  const source = String(original ?? '').trim();
  const heading = /^(#{1,6})\s+/.exec(source);
  if (heading && !/^#{1,6}\s+/.test(text)) {
    return `${heading[1]} ${text}`;
  }
  const bullet = /^([-*•])\s+/.exec(source);
  if (bullet && !/^[-*•]\s+/.test(text)) {
    return `${bullet[1]} ${text}`;
  }
  return text;
}

/** 纯图片/视频/封面块：翻译时直接保留原 Markdown，保证媒体留在原位置。 */
function isMediaOnlyMarkdown(markdown) {
  const rest = String(markdown ?? '')
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/^#{1,6}\s*/gm, '')
    .replace(/^[-*•]\s*/gm, '')
    .replace(/\s+/g, '');
  return rest === '' && /!\[|播放视频|观看视频|\.(mp4|webm|ogg)/i.test(String(markdown ?? ''));
}

function mediaMarkdownFor(segment) {
  return String(segment.original ?? '')
    .split('\n')
    .filter((line) => /^!\[|播放视频|观看视频/i.test(line.trim()))
    .join('\n\n');
}

/** 全文翻译：逐段取译文，媒体块沿用原文；再交给正文分区器，保留标题折叠与媒体位置。 */
function translatedArticleMarkdown(segments) {
  return segments.map((segment) => {
    if (isMediaOnlyMarkdown(segment.original)) {
      return segment.original;
    }
    let text = preserveMarkdownPrefix(segment.original, segment.translation || segment.original);
    const media = mediaMarkdownFor(segment);
    if (media && !/!\[|播放视频|观看视频/i.test(text)) {
      text = `${media}\n\n${text}`;
    }
    return text;
  }).join('\n\n');
}

function renderCompareSegments(segments) {
  return `
    <div class="mcnews-compare-head"><span>原文</span><span>AI 译文</span></div>
    ${segments.map((segment) => {
      if (isMediaOnlyMarkdown(segment.original)) {
        return `<div class="mcnews-compare-media">${renderMarkdown(segment.original)}</div>`;
      }
      return `
        <div class="mcnews-compare-row">
          <div class="mcnews-compare-cell">${renderMarkdown(segment.original)}</div>
          <div class="mcnews-compare-cell is-translation">${renderMarkdown(preserveMarkdownPrefix(segment.original, segment.translation))}</div>
        </div>`;
    }).join('')}`;
}

function pad(value) {
  return String(value).padStart(2, '0');
}

function fmt(ms) {
  if (!ms) return '—';
  const date = new Date(Number(ms));
  if (Number.isNaN(date.getTime())) return '—';
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function stateBadge(state) {
  const [label, className] = PUSH_STATES[state] || PUSH_STATES[''];
  return `<span class="mcnews-state ${className}">${label}</span>`;
}

function optionHtml(options, selected) {
  return options
    .map(([value, label]) => `<option value="${esc(value)}" ${String(value) === String(selected) ? 'selected' : ''}>${esc(label)}</option>`)
    .join('');
}

function pagerHtml(page, total, size) {
  const pages = Math.max(1, Math.ceil(total / size));
  return `
    <div class="mcnews-pager">
      <button class="btn btn-ghost btn-sm" data-page="${page - 1}" ${page <= 1 ? 'disabled' : ''}>上一页</button>
      <span>第 ${page} / ${pages} 页 · 共 ${total} 条</span>
      <button class="btn btn-ghost btn-sm" data-page="${page + 1}" ${page >= pages ? 'disabled' : ''}>下一页</button>
    </div>`;
}

function emptyHtml(title, text, action = '') {
  return `<div class="mcnews-empty"><h3>${esc(title)}</h3><p>${esc(text)}</p>${action}</div>`;
}

function headersText(headers) {
  return (headers || []).map((header) => `${header.key}: ${header.value}`).join('\n');
}

function parseHeaders(text) {
  const result = [];
  for (const line of String(text || '').split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    const index = trimmed.indexOf(':');
    const key = index < 0 ? trimmed : trimmed.slice(0, index).trim();
    const value = index < 0 ? '' : trimmed.slice(index + 1).trim();
    if (key) result.push({ key, value });
  }
  return result;
}

export async function mount(root, ctx) {
  const { api, user, toast, confirm, ui } = ctx;
  const isAdmin = Boolean(user?.isAdmin);
  const loggedIn = Boolean(user);
  const articleId = String(ctx.query?.article || '').trim();
  if (articleId) {
    injectStyle();
    await renderArticlePage(root, ctx, articleId);
    return () => {};
  }

  const TAB_DEFS = [
    { id: 'news', label: '新闻动态' },
    { id: 'overview', label: '概览', admin: true },
    { id: 'sources', label: '新闻源', admin: true },
    { id: 'targets', label: '推送目标', admin: true },
    { id: 'settings', label: '推送设置', admin: true },
    { id: 'logs', label: '推送记录', admin: true },
    { id: 'webhooks', label: '我的 Webhook' },
  ];
  const visibleTabs = TAB_DEFS.filter((item) => !item.admin || isAdmin);
  const requested = String(ctx.query?.tab || '');
  let tab = visibleTabs.some((item) => item.id === requested)
    ? requested
    : 'news';
  if (requested === 'admin' && isAdmin) tab = 'overview';
  if (requested === 'admin' && !isAdmin) tab = 'news';

  const state = {
    news: { page: 1, size: 10, sourceId: '', category: '', keyword: '', data: null },
    logs: { page: 1, size: 10, data: null },
    sources: null,
    categories: null,
    targets: null,
    settings: null,
    template: null,
    webhooks: null,
    overview: null,
  };
  let disposed = false;
  let activeHost = null;
  let pollPush = true;
  let pollTimer = null;
  let pollWatchBusy = false;

  injectStyle();

  root.innerHTML = `
    <section class="mcnews plugin-shell">
      <header class="plugin-head">
        <div>
          <p class="eyebrow">PLUGIN · MC NEWS</p>
          <h1>MC 新闻推送</h1>
          <p class="plugin-lead">轮询 Minecraft 官网新闻与反馈隧道版本文章，自动去重后推送到 Webhook，可选用 AI 提炼摘要。</p>
        </div>
        <div class="plugin-head-actions">
          ${isAdmin ? `
            <label class="mcnews-check mcnews-poll-toggle" title="取消勾选后只更新新闻列表，不发送任何推送">
              <input type="checkbox" data-poll-push ${pollPush ? 'checked' : ''}> 抓取后推送
            </label>
            <button class="btn btn-primary" data-action="poll">立即轮询</button>` : ''}
          <button class="btn btn-ghost" data-action="refresh">刷新</button>
        </div>
      </header>
      <nav class="mcnews-tabs" role="tablist">
        ${visibleTabs.map((item) => `<button class="mcnews-tab ${item.id === tab ? 'is-active' : ''}" data-tab="${item.id}" role="tab">${esc(item.label)}</button>`).join('')}
      </nav>
      <div data-body></div>
    </section>
  `;

  const bodyEl = root.querySelector('[data-body]');

  root.querySelectorAll('[data-tab]').forEach((button) => {
    button.addEventListener('click', async () => {
      if (button.dataset.tab === tab) return;
      tab = button.dataset.tab;
      root.querySelectorAll('[data-tab]').forEach((item) => {
        item.classList.toggle('is-active', item.dataset.tab === tab);
      });
      await render();
    });
  });

  root.querySelector('[data-action="refresh"]')?.addEventListener('click', () => render());
  root.querySelector('[data-action="poll"]')?.addEventListener('click', () => poll());
  root.addEventListener('change', (event) => {
    const input = event.target.closest('[data-poll-push]');
    if (input) setPollPush(input.checked);
  });

  function setPollPush(value) {
    pollPush = Boolean(value);
    root.querySelectorAll('[data-poll-push]').forEach((input) => {
      input.checked = pollPush;
    });
  }

  async function poll() {
    const push = pollPush;
    try {
      await api.post(`${BASE}/admin/poll`, { push });
      toast(push
        ? '已开始轮询：先更新新闻标题，随后异步抓取正文并推送'
        : '已开始轮询：本轮只更新新闻列表，不发送推送', 'success');
      startPollWatcher();
    } catch (error) {
      toast(error.message || '触发轮询失败', 'error');
    }
  }

  function stopPollWatcher() {
    if (pollTimer) {
      clearInterval(pollTimer);
      pollTimer = null;
    }
  }

  /** 轮询期间每 2.5 秒刷新新闻/概览，让先落库的标题立即出现。 */
  function startPollWatcher() {
    stopPollWatcher();
    let attempts = 0;
    pollTimer = setInterval(async () => {
      if (disposed || pollWatchBusy) return;
      pollWatchBusy = true;
      attempts++;
      try {
        const status = await api.get(`${BASE}/admin/poll/status`);
        // 只增量刷新新闻列表；概览/表单整页重绘会打断用户操作。
        if (!disposed && tab === 'news') await loadNews();
        if ((!status.polling && !status.prefetching) || attempts >= 240) stopPollWatcher();
      } catch (error) {
        if (attempts >= 240) stopPollWatcher();
      } finally {
        pollWatchBusy = false;
      }
    }, 2500);
  }

  async function render() {
    if (disposed) return;
    bodyEl.innerHTML = ui.loadingBlock ? ui.loadingBlock('正在加载…') : '<div class="plugin-loading">正在加载…</div>';
    try {
      if (tab === 'news') await renderNews();
      else if (tab === 'overview') await renderOverview();
      else if (tab === 'sources') await renderSources();
      else if (tab === 'targets') await renderTargets();
      else if (tab === 'settings') await renderSettings();
      else if (tab === 'logs') await renderLogs();
      else if (tab === 'webhooks') await renderWebhooks();
    } catch (error) {
      if (disposed) return;
      bodyEl.innerHTML = emptyHtml('加载失败', error.message || '未知错误', '<button class="btn btn-primary" data-retry>重试</button>');
      bodyEl.querySelector('[data-retry]')?.addEventListener('click', () => render());
      toast(error.message || '加载失败', 'error');
    }
  }

  async function loadSources() {
    if (state.sources) return state.sources;
    try {
      const data = await api.get(`${BASE}/sources`);
      state.sources = data.items || [];
    } catch {
      state.sources = [];
    }
    return state.sources;
  }

  async function loadCategories() {
    if (state.categories) return state.categories;
    try {
      const data = await api.get(`${BASE}/categories`);
      state.categories = data.items || [];
    } catch {
      state.categories = [];
    }
    return state.categories;
  }

  // ---------------- 新闻动态 ----------------

  async function renderNews() {
    activeHost = bodyEl;
    const sources = isAdmin ? await loadSources() : [];
    const categories = await loadCategories();
    const s = state.news;
    bodyEl.innerHTML = `
      <div class="mcnews-toolbar">
        <div class="mcnews-toolbar-left">
          ${isAdmin ? `
            <label class="select-box">
              <select data-filter="sourceId">
                <option value="">全部来源</option>
                ${sources.map((source) => `<option value="${esc(source.id)}" ${source.id === s.sourceId ? 'selected' : ''}>${esc(source.name)}${source.enabled === false ? '（已停用）' : ''}</option>`).join('')}
              </select>
            </label>` : ''}
          <label class="select-box">
            <select data-filter="category">
              <option value="">全部分类</option>
              ${categories.map((category) => `<option value="${esc(category)}" ${category === s.category ? 'selected' : ''}>${esc(category)}</option>`).join('')}
            </select>
          </label>
          <label class="search-box">
            <input type="search" data-filter="keyword" placeholder="搜索标题、摘要或 AI 摘要" value="${esc(s.keyword)}" autocomplete="off">
          </label>
        </div>
        <div class="mcnews-toolbar-right">
          <span class="mcnews-form-hint" data-pending-hint></span>
          <button class="btn btn-ghost btn-sm" data-action="news-refresh">刷新</button>
        </div>
      </div>
      <div data-news-list><div class="plugin-loading">正在读取新闻…</div></div>
      <div data-news-pager></div>
    `;
    const sourceSelect = bodyEl.querySelector('[data-filter="sourceId"]');
    sourceSelect?.addEventListener('change', () => {
      s.sourceId = sourceSelect.value;
      s.page = 1;
      loadNews();
    });
    const categorySelect = bodyEl.querySelector('[data-filter="category"]');
    categorySelect?.addEventListener('change', () => {
      s.category = categorySelect.value;
      s.page = 1;
      loadNews();
    });
    const keywordInput = bodyEl.querySelector('[data-filter="keyword"]');
    let keywordTimer = null;
    keywordInput?.addEventListener('input', () => {
      clearTimeout(keywordTimer);
      keywordTimer = setTimeout(() => {
        s.keyword = keywordInput.value.trim();
        s.page = 1;
        loadNews();
      }, 300);
    });
    bodyEl.querySelector('[data-action="news-refresh"]')?.addEventListener('click', () => loadNews());
    await loadNews();
    // 定时轮询或后台补正文可能正在进行：进入新闻页时自动跟随刷新，正文抓到后立即可点。
    if (isAdmin && !pollTimer) {
      api.get(`${BASE}/admin/poll/status`).then((status) => {
        if (!disposed && (status.polling || status.prefetching)) startPollWatcher();
      }).catch(() => {});
    }
  }

  async function loadNews() {
    const s = state.news;
    try {
      const data = await api.get(`${BASE}/news`, {
        page: s.page,
        size: s.size,
        sourceId: s.sourceId,
        category: s.category,
        keyword: s.keyword,
      });
      s.data = data;
      if (tab !== 'news' || disposed) return;
      const list = bodyEl.querySelector('[data-news-list]');
      const pager = bodyEl.querySelector('[data-news-pager]');
      const hint = bodyEl.querySelector('[data-pending-hint]');
      if (hint) hint.textContent = data.pending ? `未送达队列 ${data.pending} 条` : '';
      if (!list) return;
      const records = data.records || [];
      if (!records.length) {
        list.innerHTML = emptyHtml(
          '还没有新闻',
          isAdmin ? '可以先到「新闻源」检查配置，然后点击「立即轮询」抓取内容。' : '这里会展示抓取到的 Minecraft 新闻与版本动态。',
          isAdmin ? '<button class="btn btn-primary" data-action="poll">立即轮询</button>' : ''
        );
        list.querySelector('[data-action="poll"]')?.addEventListener('click', () => poll());
        pager.innerHTML = '';
        return;
      }
      list.innerHTML = `<div class="mcnews-grid">${records.map((item) => articleCard(item)).join('')}</div>`;
      pager.innerHTML = pagerHtml(s.page, data.total || records.length, s.size);
      pager.querySelectorAll('[data-page]').forEach((button) => {
        button.addEventListener('click', () => {
          const next = Number(button.dataset.page);
          if (!Number.isFinite(next) || next < 1) return;
          s.page = next;
          loadNews();
        });
      });
      list.querySelectorAll('[data-summary]').forEach((button) => {
        button.addEventListener('click', () => openSummaryModal(button.dataset.summary));
      });
      list.querySelectorAll('[data-article-card]').forEach((card) => {
        const openDetail = () => {
          location.hash = `#/plugin/mc-news?article=${encodeURIComponent(card.dataset.articleCard)}`;
        };
        card.addEventListener('click', (event) => {
          if (event.target.closest('button, a, input, label')) return;
          openDetail();
        });
        card.addEventListener('keydown', (event) => {
          if (event.target !== card) return;
          if (event.key !== 'Enter' && event.key !== ' ') return;
          event.preventDefault();
          openDetail();
        });
      });
      list.querySelectorAll('[data-push]').forEach((button) => {
        button.addEventListener('click', () => openPushDialog(button.dataset.push));
      });
      list.querySelectorAll('[data-delete]').forEach((button) => {
        button.addEventListener('click', () => deleteArticle(button.dataset.delete));
      });
    } catch (error) {
      const list = bodyEl.querySelector('[data-news-list]');
      if (list) list.innerHTML = emptyHtml('读取失败', error.message || '未知错误');
    }
  }

  function articleCard(item) {
    const body = item.aiSummary || item.summary || '暂无摘要';
    return `
      <article class="mcnews-card" data-article-card="${esc(item.id)}" tabindex="0">
        <div class="mcnews-card-body">
          <div class="mcnews-meta">
            <span>${esc(item.sourceName || '未知来源')}</span>
            ${item.category ? `<span class="mcnews-chip">${esc(item.category)}</span>` : ''}
            ${item.keywordCategory && item.keywordCategory !== item.category ? `<span class="mcnews-chip is-category">${esc(item.keywordCategory)}</span>` : ''}
            ${item.autoPush === false ? '<span class="mcnews-chip is-crawl">仅爬取</span>' : ''}
            ${stateBadge(item.pushState)}
          </div>
          <h3>${esc(item.title)}</h3>
          <p>${esc(body)}</p>
          <div class="mcnews-card-foot">
            <span>${fmt(item.publishedAt || item.discoveredAt)}</span>
            <div class="mcnews-card-actions">
              <button class="btn btn-ghost btn-sm" data-summary="${esc(item.id)}">摘要</button>
              ${item.url ? `<a class="btn btn-ghost btn-sm" href="${esc(item.url)}" target="_blank" rel="noopener">原文</a>` : ''}
              ${isAdmin ? `<button class="btn btn-ghost btn-sm" data-push="${esc(item.id)}">${item.pushState === 'ignored' ? '手动推送' : item.pushState === 'pushed' ? '再次推送' : '推送'}</button>` : ''}
              ${isAdmin ? `<button class="btn btn-ghost btn-sm mcnews-danger" data-delete="${esc(item.id)}">删除</button>` : ''}
            </div>
          </div>
        </div>
      </article>`;
  }

  function openSummaryModal(id) {
    const article = (state.news.data?.records || []).find((item) => item.id === id);
    let summary = article?.aiSummary || '';
    const content = document.createElement('div');
    content.className = 'mcnews-form';
    const render = () => {
      content.innerHTML = `
        <div class="mcnews-form-hint">${esc(article?.sourceName || '')} · ${esc(article?.title || '')}</div>
        ${summary
          ? `<div class="mcnews-ai-summary"><div class="mcnews-ai-summary-head">AI 摘要</div><div class="mcnews-ai-summary-body">${renderMarkdown(summary)}</div></div>`
          : '<div class="mcnews-tips">这条新闻还没有 AI 摘要。</div>'}
      `;
    };
    render();
    const actions = [];
    if (isAdmin) {
      actions.push({
        label: '重新生成摘要',
        className: 'btn-primary',
        onClick: async ({ button }) => {
          button.disabled = true;
          button.textContent = '生成中…';
          try {
            const result = await api.post(`${BASE}/admin/news/ai-summary`, { id });
            summary = result.summary || summary;
            if (article) article.aiSummary = summary;
            render();
            toast('AI 摘要已重新生成', 'success');
            await loadNews();
          } catch (error) {
            toast(error.message || '生成 AI 摘要失败', 'error');
          } finally {
            button.disabled = false;
            button.textContent = '重新生成摘要';
          }
          return false;
        },
      });
    }
    actions.push({ label: '关闭', className: 'btn-ghost' });
    ui.openModal({ title: 'AI 摘要', content, size: 'md', actions });
  }

  async function openPushDialog(id) {
    let options;
    try {
      options = await api.get(`${BASE}/admin/news/push-targets`);
    } catch (error) {
      toast(error.message || '读取目标失败', 'error');
      return;
    }
    const targets = options.targets || [];
    if (!targets.length) {
      toast('没有可用的推送目标，请先在「推送目标」中启用 Webhook', 'error');
      return;
    }
    const article = (state.news.data?.records || []).find((item) => item.id === id);
    const alreadyPushed = article?.pushState === 'pushed';
    const wasIgnored = article?.pushState === 'ignored';
    const content = document.createElement('div');
    content.className = 'mcnews-form';
    content.innerHTML = `
      ${wasIgnored ? '<div class="mcnews-tips is-warn">该新闻已被删除或忽略，本次手动推送会正常发送；后续轮询不会自动推送它。</div>' : ''}
      ${alreadyPushed ? '<div class="mcnews-tips is-warn">该新闻此前已推送过，继续操作会再次发送到所选目标。</div>' : ''}
      <p class="mcnews-form-hint">默认推送到全部可用目标；也可以只勾选部分 Webhook。同一地址的多个目标会被合并为一次投递。</p>
      <div class="mcnews-form-row">
        ${targets.map((target) => `
          <label class="mcnews-check">
            <input type="checkbox" value="${esc(target.id)}" checked>
            <span>${esc(target.name)} <small class="mcnews-form-hint">${esc(target.endpointLabel)}${target.mergedCount ? `（合并 ${target.mergedCount} 个重复目标）` : ''}</small></span>
          </label>`).join('')}
      </div>`;
    ui.openModal({
      title: wasIgnored ? '手动推送这条新闻' : alreadyPushed ? '再次推送这条新闻' : '推送这条新闻',
      content,
      size: 'sm',
      actions: [
        { label: '取消', className: 'btn-ghost' },
        {
          label: wasIgnored ? '手动推送' : alreadyPushed ? '再次推送' : '推送',
          className: 'btn-primary',
          onClick: async ({ button }) => {
            const targetIds = [...content.querySelectorAll('input[type=checkbox]:checked')].map((input) => input.value);
            if (!targetIds.length) {
              toast('请至少勾选一个目标', 'error');
              return false;
            }
            button.disabled = true;
            try {
              const result = await api.post(`${BASE}/admin/news/push`, { id, targetIds });
              const prefix = result.wasIgnored
                ? '该新闻已被忽略，本次已手动推送：'
                : result.alreadyPushed ? '该新闻此前已推送，已再次推送：' : '推送完成：';
              toast(`${prefix}成功 ${result.okCount}/${result.total}`, result.ok ? 'success' : 'error');
              await loadNews();
            } catch (error) {
              toast(error.message || '推送失败', 'error');
              button.disabled = false;
              return false;
            }
            return true;
          },
        },
      ],
    });
  }

  async function deleteArticle(id) {
    const article = (state.news.data?.records || []).find((item) => item.id === id);
    const content = document.createElement('div');
    content.className = 'mcnews-form';
    content.innerHTML = `
      <p class="mcnews-form-hint">删除后将移除「${esc(article?.title || id)}」，默认不再自动推送。</p>
      <label class="mcnews-check">
        <input type="checkbox" data-repush> 标记为未推送，下次轮询时自动重新推送
      </label>
      <span class="mcnews-form-hint">勾选后不会写入忽略名单，而是加入未送达队列；新闻源仍然包含该条时，下次轮询会尝试自动推送。</span>
    `;
    ui.openModal({
      title: '删除这条新闻',
      content,
      size: 'sm',
      actions: [
        { label: '取消', className: 'btn-ghost' },
        {
          label: '删除',
          className: 'btn-danger',
          onClick: async ({ button }) => {
            const repush = content.querySelector('[data-repush]')?.checked === true;
            button.disabled = true;
            try {
              await api.post(`${BASE}/admin/news/delete`, { id, repush });
              toast(repush ? '已删除并标记为未推送，下次轮询会重新推送' : '已删除', 'success');
              await loadNews();
            } catch (error) {
              toast(error.message || '删除失败', 'error');
              button.disabled = false;
              return false;
            }
            return true;
          },
        },
      ],
    });
  }

  // ---------------- 概览 ----------------

  async function renderOverview() {
    activeHost = bodyEl;
    const data = await api.get(`${BASE}/admin/overview`);
    state.overview = data;
    const poll = data.poll || {};
    bodyEl.innerHTML = `
      <div class="mcnews-stat-grid">
        <div class="mcnews-stat"><span>新闻源</span><strong>${data.enabledSources} / ${data.sources}</strong><small>启用 / 总数</small></div>
        <div class="mcnews-stat"><span>推送目标</span><strong>${data.enabledTargets} / ${data.targets}</strong><small>启用 / 总数</small></div>
        <div class="mcnews-stat"><span>动态缓存</span><strong>${data.cached}</strong><small>未送达 ${data.pending} 条</small></div>
        <div class="mcnews-stat"><span>去重记忆</span><strong>${data.seen}</strong><small>忽略 ${data.ignored} 条</small></div>
        <div class="mcnews-stat"><span>推送记录</span><strong>${data.logs}</strong><small>最近 1000 条</small></div>
      </div>
      <div class="mcnews-tips">
        <strong>轮询状态：</strong>${poll.enabled ? '已启用' : '已停用'} · 间隔 ${poll.pollIntervalMinutes || '—'} 分钟
        ${poll.polling
          ? ` · 正在轮询${poll.phaseLabel ? `（${esc(poll.phaseLabel)}）` : ''}`
          : poll.prefetching ? ' · 后台抓取正文' : ''}<br>
        上次轮询：${esc(poll.lastPollAtLabel || '从未轮询')}
        ${poll.nextPollAtLabel ? ` · 下次约 ${esc(poll.nextPollAtLabel)}` : ''}<br>
        上次摘要：${esc(poll.lastPollSummary || '暂无')}
      </div>
      <div class="mcnews-section">
        <div class="mcnews-section-head">
          <div><h2>快捷操作</h2><p>轮询、推送与缓存维护。</p></div>
        </div>
        <div class="mcnews-inline">
          <label class="mcnews-check" title="取消勾选后只更新新闻列表，不发送任何推送">
            <input type="checkbox" data-poll-push ${pollPush ? 'checked' : ''}> 抓取后推送
          </label>
          <button class="btn btn-primary" data-action="poll">立即轮询</button>
          <button class="btn btn-ghost" data-action="goto" data-target="sources">管理新闻源</button>
          <button class="btn btn-ghost" data-action="goto" data-target="targets">管理推送目标</button>
        </div>
      </div>
      <div class="mcnews-section">
        <div class="mcnews-section-head">
          <div><h2>最近推送</h2><p>仅展示最近 5 条记录。</p></div>
          <button class="btn btn-ghost btn-sm" data-action="goto" data-target="logs">查看全部</button>
        </div>
        ${recentLogsHtml(data.recentLogs || [])}
      </div>
    `;
    bodyEl.querySelectorAll('[data-action="poll"]').forEach((button) => button.addEventListener('click', () => poll()));
    bodyEl.querySelectorAll('[data-action="goto"]').forEach((button) => {
      button.addEventListener('click', () => {
        tab = button.dataset.target;
        root.querySelectorAll('[data-tab]').forEach((item) => item.classList.toggle('is-active', item.dataset.tab === tab));
        render();
      });
    });
  }

  function recentLogsHtml(records) {
    if (!records.length) return emptyHtml('还没有推送记录', '轮询或手动推送后会在这里留下记录。');
    return `
      <div class="mcnews-table-wrap">
        <table class="mcnews-table">
          <thead><tr><th>时间</th><th>模式</th><th>新闻</th><th>结果</th></tr></thead>
          <tbody>
            ${records.map((log) => `
              <tr>
                <td>${esc(log.createdAtLabel || fmt(log.createdAt))}</td>
                <td>${esc(MODE_LABELS[log.mode] || log.mode)}</td>
                <td class="mcnews-title-cell"><strong>${esc(log.title || '—')}</strong><small>${esc(log.sourceName || '')}</small></td>
                <td>${log.okCount === log.total ? `<span class="mcnews-state is-pushed">成功 ${log.okCount}/${log.total}</span>` : `<span class="mcnews-state is-failed">${log.okCount}/${log.total}</span>`}</td>
              </tr>`).join('')}
          </tbody>
        </table>
      </div>`;
  }

  // ---------------- 新闻源 ----------------

  async function renderSources() {
    activeHost = bodyEl;
    const data = await api.get(`${BASE}/admin/sources`);
    const records = data.records || [];
    bodyEl.innerHTML = `
      <div class="mcnews-section-head">
        <div><h2>新闻源</h2><p>内置源可编辑和停用，不可删除；自定义源最多 20 个。关键词规则按格编辑，支持包含、通配符、正则与排除。</p></div>
        <button class="btn btn-primary" data-action="add-source">新增新闻源</button>
      </div>
      ${records.length ? `
        <div class="mcnews-table-wrap">
          <table class="mcnews-table">
            <thead><tr><th>名称</th><th>类型</th><th>地址</th><th>关键词</th><th>状态</th><th>操作</th></tr></thead>
            <tbody>
              ${records.map((source) => `
                <tr>
                  <td><strong>${esc(source.name)}</strong>${source.builtin ? '<small class="mcnews-form-hint"> · 内置</small>' : ''}</td>
                  <td>${esc(SOURCE_TYPE_LABELS[source.type] || source.type)}</td>
                  <td><span class="mcnews-url" title="${esc(source.url)}">${esc(source.url)}</span></td>
                  <td>${keywordChips(source.keywords || [])}</td>
                  <td>${source.enabled ? '<span class="mcnews-state is-pushed">启用</span>' : '<span class="mcnews-state is-skipped">停用</span>'}</td>
                  <td>
                    <div class="mcnews-actions">
                      <button class="btn btn-ghost btn-sm" data-test="${esc(source.id)}">测试抓取</button>
                      <button class="btn btn-ghost btn-sm" data-edit="${esc(source.id)}">编辑</button>
                      ${source.builtin ? '' : `<button class="btn btn-ghost btn-sm mcnews-danger" data-del="${esc(source.id)}">删除</button>`}
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>
        </div>` : emptyHtml('还没有新闻源', '新增一个 mcnet 或 zendesk 新闻源开始抓取。')}
    `;
    bodyEl.querySelector('[data-action="add-source"]')?.addEventListener('click', () => openSourceDialog(null));
    bodyEl.querySelectorAll('[data-edit]').forEach((button) => {
      button.addEventListener('click', () => {
        const source = records.find((item) => item.id === button.dataset.edit);
        if (source) openSourceDialog(source);
      });
    });
    bodyEl.querySelectorAll('[data-test]').forEach((button) => {
      button.addEventListener('click', () => testSource(button.dataset.test, button));
    });
    bodyEl.querySelectorAll('[data-del]').forEach((button) => {
      button.addEventListener('click', async () => {
        const source = records.find((item) => item.id === button.dataset.del);
        const ok = await confirm({
          title: '删除新闻源',
          message: `确定删除「${source?.name || button.dataset.del}」？`,
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.del(`${BASE}/admin/sources?id=${encodeURIComponent(button.dataset.del)}`);
          toast('已删除', 'success');
          state.sources = null;
          state.categories = null;
          await renderSources();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
  }

  function keywordChips(keywords) {
    if (!keywords || !keywords.length) return '<span class="mcnews-form-hint">不过滤</span>';
    return `<div class="mcnews-rule-chips">${keywords.map((raw) => {
      const draft = parseKeywordDraft(raw);
      const check = checkKeywordDraft(draft);
      const className = !check.ok ? 'is-invalid' : draft.action === 'exclude' ? 'is-exclude' : '';
      const title = check.ok ? describeKeywordDraft(draft) : `规则填写有误：${check.error}`;
      return `<span class="mcnews-rule-chip ${className}" title="${esc(title)}">${esc(raw)}</span>`;
    }).join('')}</div>`;
  }

  function openSourceDialog(source) {
    let seq = 0;
    const rows = (source?.keywords?.length ? source.keywords : ['']).map((raw) => ({
      id: ++seq,
      ...parseKeywordDraft(raw),
    }));
    if (!rows.length) rows.push({ id: ++seq, ...emptyKeywordDraft() });

    const content = document.createElement('div');
    content.className = 'mcnews-form';
    content.innerHTML = `
      <div class="mcnews-form-row">
        <label>名称</label>
        <input type="text" data-field="name" maxlength="60" value="${esc(source?.name || '')}" placeholder="例如 Minecraft 官网新闻">
      </div>
      <div class="mcnews-form-row">
        <label>类型</label>
        <select data-field="type">${optionHtml(SOURCE_TYPES, source?.type || 'mcnet')}</select>
        <span class="mcnews-form-hint">mcnet 解析 minecraft.net 文章列表 JSON；zendesk 解析反馈隧道帮助中心文章 API。</span>
      </div>
      <div class="mcnews-form-row">
        <label>地址</label>
        <input type="text" data-field="url" value="${esc(source?.url || '')}" placeholder="https://...">
      </div>
      <div class="mcnews-form-row">
        <div class="mcnews-inline" style="justify-content:space-between">
          <label>关键词规则（可选，最多 ${MAX_KEYWORD_RULES} 格）</label>
          <button type="button" class="btn btn-ghost btn-sm" data-action="clear-rules">全部清空</button>
        </div>
        <span class="mcnews-form-hint">每格一个规则，默认「标题或摘要里出现这几个字就收录」。一格都不填就是全部收录，不过滤。</span>
        <div class="mcnews-rule-list" data-rule-list></div>
        <div class="mcnews-rule-actions">
          <button type="button" class="btn btn-ghost btn-sm" data-action="add-rule">添加一格</button>
          <div class="mcnews-rule-presets">
            <span class="mcnews-form-hint">常用规则：</span>
            ${KEYWORD_PRESETS.map((preset, index) => `<button type="button" data-preset="${index}" title="${esc(preset.description)}">${esc(preset.label)}</button>`).join('')}
          </div>
        </div>
        <div class="mcnews-form-hint" data-rule-summary></div>
        <details class="mcnews-rule-help">
          <summary>写法说明：包含 / 通配符 / 正则 / 排除</summary>
          <p>三个下拉就是这条规则的全部设置，保存后会拼成一行文字，所以列表里会看到 <code>title:re:^Version</code> 这类写法。</p>
          <p>· 选「排除」→ 行首加 <code>!</code>，命中就丢弃；选「标题」/「摘要」/「链接」→ 加 <code>title:</code> / <code>summary:</code> / <code>url:</code>；选「通配符」→ 加 <code>glob:</code>；选「正则」→ 加 <code>re:</code> 或写成 <code>/正则/标志</code>。</p>
          <p>· <strong>包含这几个字</strong>：里面出现这段文字就算命中，<code>.</code> <code>*</code> <code>^</code> 都只是普通字符。</p>
          <p>· <strong>通配符匹配</strong>：<code>*</code> 代表任意内容、<code>?</code> 代表一个字，如 <code>*Snapshot*</code>。</p>
          <p>· <strong>正则表达式</strong>：高级写法，写法有误时格子下方会直接报错。所有规则默认不区分大小写，想区分可在内容开头写 <code>(?-i)</code>。</p>
        </details>
      </div>
      <label class="mcnews-check"><input type="checkbox" data-field="enabled" ${source?.enabled !== false ? 'checked' : ''}> 启用该新闻源</label>
    `;

    const ruleList = content.querySelector('[data-rule-list]');
    const summary = content.querySelector('[data-rule-summary]');
    const checkOf = (row) => checkKeywordDraft(row);
    const invalidCount = () => rows.reduce((sum, row) => sum + (row.pattern.trim() && !checkOf(row).ok ? 1 : 0), 0);
    const filledRows = () => rows.filter((row) => row.pattern.trim().length > 0);

    function updateSummary() {
      const filled = filledRows();
      if (!filled.length) {
        summary.textContent = '还没有填写关键词，当前会收录全部内容。';
        summary.classList.remove('is-error');
        return;
      }
      const excludes = filled.filter((row) => row.action === 'exclude').length;
      const parts = [`已填 ${filled.length} 格`, `收录 ${filled.length - excludes} 条`];
      if (excludes) parts.push(`排除 ${excludes} 条`);
      const invalid = invalidCount();
      if (invalid) parts.push(`${invalid} 格填写有误`);
      summary.textContent = parts.join(' · ');
      summary.classList.toggle('is-error', invalid > 0);
    }

    function updateRowVisual(index) {
      const row = rows[index];
      const card = ruleList.querySelector(`.mcnews-rule-card[data-index="${index}"]`);
      if (!row || !card) return;
      const check = checkOf(row);
      card.classList.toggle('is-error', !check.ok);
      const descEl = card.querySelector(`[data-desc="${index}"]`);
      if (descEl) {
        const extra = !check.ok ? `｜${check.error}` : check.warning ? `｜${check.warning}` : '';
        descEl.textContent = describeKeywordDraft(row) + extra;
        descEl.classList.toggle('is-error', !check.ok);
        descEl.classList.toggle('is-warn', check.ok && Boolean(check.warning));
      }
      updateSummary();
    }

    function renderRules() {
      ruleList.innerHTML = rows.map((row, index) => {
        const check = checkOf(row);
        const extra = !check.ok ? `｜${check.error}` : check.warning ? `｜${check.warning}` : '';
        const placeholder = row.mode === 'wildcard' ? '如：*Snapshot*' : row.mode === 'regex' ? '如：Version\\s+\\d+' : '如：Snapshot';
        const flagInput = row.mode === 'regex'
          ? `<span>标志</span><input type="text" data-prop="flags" data-index="${index}" value="${esc(row.flags)}" placeholder="留空" maxlength="8">`
          : '';
        const metaRow = row.action === 'include' ? `
            <div class="mcnews-rule-meta">
              <label class="mcnews-rule-meta-field">
                <span>分类</span>
                <input type="text" data-prop="category" data-index="${index}" value="${esc(row.category || '')}" maxlength="20" placeholder="留空不分类">
              </label>
              <label class="mcnews-check"><input type="checkbox" data-prop="autoPush" data-index="${index}" ${row.autoPush !== false ? 'checked' : ''}> 自动推送</label>
              <span class="mcnews-form-hint">取消勾选则仅爬取，不自动推送</span>
            </div>` : '';
        return `
          <div class="mcnews-rule-card ${check.ok ? '' : 'is-error'}" data-index="${index}">
            <div class="mcnews-rule-head">
              <input type="text" data-prop="pattern" value="${esc(row.pattern)}" placeholder="${esc(placeholder)}" maxlength="${MAX_KEYWORD_PATTERN_LENGTH}">
              <button type="button" class="btn btn-ghost btn-sm mcnews-danger" data-action="remove-rule" data-index="${index}">删除</button>
            </div>
            <div class="mcnews-rule-ctrl">
              <select data-prop="action" data-index="${index}">${optionHtml(KEYWORD_ACTION_OPTIONS, row.action)}</select>
              <span>在</span>
              <select data-prop="scope" data-index="${index}">${optionHtml(KEYWORD_SCOPE_OPTIONS, row.scope)}</select>
              <span>里</span>
              <select data-prop="mode" data-index="${index}">${optionHtml(KEYWORD_MODE_OPTIONS, row.mode)}</select>
              ${flagInput}
            </div>
            ${metaRow}
            <div class="mcnews-rule-desc ${!check.ok ? 'is-error' : check.warning ? 'is-warn' : ''}" data-desc="${index}">${esc(describeKeywordDraft(row))}${esc(extra)}</div>
          </div>`;
      }).join('');
      updateSummary();
    }

    ruleList.addEventListener('input', (event) => {
      const input = event.target.closest('[data-prop]');
      if (!input) return;
      const card = input.closest('.mcnews-rule-card');
      const index = Number(card?.dataset.index);
      const row = rows[index];
      if (!row) return;
      const prop = input.dataset.prop;
      if (prop === 'pattern' || prop === 'flags' || prop === 'category') {
        row[prop] = input.value;
        updateRowVisual(index);
      }
    });
    ruleList.addEventListener('change', (event) => {
      const checkbox = event.target.closest('input[type=checkbox][data-prop="autoPush"]');
      if (checkbox) {
        const toggleIndex = Number(checkbox.dataset.index);
        const toggleRow = rows[toggleIndex];
        if (toggleRow) {
          toggleRow.autoPush = checkbox.checked;
          updateRowVisual(toggleIndex);
        }
        return;
      }
      const select = event.target.closest('select[data-prop]');
      if (!select) return;
      const index = Number(select.dataset.index);
      const row = rows[index];
      if (!row) return;
      row[select.dataset.prop] = select.value;
      if (select.dataset.prop === 'mode' || select.dataset.prop === 'action') renderRules();
      else updateRowVisual(index);
    });
    ruleList.addEventListener('click', (event) => {
      const button = event.target.closest('[data-action="remove-rule"]');
      if (!button) return;
      rows.splice(Number(button.dataset.index), 1);
      if (!rows.length) rows.push({ id: ++seq, ...emptyKeywordDraft() });
      renderRules();
    });

    content.querySelector('[data-action="add-rule"]')?.addEventListener('click', () => {
      if (rows.length >= MAX_KEYWORD_RULES) {
        toast(`最多只能填 ${MAX_KEYWORD_RULES} 格关键词`, 'error');
        return;
      }
      rows.push({ id: ++seq, ...emptyKeywordDraft() });
      renderRules();
    });
    content.querySelector('[data-action="clear-rules"]')?.addEventListener('click', () => {
      rows.splice(0, rows.length, { id: ++seq, ...emptyKeywordDraft() });
      renderRules();
    });
    content.querySelectorAll('[data-preset]').forEach((button) => {
      button.addEventListener('click', () => {
        if (rows.length >= MAX_KEYWORD_RULES) {
          toast(`最多只能填 ${MAX_KEYWORD_RULES} 格关键词`, 'error');
          return;
        }
        const preset = KEYWORD_PRESETS[Number(button.dataset.preset)];
        if (!preset) return;
        rows.push({ id: ++seq, ...emptyKeywordDraft(), ...preset.draft });
        renderRules();
      });
    });

    renderRules();

    ui.openModal({
      title: source ? '编辑新闻源' : '新增新闻源',
      content,
      size: 'md',
      actions: [
        { label: '取消', className: 'btn-ghost' },
        {
          label: '保存',
          className: 'btn-primary',
          onClick: async ({ button }) => {
            const field = (name) => content.querySelector(`[data-field="${name}"]`);
            const invalid = invalidCount();
            if (invalid > 0) {
              toast(`有 ${invalid} 格关键词填写有误，请按格子下方的提示修正后再保存`, 'error');
              return false;
            }
            const keywords = [...new Set(filledRows().map((row) => serializeKeywordDraft(row)))].filter(Boolean);
            const payload = {
              name: field('name').value.trim(),
              type: field('type').value,
              url: field('url').value.trim(),
              keywords,
              enabled: field('enabled').checked,
            };
            button.disabled = true;
            try {
              if (source) await api.put(`${BASE}/admin/sources`, { ...payload, id: source.id });
              else await api.post(`${BASE}/admin/sources`, payload);
              toast('新闻源已保存', 'success');
              state.sources = null;
              state.categories = null;
              await renderSources();
            } catch (error) {
              toast(error.message || '保存失败', 'error');
              button.disabled = false;
              return false;
            }
            return true;
          },
        },
      ],
    });
  }

  async function testSource(id, button) {
    button.disabled = true;
    button.textContent = '测试中…';
    try {
      const result = await api.post(`${BASE}/admin/sources/test?id=${encodeURIComponent(id)}`);
      const titles = (result.titles || []).map((item) => `<li><a href="${esc(item.url)}" target="_blank" rel="noopener">${esc(item.title)}</a></li>`).join('');
      const rules = (result.rules || []).map((rule) => {
        const draft = parseKeywordDraft(rule.rule);
        const label = checkKeywordDraft(draft).ok ? describeKeywordDraft(draft) : `规则有误：${rule.rule}`;
        return `<li>${esc(label)} · 命中 ${rule.hits}</li>`;
      }).join('');
      const invalid = (result.invalid || []).map((item) => `<li>${esc(item)}</li>`).join('');
      const content = document.createElement('div');
      content.className = 'mcnews-form';
      content.innerHTML = `
        <div class="mcnews-tips">
          抓取 ${result.beforeFilter} 条，收录 ${result.count} 条，排除 ${result.excluded} 条，未命中收录规则 ${result.rejected} 条，耗时 ${result.elapsedMs}ms。
        </div>
        <div class="mcnews-form-row">
          <label>前 5 条收录内容</label>
          ${titles ? `<ul class="mcnews-log-details">${titles}</ul>` : '<span class="mcnews-form-hint">没有收录任何内容。</span>'}
        </div>
        <div class="mcnews-form-row">
          <label>模板命中情况</label>
          ${rules ? `<ul class="mcnews-log-details">${rules}</ul>` : '<span class="mcnews-form-hint">未配置关键词模板。</span>'}
        </div>
        ${invalid ? `<div class="mcnews-form-row"><label>非法模板</label><ul class="mcnews-log-details">${invalid}</ul></div>` : ''}
      `;
      ui.openModal({ title: '测试抓取结果', content, size: 'md', actions: [{ label: '关闭', className: 'btn-primary' }] });
    } catch (error) {
      toast(error.message || '测试抓取失败', 'error');
    } finally {
      button.disabled = false;
      button.textContent = '测试抓取';
    }
  }

  // ---------------- 推送目标 ----------------

  async function renderTargets() {
    activeHost = bodyEl;
    const data = await api.get(`${BASE}/admin/targets`);
    const records = data.records || [];
    const localTarget = records.find((item) => item.localTest);
    const localUrl = localTarget?.webhookUrl || data.localWebhookUrl || '';
    bodyEl.innerHTML = `
      <div class="mcnews-section-head">
        <div><h2>全局推送目标</h2><p>新新闻会推送到所有启用的 Webhook；用户个人 Webhook 由用户在「我的 Webhook」中维护。</p></div>
        <button class="btn btn-primary" data-action="add-target">新增 Webhook</button>
      </div>
      <div class="mcnews-local-webhook">
        <div>
          <strong>本地测试 Webhook</strong>
          <p>推送写进插件内的接收器，不会发起 HTTP 回环；可在「查看接收记录」中直接检查推送内容。</p>
          <code>${esc(localUrl || '尚未配置')}</code>
        </div>
        <div class="mcnews-actions">
          ${localTarget
            ? '<button class="btn btn-ghost btn-sm" data-copy-local>复制地址</button>'
            : '<button class="btn btn-primary btn-sm" data-ensure-local>创建本地测试目标</button>'}
          <button class="btn btn-ghost btn-sm" data-inbox>查看接收记录</button>
        </div>
      </div>
      ${records.length ? `
        <div class="mcnews-table-wrap">
          <table class="mcnews-table">
            <thead><tr><th>名称</th><th>Webhook</th><th>Header</th><th>状态</th><th>操作</th></tr></thead>
            <tbody>
              ${records.map((target) => `
                <tr>
                  <td><strong>${esc(target.name)}</strong>${target.localTest ? ' <span class="mcnews-chip">本地测试</span>' : ''}</td>
                  <td><span class="mcnews-url" title="${esc(target.webhookUrl)}">${esc(target.webhookUrl)}</span></td>
                  <td>${(target.headers || []).length} 个</td>
                  <td>${target.enabled ? '<span class="mcnews-state is-pushed">启用</span>' : '<span class="mcnews-state is-skipped">停用</span>'}</td>
                  <td>
                    <div class="mcnews-actions">
                      <button class="btn btn-ghost btn-sm" data-test="${esc(target.id)}">测试</button>
                      <button class="btn btn-ghost btn-sm" data-edit="${esc(target.id)}">编辑</button>
                      <button class="btn btn-ghost btn-sm mcnews-danger" data-del="${esc(target.id)}">删除</button>
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>
        </div>` : emptyHtml('还没有推送目标', '本地测试目标会自动创建，也可以新增一个外部 Webhook 地址。')}
    `;
    bodyEl.querySelector('[data-action="add-target"]')?.addEventListener('click', () => openTargetDialog(null));
    bodyEl.querySelector('[data-copy-local]')?.addEventListener('click', async () => {
      if (!localUrl) return;
      if (ui.copyText) await ui.copyText(localUrl, '已复制本地测试地址');
      else toast(localUrl, 'info', 6000);
    });
    bodyEl.querySelector('[data-inbox]')?.addEventListener('click', () => openLocalInbox());
    bodyEl.querySelector('[data-ensure-local]')?.addEventListener('click', async () => {
      try {
        await api.post(`${BASE}/admin/dev/webhook/ensure`);
        toast('本地测试目标已创建', 'success');
        await renderTargets();
      } catch (error) {
        toast(error.message || '创建失败', 'error');
      }
    });
    bodyEl.querySelectorAll('[data-edit]').forEach((button) => {
      button.addEventListener('click', () => {
        const target = records.find((item) => item.id === button.dataset.edit);
        if (target) openTargetDialog(target);
      });
    });
    bodyEl.querySelectorAll('[data-test]').forEach((button) => {
      button.addEventListener('click', () => testTarget(button.dataset.test, button, false));
    });
    bodyEl.querySelectorAll('[data-del]').forEach((button) => {
      button.addEventListener('click', async () => {
        const target = records.find((item) => item.id === button.dataset.del);
        const ok = await confirm({
          title: '删除推送目标',
          message: `确定删除「${target?.name || button.dataset.del}」？`,
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.del(`${BASE}/admin/targets?id=${encodeURIComponent(button.dataset.del)}`);
          toast('已删除', 'success');
          await renderTargets();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
  }

  async function openLocalInbox() {
    const content = document.createElement('div');
    content.className = 'mcnews-form';
    async function load() {
      content.innerHTML = ui.loadingBlock ? ui.loadingBlock('正在读取接收记录…') : '<div class="plugin-loading">正在读取…</div>';
      try {
        const data = await api.get(`${BASE}/admin/dev/webhook`);
        const records = data.records || [];
        if (!records.length) {
          content.innerHTML = emptyHtml('还没有收到推送', '启用本地测试目标或手动 POST 到该地址后，这里会显示最近 50 条内容。');
          return;
        }
        content.innerHTML = `
          <div class="mcnews-form-hint">共 ${data.total} 条，最新在前。来源为插件内投递时会标记 target。</div>
          <div class="mcnews-inbox-list">
            ${records.map((entry) => `
              <div class="mcnews-inbox-entry">
                <strong>${esc(entry.title || '（无标题）')}</strong>
                <span class="mcnews-form-hint">${esc(entry.receivedAtLabel)} · ${esc(entry.event || '无事件')} · ${esc(entry.source || '')}</span>
                <details class="mcnews-inbox-details">
                  <summary>正文（点击展开）</summary>
                  <p>${esc(entry.content || '（空内容）')}</p>
                </details>
              </div>`).join('')}
          </div>`;
      } catch (error) {
        content.innerHTML = emptyHtml('读取接收记录失败', error.message || '未知错误');
      }
    }
    await load();
    ui.openModal({
      title: '本地测试接收记录',
      content,
      size: 'md',
      actions: [
        { label: '关闭', className: 'btn-ghost' },
        {
          label: '清空记录',
          className: 'btn-ghost mcnews-danger',
          onClick: async () => {
            try {
              await api.post(`${BASE}/admin/dev/webhook/clear`);
              toast('接收记录已清空', 'success');
              await load();
            } catch (error) {
              toast(error.message || '清空失败', 'error');
            }
            return false;
          },
        },
      ],
    });
  }

  function openTargetDialog(target) {
    const content = document.createElement('div');
    content.className = 'mcnews-form';
    content.innerHTML = `
      <div class="mcnews-form-row">
        <label>名称</label>
        <input type="text" data-field="name" maxlength="60" value="${esc(target?.name || '')}" placeholder="例如 社团群机器人">
      </div>
      <div class="mcnews-form-row">
        <label>Webhook 地址</label>
        <input type="text" data-field="webhookUrl" value="${esc(target?.webhookUrl || '')}" placeholder="https://...">
      </div>
      <div class="mcnews-form-row">
        <label>自定义 Header（一行一个，Key: Value，可留空）</label>
        <textarea data-field="headers" placeholder="Authorization: Bearer xxx">${esc(headersText(target?.headers))}</textarea>
      </div>
      <label class="mcnews-check"><input type="checkbox" data-field="enabled" ${target?.enabled !== false ? 'checked' : ''}> 启用该目标</label>
      <label class="mcnews-check"><input type="checkbox" data-field="markdown" ${target?.markdown !== false ? 'checked' : ''}> 标记内容为 Markdown（仅作为载荷提示）</label>
    `;
    ui.openModal({
      title: target ? '编辑推送目标' : '新增推送目标',
      content,
      size: 'md',
      actions: [
        { label: '取消', className: 'btn-ghost' },
        {
          label: '保存',
          className: 'btn-primary',
          onClick: async ({ button }) => {
            const field = (name) => content.querySelector(`[data-field="${name}"]`);
            const payload = {
              name: field('name').value.trim(),
              webhookUrl: field('webhookUrl').value.trim(),
              headers: parseHeaders(field('headers').value),
              enabled: field('enabled').checked,
              markdown: field('markdown').checked,
            };
            button.disabled = true;
            try {
              if (target) await api.put(`${BASE}/admin/targets`, { ...payload, id: target.id });
              else await api.post(`${BASE}/admin/targets`, payload);
              toast('推送目标已保存', 'success');
              await renderTargets();
            } catch (error) {
              toast(error.message || '保存失败', 'error');
              button.disabled = false;
              return false;
            }
            return true;
          },
        },
      ],
    });
  }

  async function testTarget(id, button, mine) {
    button.disabled = true;
    const original = button.textContent;
    button.textContent = '测试中…';
    try {
      const url = mine
        ? `${BASE}/me/webhooks/test?id=${encodeURIComponent(id)}`
        : `${BASE}/admin/targets/test?id=${encodeURIComponent(id)}`;
      const result = await api.post(url);
      toast(result.ok ? '测试推送成功' : `测试失败：${result.error || '未知错误'}`, result.ok ? 'success' : 'error');
    } catch (error) {
      toast(error.message || '测试失败', 'error');
    } finally {
      button.disabled = false;
      button.textContent = original;
    }
  }

  // ---------------- 推送设置 ----------------

  async function renderSettings() {
    activeHost = bodyEl;
    const [settings, template] = await Promise.all([
      api.get(`${BASE}/admin/settings`),
      api.get(`${BASE}/admin/template/variables`),
    ]);
    state.settings = settings;
    state.template = template;
    bodyEl.innerHTML = `
      <form class="mcnews-form mcnews-settings" data-settings-form>
        <div class="mcnews-tips">
          轮询间隔最短 5 分钟。AI 能力（摘要与正文翻译）需要 OpenAI 兼容的 Chat Completions 接口；不填地址或模型时自动回退官方摘要或正文原文。
        </div>
        <div class="mcnews-form-section">
          <div class="mcnews-section-head"><div><h2>轮询与缓存</h2><p>控制抓取频率、每轮处理量与动态列表长度。</p></div></div>
          <div class="mcnews-inline">
            <label class="mcnews-check"><input type="checkbox" data-field="enabled" ${settings.enabled !== false ? 'checked' : ''}> 启用定时轮询</label>
            <label class="mcnews-check"><input type="checkbox" data-field="pushOnFirstPoll" ${settings.pushOnFirstPoll ? 'checked' : ''}> 首次轮询也推送</label>
            <label class="mcnews-check"><input type="checkbox" data-field="botNotificationEnabled" ${settings.botNotificationEnabled !== false ? 'checked' : ''}> 推送时使用机器人通知</label>
          </div>
          <span class="mcnews-form-hint">机器人通知使用平台「通知管理 → 机器人通知」中已启用并订阅「MC 新闻推送通知」的渠道；自动轮询与动态页手动推送都会触发。</span>
          <div class="mcnews-form-grid is-3">
            <div class="mcnews-form-row">
              <label>轮询间隔（分钟）</label>
              <input type="number" min="5" max="1440" data-field="pollIntervalMinutes" value="${esc(settings.pollIntervalMinutes || 30)}">
            </div>
            <div class="mcnews-form-row">
              <label>动态缓存条数（5–200）</label>
              <input type="number" min="5" max="200" data-field="cacheSize" value="${esc(settings.cacheSize || 50)}">
            </div>
            <div class="mcnews-form-row">
              <label>每轮爬取条数（1–100）</label>
              <input type="number" min="1" max="100" data-field="pollCrawlLimit" value="${esc(settings.pollCrawlLimit || 20)}">
            </div>
          </div>
          <span class="mcnews-form-hint mcnews-crawl-hint">每轮爬取条数按动态去重后的新条目计数，同时作为每轮 AI 处理条数上限；新闻源本次返回不足时以源为准，不改变列表每页显示条数。</span>
        </div>
        <div class="mcnews-form-section">
          <div class="mcnews-section-head">
            <div><h2>AI 能力</h2><p>AI 摘要与正文翻译共用同一套接口、模型与提示词；关闭或调用失败时回退官方摘要或正文原文。</p></div>
            <div class="mcnews-inline">
              <button type="button" class="btn btn-ghost" data-action="ai-test">测试连接</button>
              <span class="mcnews-form-hint" data-ai-test-result></span>
            </div>
          </div>
          <div class="mcnews-inline">
            <label class="mcnews-check"><input type="checkbox" data-field="aiEnabled" ${settings.aiEnabled ? 'checked' : ''}> 启用 AI 能力</label>
            <label class="mcnews-check"><input type="checkbox" data-field="aiSummaryEnabled" ${settings.aiSummaryEnabled !== false ? 'checked' : ''}> 启用摘要能力</label>
            <label class="mcnews-check"><input type="checkbox" data-field="aiTranslationEnabled" ${settings.aiTranslationEnabled !== false ? 'checked' : ''}> 使用翻译能力</label>
          </div>
          <div class="mcnews-form-row">
            <label>接口地址</label>
            <input type="text" data-field="aiBaseUrl" value="${esc(settings.aiBaseUrl || '')}" placeholder="https://api.openai.com/v1">
            <span class="mcnews-form-hint">可填 base（自动补 /chat/completions），也可填完整的 /chat/completions 地址。使用 OpenCode Go 时填 <code>https://opencode.ai/inference/go/openai/v1</code>，插件会自动附加 <code>x-opencode-session</code>。</span>
          </div>
          <div class="mcnews-form-grid">
            <div class="mcnews-form-row">
              <label>API Key</label>
              <input type="password" data-field="aiApiKey" value="${esc(settings.aiApiKey || '')}" placeholder="留空表示不使用鉴权或清除">
            </div>
            <div class="mcnews-form-row">
              <label>模型</label>
              <input type="text" data-field="aiModel" value="${esc(settings.aiModel || '')}" placeholder="例如 gpt-4o-mini">
            </div>
          </div>
          <div class="mcnews-form-row">
            <label>摘要提示词</label>
            <textarea data-field="aiSystemPrompt" placeholder="${esc(settings.defaultAiPrompt || '')}">${esc(settings.aiSystemPrompt || '')}</textarea>
            <span class="mcnews-form-hint">留空使用内置默认摘要提示词。正文不再截取，完整交给 AI。</span>
          </div>
          <div class="mcnews-form-row">
            <label>翻译提示词</label>
            <textarea data-field="aiTranslationPrompt" placeholder="${esc(settings.defaultAiTranslationPrompt || '')}">${esc(settings.aiTranslationPrompt || '')}</textarea>
            <span class="mcnews-form-hint">留空使用内置默认翻译提示词。翻译结果会持久化，正文更新后才重新生成。</span>
          </div>
        </div>
        <div class="mcnews-form-section">
          <div class="mcnews-section-head"><div><h2>消息模板</h2><p>支持变量占位符，渲染后自动压缩多余空行。</p></div></div>
          <div class="mcnews-form-row">
            <label>推送正文模板</label>
            <textarea data-field="messageTemplate" style="min-height:180px">${esc(settings.messageTemplate || '')}</textarea>
            <span class="mcnews-form-hint">留空使用内置默认模板。</span>
            <div class="mcnews-vars">
              ${(template.variables || []).map((variable) => `<code data-var="{{${esc(variable.name)}}}" title="${esc(variable.description)}">{{${esc(variable.name)}}}</code>`).join('')}
            </div>
          </div>
          <div class="mcnews-form-row">
            <label>预览</label>
            <div class="mcnews-preview" data-preview>${esc(template.preview || '')}</div>
          </div>
        </div>
        <div class="mcnews-actions">
          <button class="btn btn-primary" type="submit">保存设置</button>
          <button class="btn btn-ghost" type="button" data-action="preview">重新预览模板</button>
        </div>
      </form>
    `;
    const form = bodyEl.querySelector('[data-settings-form]');
    form.querySelectorAll('[data-var]').forEach((code) => {
      code.addEventListener('click', () => {
        const textarea = form.querySelector('[data-field="messageTemplate"]');
        const token = code.dataset.var;
        const start = textarea.selectionStart || textarea.value.length;
        textarea.value = `${textarea.value.slice(0, start)}${token}${textarea.value.slice(textarea.selectionEnd || start)}`;
        textarea.focus();
        textarea.selectionStart = textarea.selectionEnd = start + token.length;
      });
    });
    form.querySelector('[data-action="preview"]')?.addEventListener('click', async (event) => {
      event.preventDefault();
      const textarea = form.querySelector('[data-field="messageTemplate"]');
      try {
        const result = await api.post(`${BASE}/admin/template/preview`, { template: textarea.value });
        form.querySelector('[data-preview]').textContent = result.preview || '';
      } catch (error) {
        toast(error.message || '预览失败', 'error');
      }
    });
    form.querySelector('[data-action="ai-test"]')?.addEventListener('click', async (event) => {
      event.preventDefault();
      const field = (name) => form.querySelector(`[data-field="${name}"]`);
      const button = event.currentTarget;
      const resultEl = form.querySelector('[data-ai-test-result]');
      const original = button.textContent;
      button.disabled = true;
      button.textContent = '测试中…';
      resultEl.textContent = '正在请求 AI 接口…';
      resultEl.classList.remove('is-error');
      try {
        const result = await api.post(`${BASE}/admin/ai/test`, {
          aiBaseUrl: field('aiBaseUrl').value.trim(),
          aiApiKey: field('aiApiKey').value,
          aiModel: field('aiModel').value.trim(),
          aiSystemPrompt: field('aiSystemPrompt').value,
        });
        if (result.ok) {
          const sample = String(result.sample || '').slice(0, 120);
          resultEl.textContent = `连接正常（${result.elapsedMs}ms）${sample ? `：${sample}` : ''}`;
          toast('AI 接口连接正常', 'success');
        } else {
          resultEl.textContent = `连接失败：${result.error || '未知错误'}`;
          resultEl.classList.add('is-error');
          toast(result.error || 'AI 接口连接失败', 'error');
        }
      } catch (error) {
        const message = error?.status === 404
          ? '当前运行的服务端插件尚未加载新版本，请在插件管理中重载或重新安装 mc-news.jar 后重试。'
          : (error.message || '未知错误');
        resultEl.textContent = `连接失败：${message}`;
        resultEl.classList.add('is-error');
        toast(message, 'error');
      } finally {
        button.disabled = false;
        button.textContent = original;
      }
    });
    form.addEventListener('submit', async (event) => {
      event.preventDefault();
      const field = (name) => form.querySelector(`[data-field="${name}"]`);
      const payload = {
        enabled: field('enabled').checked,
        pushOnFirstPoll: field('pushOnFirstPoll').checked,
        pollIntervalMinutes: Number(field('pollIntervalMinutes').value),
        cacheSize: Number(field('cacheSize').value),
        pollCrawlLimit: Number(field('pollCrawlLimit').value),
        botNotificationEnabled: field('botNotificationEnabled').checked,
        aiEnabled: field('aiEnabled').checked,
        aiSummaryEnabled: field('aiSummaryEnabled').checked,
        aiTranslationEnabled: field('aiTranslationEnabled').checked,
        aiBaseUrl: field('aiBaseUrl').value.trim(),
        aiApiKey: field('aiApiKey').value,
        aiModel: field('aiModel').value.trim(),
        aiSystemPrompt: field('aiSystemPrompt').value,
        aiTranslationPrompt: field('aiTranslationPrompt').value,
        messageTemplate: field('messageTemplate').value,
      };
      const button = form.querySelector('button[type="submit"]');
      button.disabled = true;
      try {
        await api.put(`${BASE}/admin/settings`, payload);
        toast('设置已保存', 'success');
        await renderSettings();
      } catch (error) {
        toast(error.message || '保存失败', 'error');
        button.disabled = false;
      }
    });
  }

  // ---------------- 推送记录 ----------------

  async function renderLogs() {
    activeHost = bodyEl;
    const s = state.logs;
    const data = await api.get(`${BASE}/admin/logs`, { page: s.page, size: s.size });
    s.data = data;
    const records = data.records || [];
    bodyEl.innerHTML = `
      <div class="mcnews-section-head">
        <div><h2>推送记录</h2><p>保留最近 1000 条；测试与手动推送也会记录。</p></div>
      </div>
      ${records.length ? `
        <div class="mcnews-table-wrap">
          <table class="mcnews-table">
            <thead><tr><th>时间</th><th>模式</th><th>新闻</th><th>结果</th><th>明细</th></tr></thead>
            <tbody>
              ${records.map((log) => `
                <tr>
                  <td>${esc(log.createdAtLabel || fmt(log.createdAt))}</td>
                  <td>${esc(MODE_LABELS[log.mode] || log.mode)}</td>
                  <td class="mcnews-title-cell"><strong>${esc(log.title || '—')}</strong><small>${esc(log.sourceName || '')}</small></td>
                  <td>${log.okCount === log.total ? `<span class="mcnews-state is-pushed">${log.okCount}/${log.total}</span>` : `<span class="mcnews-state is-failed">${log.okCount}/${log.total}</span>`}</td>
                  <td>
                    <details class="mcnews-log-details">
                      <summary>查看</summary>
                      <ul>
                        ${(log.results || []).map((result) => `<li>${esc(result.targetName || result.targetId)} · ${result.ok ? '成功' : `失败：${esc(result.error || '未知错误')}`}</li>`).join('') || '<li>无目标结果</li>'}
                      </ul>
                    </details>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>
        </div>
        <div data-logs-pager>${pagerHtml(s.page, data.total || records.length, s.size)}</div>` : emptyHtml('还没有推送记录', '轮询或手动推送后会在这里留下记录。')}
    `;
    const pager = bodyEl.querySelector('[data-logs-pager]');
    pager?.querySelectorAll('[data-page]').forEach((button) => {
      button.addEventListener('click', () => {
        const next = Number(button.dataset.page);
        if (!Number.isFinite(next) || next < 1) return;
        s.page = next;
        renderLogs();
      });
    });
  }

  // ---------------- 我的 Webhook ----------------

  async function renderWebhooks() {
    activeHost = bodyEl;
    if (!loggedIn) {
      bodyEl.innerHTML = emptyHtml('登录后管理个人 Webhook', '个人 Webhook 只接收新新闻推送，每个账号最多 5 个。', '<a class="btn btn-primary" href="#/login">去登录</a>');
      return;
    }
    const data = await api.get(`${BASE}/me/webhooks`);
    const records = data.webhooks || [];
    bodyEl.innerHTML = `
      <div class="mcnews-section-head">
        <div><h2>我的 Webhook</h2><p>已启用 ${records.filter((item) => item.enabled).length} 个，最多 ${data.maxWebhooks || 5} 个。与全局目标指向同一地址时会自动合并投递。</p></div>
        <button class="btn btn-primary" data-action="add-webhook" ${records.length >= (data.maxWebhooks || 5) ? 'disabled' : ''}>新增 Webhook</button>
      </div>
      ${records.length ? `
        <div class="mcnews-table-wrap">
          <table class="mcnews-table">
            <thead><tr><th>名称</th><th>Webhook</th><th>Header</th><th>状态</th><th>操作</th></tr></thead>
            <tbody>
              ${records.map((target) => `
                <tr>
                  <td><strong>${esc(target.name)}</strong></td>
                  <td><span class="mcnews-url" title="${esc(target.webhookUrl)}">${esc(target.webhookUrl)}</span></td>
                  <td>${(target.headers || []).length} 个</td>
                  <td>${target.enabled ? '<span class="mcnews-state is-pushed">启用</span>' : '<span class="mcnews-state is-skipped">停用</span>'}</td>
                  <td>
                    <div class="mcnews-actions">
                      <button class="btn btn-ghost btn-sm" data-test="${esc(target.id)}">测试</button>
                      <button class="btn btn-ghost btn-sm" data-edit="${esc(target.id)}">编辑</button>
                      <button class="btn btn-ghost btn-sm mcnews-danger" data-del="${esc(target.id)}">删除</button>
                    </div>
                  </td>
                </tr>`).join('')}
            </tbody>
          </table>
        </div>` : emptyHtml('还没有个人 Webhook', '新增一个 Webhook 地址，新新闻会同时推送给它。')}
    `;
    bodyEl.querySelector('[data-action="add-webhook"]')?.addEventListener('click', () => openWebhookDialog(null));
    bodyEl.querySelectorAll('[data-edit]').forEach((button) => {
      button.addEventListener('click', () => {
        const target = records.find((item) => item.id === button.dataset.edit);
        if (target) openWebhookDialog(target);
      });
    });
    bodyEl.querySelectorAll('[data-test]').forEach((button) => {
      button.addEventListener('click', () => testTarget(button.dataset.test, button, true));
    });
    bodyEl.querySelectorAll('[data-del]').forEach((button) => {
      button.addEventListener('click', async () => {
        const target = records.find((item) => item.id === button.dataset.del);
        const ok = await confirm({
          title: '删除个人 Webhook',
          message: `确定删除「${target?.name || button.dataset.del}」？`,
          confirmText: '删除',
          danger: true,
        });
        if (!ok) return;
        try {
          await api.del(`${BASE}/me/webhooks?id=${encodeURIComponent(button.dataset.del)}`);
          toast('已删除', 'success');
          await renderWebhooks();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      });
    });
  }

  function openWebhookDialog(target) {
    const content = document.createElement('div');
    content.className = 'mcnews-form';
    content.innerHTML = `
      <div class="mcnews-form-row">
        <label>名称</label>
        <input type="text" data-field="name" maxlength="60" value="${esc(target?.name || '')}" placeholder="例如 我的机器人">
      </div>
      <div class="mcnews-form-row">
        <label>Webhook 地址</label>
        <input type="text" data-field="url" value="${esc(target?.webhookUrl || '')}" placeholder="https://...">
      </div>
      <div class="mcnews-form-row">
        <label>自定义 Header（一行一个，Key: Value，可留空）</label>
        <textarea data-field="headers" placeholder="Authorization: Bearer xxx">${esc(headersText(target?.headers))}</textarea>
      </div>
      <label class="mcnews-check"><input type="checkbox" data-field="enabled" ${target?.enabled !== false ? 'checked' : ''}> 启用该 Webhook</label>
    `;
    ui.openModal({
      title: target ? '编辑个人 Webhook' : '新增个人 Webhook',
      content,
      size: 'md',
      actions: [
        { label: '取消', className: 'btn-ghost' },
        {
          label: '保存',
          className: 'btn-primary',
          onClick: async ({ button }) => {
            const field = (name) => content.querySelector(`[data-field="${name}"]`);
            const payload = {
              name: field('name').value.trim(),
              url: field('url').value.trim(),
              headers: parseHeaders(field('headers').value),
              enabled: field('enabled').checked,
            };
            button.disabled = true;
            try {
              if (target) await api.put(`${BASE}/me/webhooks`, { ...payload, id: target.id });
              else await api.post(`${BASE}/me/webhooks`, payload);
              toast('个人 Webhook 已保存', 'success');
              await renderWebhooks();
            } catch (error) {
              toast(error.message || '保存失败', 'error');
              button.disabled = false;
              return false;
            }
            return true;
          },
        },
      ],
    });
  }

  function injectStyle() {
    let style = document.getElementById('mcnews-style');
    if (!style) {
      style = document.createElement('style');
      style.id = 'mcnews-style';
      document.head.append(style);
    }
    style.textContent = STYLE;
  }

  await render();

  return () => {
    disposed = true;
    activeHost = null;
    stopPollWatcher();
  };
}
