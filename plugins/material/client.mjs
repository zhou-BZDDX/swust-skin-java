const API = '/plugins/material';
const ME = `${API}/me`;
const ADMIN = `${API}/admin`;

const TYPE_OPTIONS = [
  ['IMAGE', '图片'], ['DESIGN', '设计稿'], ['DOCUMENT', '文档'], ['SPREADSHEET', '表格'],
  ['PRESENTATION', '演示'], ['VIDEO', '视频'], ['AUDIO', '音频'], ['ARCHIVE', '压缩包'], ['OTHER', '其他'],
];
const VIS_LABELS = { PRIVATE: '仅自己可见', DEPT: '仅部门可见', PUBLIC: '公开' };
const VIS_OPTIONS = [['PRIVATE', '仅自己可见'], ['DEPT', '仅部门可见'], ['PUBLIC', '公开']];
const STATUS_LABELS = { ACTIVE: '正常', ARCHIVED: '已归档' };
const ICONS = { IMAGE: 'image', DESIGN: 'edit', DOCUMENT: 'file', VIDEO: 'play', AUDIO: 'play', SPREADSHEET: 'file', PRESENTATION: 'file', ARCHIVE: 'layers', OTHER: 'file' };
const PAGE_SIZES = [12, 24, 48, 96];

const STYLE = `
.mat-tabs { display: inline-flex; gap: 6px; padding: 4px; border-radius: 999px; background: var(--paper); border: 1px solid var(--line); }
.mat-tabs .chip { border: 0; background: transparent; cursor: pointer; }
.mat-tabs .chip.is-active { background: var(--navy); color: #fff; }
.mat-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-bottom: 16px; }
.mat-toolbar-left, .mat-toolbar-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mat-input, .mat-select, .mat-textarea { border: 1px solid var(--line); border-radius: 9px; background: #fff; padding: 8px 11px; font-size: 12.5px; color: var(--text); }
.mat-input:focus, .mat-select:focus, .mat-textarea:focus { outline: 2px solid rgba(44,76,102,.18); border-color: var(--line-strong); }
.mat-search { min-width: 190px; max-width: 300px; }
.mat-layout { display: grid; grid-template-columns: 220px minmax(0, 1fr); gap: 18px; align-items: start; }
.mat-sidebar { padding: 14px; border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.86); display: flex; flex-direction: column; gap: 6px; max-height: calc(100vh - 190px); overflow: auto; position: sticky; top: 16px; }
.mat-sidebar h3 { font-size: 10.5px; letter-spacing: .1em; text-transform: uppercase; color: var(--muted); margin: 6px 4px; }
.mat-cat { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding: 7px 10px; border-radius: 8px; border: 0; background: transparent; color: var(--muted); font-size: 12px; cursor: pointer; text-align: left; }
.mat-cat:hover { background: var(--paper); color: var(--navy); }
.mat-cat.is-active { background: rgba(44,76,102,.1); color: var(--navy); font-weight: 600; }
.mat-cat span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mat-cat small { background: var(--paper); border-radius: 999px; padding: 1px 7px; font-size: 10px; color: var(--muted); flex-shrink: 0; }
.mat-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 14px; }
.mat-card { display: flex; flex-direction: column; border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.9); overflow: hidden; cursor: pointer; transition: transform .16s ease, box-shadow .16s ease; }
.mat-card:hover { transform: translateY(-2px); box-shadow: var(--shadow); }
.mat-cover { position: relative; aspect-ratio: 4 / 3; background: var(--paper); display: flex; align-items: center; justify-content: center; overflow: hidden; }
.mat-cover img { width: 100%; height: 100%; object-fit: cover; display: block; }
.mat-cover-icon { color: var(--muted); display: flex; align-items: center; justify-content: center; }
.mat-cover-icon svg { width: 38px; height: 38px; }
.mat-card-badge { position: absolute; top: 8px; left: 8px; padding: 2px 8px; border-radius: 999px; background: rgba(29,59,82,.82); color: #fff; font-size: 10px; }
.mat-card-body { padding: 11px 12px 12px; display: flex; flex-direction: column; gap: 6px; }
.mat-card-body h3 { font-size: 13px; color: var(--navy); font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mat-card-meta { font-size: 11px; color: var(--muted); display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.mat-chips { display: flex; flex-wrap: wrap; gap: 5px; }
.mat-chip { display: inline-flex; align-items: center; gap: 4px; padding: 2px 8px; border-radius: 999px; border: 1px solid var(--line); background: var(--paper); color: var(--muted); font-size: 10px; white-space: nowrap; }
.mat-chip.is-strong { background: rgba(44,76,102,.1); color: var(--navy); border-color: transparent; }
.mat-chip.is-warn { background: rgba(232,201,122,.18); color: #8a6420; border-color: rgba(207,170,85,.35); }
.mat-chip.is-ok { background: rgba(60,122,91,.1); color: var(--success); border-color: rgba(60,122,91,.25); }
.mat-chip.is-danger { background: rgba(180,75,75,.08); color: var(--danger); border-color: rgba(180,75,75,.25); }
.mat-panel { padding: 18px 20px; border-radius: var(--radius); border: 1px solid var(--line); background: rgba(255,255,255,.86); margin-bottom: 16px; }
.mat-panel-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 12px; }
.mat-panel-head h2 { font-family: var(--font-display); font-size: 20px; color: var(--navy); }
.mat-panel-head p { font-size: 11.5px; color: var(--muted); margin-top: 3px; }
.mat-table-wrap { overflow: auto; border-radius: 12px; border: 1px solid var(--line); }
.mat-table { width: 100%; border-collapse: collapse; font-size: 12px; min-width: 660px; }
.mat-table th { text-align: left; padding: 9px 11px; background: var(--paper); color: var(--muted); font-size: 10px; letter-spacing: .07em; text-transform: uppercase; white-space: nowrap; }
.mat-table td { padding: 9px 11px; border-top: 1px solid var(--line); vertical-align: middle; }
.mat-table tr:hover td { background: rgba(156,195,230,.07); }
.mat-table input[type="checkbox"] { width: 14px; height: 14px; accent-color: var(--navy); }
.mat-actions { display: flex; gap: 5px; flex-wrap: wrap; }
.mat-actions .btn, .mat-btn-sm { height: 27px; padding: 0 9px; font-size: 11px; display: inline-flex; align-items: center; justify-content: center; gap: 4px; border-radius: 7px; cursor: pointer; }
.mat-pager { display: flex; align-items: center; justify-content: center; gap: 10px; margin-top: 16px; font-size: 12px; color: var(--muted); flex-wrap: wrap; }
.mat-empty { padding: 50px 20px; text-align: center; border-radius: var(--radius); border: 1px dashed var(--line-strong); background: rgba(255,255,255,.6); color: var(--muted); }
.mat-empty h3 { font-family: var(--font-display); font-size: 20px; color: var(--navy); margin-bottom: 6px; }
.mat-detail-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.mat-detail-title { display: flex; flex-direction: column; gap: 6px; }
.mat-detail-title h2 { font-family: var(--font-display); font-size: 26px; color: var(--navy); word-break: break-all; }
.mat-info-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(150px, 1fr)); gap: 10px; }
.mat-info-item { padding: 9px 11px; border-radius: 9px; border: 1px solid var(--line); background: #fff; display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.mat-info-item span { font-size: 10px; color: var(--muted); letter-spacing: .04em; }
.mat-info-item strong { font-size: 12.5px; color: var(--navy); font-weight: 600; overflow-wrap: anywhere; }
.mat-preview-box { min-height: 180px; border-radius: 12px; border: 1px solid var(--line); background: var(--paper); display: flex; align-items: center; justify-content: center; overflow: hidden; }
.mat-preview-box img, .mat-preview-box video { max-width: 100%; max-height: 62vh; object-fit: contain; display: block; }
.mat-preview-box iframe { width: 100%; height: 62vh; border: 0; background: #fff; }
.mat-preview-box audio { width: min(560px, 92%); }
.mat-preview-view { width: 100%; height: 100%; display: flex; flex-direction: column; gap: 10px; padding: 10px; box-sizing: border-box; min-height: 0; }
.mat-preview-main { flex: 1; min-height: 0; display: flex; align-items: center; justify-content: center; width: 100%; overflow: hidden; }
.mat-preview-main img, .mat-preview-main video { max-width: 100%; max-height: 56vh; object-fit: contain; }
.mat-preview-main audio { width: min(560px, 92%); }
.mat-preview-main iframe, .mat-preview-main .mat-office-frame { width: 100%; height: 56vh; border: 1px solid var(--line); border-radius: 10px; background: #fff; }
.mat-preview-main .mat-office-content { width: 100%; min-height: 0; flex: 1; }
.mat-preview-main .mat-pdf-preview, .mat-preview-main .mat-docx-preview, .mat-preview-main .mat-pptx-preview { width: 100%; max-height: 56vh; }
.mat-preview-main .mat-xlsx-preview { width: 100%; }
.mat-preview-main .mat-xlsx-body { max-height: 48vh; }
.mat-preview-bar { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; padding: 8px 11px; border-radius: 10px; background: var(--paper); border: 1px dashed var(--line); font-size: 11.5px; color: var(--muted); }
.mat-preview-bar-text { min-width: 0; }
.mat-preview-bar .mat-preview-actions { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
.mat-preview-view:fullscreen { width: 100vw; height: 100vh; background: var(--paper); padding: 12px; }
.mat-preview-view:fullscreen .mat-preview-bar { display: none !important; }
.mat-preview-view:fullscreen .mat-preview-main { height: calc(100vh - 24px); }
.mat-preview-view:fullscreen .mat-preview-main img,
.mat-preview-view:fullscreen .mat-preview-main video { max-height: calc(100vh - 24px); }
.mat-preview-view:fullscreen .mat-preview-main iframe,
.mat-preview-view:fullscreen .mat-preview-main .mat-office-frame { height: calc(100vh - 24px); }
.mat-preview-view:fullscreen .mat-preview-main .mat-pdf-preview,
.mat-preview-view:fullscreen .mat-preview-main .mat-docx-preview,
.mat-preview-view:fullscreen .mat-preview-main .mat-pptx-preview { max-height: calc(100vh - 24px); }
.mat-preview-view:fullscreen .mat-preview-main .mat-xlsx-body { max-height: calc(100vh - 80px); }
.mat-office-preview { width: 100%; display: flex; flex-direction: column; gap: 10px; padding: 10px; box-sizing: border-box; }
.mat-office-frame { width: 100%; height: 60vh; border: 1px solid var(--line); border-radius: 10px; background: #fff; }
.mat-office-content { width: 100%; min-height: 140px; display: flex; flex-direction: column; gap: 10px; }
.mat-office-fallback { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; padding: 8px 11px; border-radius: 10px; background: var(--paper); border: 1px dashed var(--line); font-size: 11.5px; color: var(--muted); }
.mat-office-fallback .mat-preview-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.mat-preview-toolbar { display: flex; justify-content: flex-end; gap: 8px; margin-top: 10px; flex-wrap: wrap; }
.mat-preview-toolbar .btn { height: 28px; padding: 0 10px; font-size: 11px; display: inline-flex; align-items: center; gap: 5px; }
.mat-preview-box:fullscreen { width: 100vw; height: 100vh; max-height: none; border-radius: 0; background: var(--paper); }
.mat-preview-box:fullscreen img, .mat-preview-box:fullscreen video { max-height: 100vh; }
.mat-preview-box:fullscreen iframe { height: 100vh; }
.mat-preview-box:fullscreen .mat-office-preview { height: 100%; overflow: auto; }
.mat-preview-box:fullscreen .mat-office-frame { height: calc(100vh - 130px); }
.mat-preview-box:fullscreen .mat-pdf-preview,
.mat-preview-box:fullscreen .mat-docx-preview,
.mat-preview-box:fullscreen .mat-pptx-preview { max-height: calc(100vh - 110px); }
.mat-preview-box:fullscreen .mat-xlsx-body { max-height: calc(100vh - 160px); }
.mat-dialog:fullscreen { width: 100vw; height: 100vh; max-height: none; border-radius: 0; display: flex; flex-direction: column; overflow: hidden; }
.mat-dialog:fullscreen .mat-dialog-body { flex: 1; min-height: 0; overflow: auto; }
.mat-dialog:fullscreen [data-modal-preview] { flex: 1; min-height: 0; }
.mat-dialog:fullscreen [data-modal-preview] iframe { height: calc(100vh - 200px); }
.mat-dialog:fullscreen [data-modal-preview] .mat-office-frame { height: calc(100vh - 230px); }
.mat-pdf-preview { display: flex; flex-direction: column; align-items: center; gap: 10px; max-height: 62vh; overflow: auto; padding: 10px; background: #e9eef4; border-radius: 10px; }
.mat-pdf-preview canvas { width: 100%; max-width: 820px; height: auto; background: #fff; box-shadow: 0 2px 10px rgba(0,0,0,.08); border-radius: 4px; display: block; }
.mat-docx-preview { background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 22px 26px; max-height: 62vh; overflow: auto; font-size: 13px; line-height: 1.85; color: var(--text); }
.mat-docx-preview h1, .mat-docx-preview h2, .mat-docx-preview h3, .mat-docx-preview h4 { color: var(--navy); margin: 14px 0 8px; line-height: 1.4; }
.mat-docx-preview h1 { font-size: 21px; } .mat-docx-preview h2 { font-size: 18px; } .mat-docx-preview h3 { font-size: 15px; }
.mat-docx-preview p { margin: 6px 0; } .mat-docx-preview img { max-width: 100%; height: auto; }
.mat-docx-preview table { border-collapse: collapse; width: 100%; margin: 10px 0; font-size: 12px; }
.mat-docx-preview td, .mat-docx-preview th { border: 1px solid var(--line); padding: 6px 8px; vertical-align: top; }
.mat-docx-preview ul, .mat-docx-preview ol { padding-left: 22px; margin: 6px 0; }
.mat-docx-preview a { color: var(--navy); }
.mat-xlsx-preview { background: #fff; border: 1px solid var(--line); border-radius: 10px; overflow: hidden; }
.mat-xlsx-tabs { display: flex; gap: 6px; padding: 8px 10px; background: var(--paper); border-bottom: 1px solid var(--line); overflow: auto; }
.mat-xlsx-tab { border: 1px solid transparent; background: transparent; padding: 4px 10px; border-radius: 8px; font-size: 11.5px; color: var(--muted); cursor: pointer; white-space: nowrap; font-family: inherit; }
.mat-xlsx-tab.is-active { background: #fff; border-color: var(--line); color: var(--navy); font-weight: 600; }
.mat-xlsx-body { max-height: 56vh; overflow: auto; padding: 4px; }
.mat-xlsx-body table { border-collapse: collapse; font-size: 11.5px; }
.mat-xlsx-body td, .mat-xlsx-body th { border: 1px solid var(--line); padding: 4px 7px; min-width: 58px; white-space: nowrap; color: var(--text); }
.mat-xlsx-body tr:first-child td { background: var(--paper); font-weight: 600; color: var(--navy); }
.mat-pptx-preview { display: flex; flex-direction: column; gap: 12px; max-height: 62vh; overflow: auto; padding: 10px; background: #e9eef4; border-radius: 10px; }
.mat-pptx-slide { background: #fff; border-radius: 10px; padding: 15px 18px; box-shadow: 0 2px 10px rgba(0,0,0,.06); }
.mat-pptx-slide h4 { font-size: 11px; color: var(--muted); margin: 0 0 8px; font-weight: 600; letter-spacing: .04em; }
.mat-pptx-text { font-size: 13px; line-height: 1.8; color: var(--text); white-space: pre-wrap; word-break: break-word; margin: 0; font-family: inherit; }
.mat-pptx-images { display: grid; grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 8px; margin-top: 10px; }
.mat-pptx-images img { width: 100%; height: auto; border-radius: 8px; border: 1px solid var(--line); background: #fff; }
.mat-preview-loading-note { font-size: 11.5px; color: var(--muted); }
.mat-text-preview { margin: 0; padding: 14px; width: 100%; max-height: 62vh; overflow: auto; font-family: var(--font-mono); font-size: 11.5px; line-height: 1.7; white-space: pre-wrap; word-break: break-word; background: #fff; }
.mat-preview-empty { padding: 34px 20px; text-align: center; color: var(--muted); font-size: 12.5px; display: flex; flex-direction: column; gap: 12px; align-items: center; }
.mat-item-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; padding: 10px 12px; border: 1px solid var(--line); border-radius: 10px; background: #fff; }
.mat-item-row + .mat-item-row { margin-top: 8px; }
.mat-item-main { display: flex; align-items: center; gap: 10px; min-width: 0; flex: 1; }
.mat-item-icon { width: 34px; height: 34px; border-radius: 9px; background: var(--paper); color: var(--navy); display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.mat-item-meta { min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.mat-item-meta strong { font-size: 12.5px; color: var(--navy); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mat-item-meta span { font-size: 10.5px; color: var(--muted); }
.mat-subtable { margin-top: 8px; padding: 8px 10px; border-radius: 10px; background: var(--paper); }
.mat-overlay { position: fixed; inset: 0; z-index: 1500; display: flex; align-items: center; justify-content: center; padding: 22px; background: rgba(9,21,34,.45); backdrop-filter: blur(3px); }
.mat-dialog { width: min(720px, 100%); max-height: min(88vh, 920px); overflow: auto; border-radius: var(--radius-lg, 16px); background: #fff; box-shadow: var(--shadow-lg); }
.mat-dialog.is-wide { width: min(960px, 100%); }
.mat-dialog-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 16px 20px 12px; border-bottom: 1px solid var(--line); position: sticky; top: 0; background: #fff; z-index: 1; }
.mat-dialog-head h2 { font-family: var(--font-display); font-size: 21px; color: var(--navy); }
.mat-icon-btn { width: 30px; height: 30px; border-radius: 8px; border: 1px solid var(--line); background: #fff; color: var(--muted); cursor: pointer; font-size: 16px; line-height: 1; }
.mat-dialog-body { padding: 16px 20px 22px; display: flex; flex-direction: column; gap: 14px; }
.mat-field { display: flex; flex-direction: column; gap: 5px; min-width: 0; }
.mat-field > span { font-size: 11px; font-weight: 600; color: var(--muted); }
.mat-field > input, .mat-field > select, .mat-field > textarea, .mat-field .mat-inline-add input, .mat-field .mat-textarea { width: 100%; box-sizing: border-box; }
.mat-field input[type="checkbox"], .mat-field input[type="radio"] { width: 15px; height: 15px; min-height: 0; padding: 0; border: 0; background: transparent; box-shadow: none; flex: 0 0 auto; accent-color: var(--navy); }
.mat-textarea { min-height: 76px; resize: vertical; }
.mat-form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.mat-field.is-wide { grid-column: 1 / -1; }
.mat-dialog-actions { display: flex; justify-content: flex-end; gap: 8px; flex-wrap: wrap; }
.mat-picker { display: grid; grid-template-columns: repeat(auto-fill, minmax(118px, 1fr)); gap: 8px; padding: 10px; border: 1px solid var(--line); border-radius: 12px; background: var(--paper); max-height: 190px; overflow: auto; }
.mat-pick { display: flex; align-items: center; gap: 7px; padding: 8px 10px; border-radius: 10px; border: 1px solid var(--line); background: #fff; font-size: 12px; color: var(--text); cursor: pointer; min-width: 0; white-space: nowrap; }
.mat-pick > .name { overflow: hidden; text-overflow: ellipsis; min-width: 0; flex: 1; }
.mat-pick input { width: 15px; height: 15px; margin: 0; accent-color: var(--navy); flex: 0 0 auto; }
.mat-pick.is-on { border-color: var(--navy); background: rgba(44,76,102,.08); color: var(--navy); font-weight: 600; }
.mat-pick.is-dept { border-color: rgba(207,170,85,.55); background: #fffbf2; }
.mat-pick.is-dept.is-on { border-color: #b08328; background: rgba(232,201,122,.24); color: #6f4f17; }
.mat-pick.is-private { border-color: rgba(180,75,75,.45); background: #fff6f6; }
.mat-pick.is-private.is-on { border-color: var(--danger); background: rgba(180,75,75,.12); color: var(--danger); }
.mat-pick-add { justify-content: center; border-style: dashed; background: transparent; color: var(--muted); font-family: inherit; font-weight: 500; }
.mat-pick-add:hover { border-color: var(--navy); color: var(--navy); background: rgba(44,76,102,.04); }
.mat [hidden], .mat-overlay [hidden] { display: none !important; }
.mat-upload-panel { display: flex; flex-direction: column; gap: 14px; }
.mat-drop { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 7px; padding: 24px 18px; border: 1.5px dashed var(--line-strong); border-radius: 14px; background: var(--paper); color: var(--muted); cursor: pointer; text-align: center; transition: border-color .16s ease, background .16s ease, color .16s ease; }
.mat-drop:hover, .mat-drop.is-drag { border-color: var(--navy); background: rgba(44,76,102,.06); color: var(--navy); }
.mat-drop.has-file { border-style: solid; border-color: rgba(60,122,91,.45); background: rgba(60,122,91,.06); }
.mat-drop-icon { width: 42px; height: 42px; border-radius: 12px; background: #fff; display: flex; align-items: center; justify-content: center; color: var(--navy); border: 1px solid var(--line); }
.mat-drop strong { font-size: 13px; color: var(--navy); font-weight: 600; overflow-wrap: anywhere; }
.mat-drop small { font-size: 11px; color: var(--muted); }
.mat-composite-tip { padding: 18px; border-radius: 12px; border: 1px dashed var(--line-strong); background: var(--paper); font-size: 12px; color: var(--muted); line-height: 1.8; }
.mat-composite-tip strong { color: var(--navy); }
.mat-section-title { display: flex; align-items: center; justify-content: space-between; gap: 8px; font-size: 11px; font-weight: 600; color: var(--muted); }
.mat-section-title em { font-style: normal; color: var(--navy); font-weight: 700; }
.mat-upload-note { padding: 9px 11px; border-radius: 10px; background: var(--paper); border: 1px dashed var(--line); font-size: 11.5px; color: var(--muted); line-height: 1.7; }
.mat-filepick { display: flex; align-items: center; gap: 10px; padding: 10px 12px; border: 1px dashed var(--line-strong); border-radius: 11px; background: var(--paper); cursor: pointer; transition: border-color .16s ease, background .16s ease; min-width: 0; }
.mat-filepick:hover { border-color: var(--navy); background: rgba(44,76,102,.05); }
.mat-filepick.has-file { border-style: solid; border-color: rgba(60,122,91,.45); background: rgba(60,122,91,.06); }
.mat-filepick-icon { width: 32px; height: 32px; border-radius: 9px; background: #fff; border: 1px solid var(--line); display: flex; align-items: center; justify-content: center; color: var(--navy); flex-shrink: 0; }
.mat-filepick-text { display: flex; flex-direction: column; gap: 2px; min-width: 0; flex: 1; }
.mat-filepick-text strong { font-size: 12.5px; color: var(--navy); font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.mat-filepick-text small { font-size: 10.5px; color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.mat-filepick-btn { padding: 5px 10px; border-radius: 8px; border: 1px solid var(--line); background: #fff; color: var(--navy); font-size: 11px; font-weight: 600; flex-shrink: 0; }
.mat-filepick:hover .mat-filepick-btn { border-color: var(--navy); }
.mat-preview-empty .mat-actions, .mat-preview-empty .mat-preview-actions { display: flex; gap: 8px; flex-wrap: wrap; justify-content: center; }
.mat-inline-add { display: flex; gap: 8px; }
.mat-inline-add input { flex: 1; min-width: 0; }
.mat-note { font-size: 11.5px; color: var(--muted); line-height: 1.7; }
.mat-progress { font-size: 12px; color: var(--navy); padding: 10px 12px; border-radius: 9px; background: var(--paper); }
.mat-failures { margin: 0; padding-left: 18px; font-size: 11.5px; color: var(--danger); line-height: 1.8; }
.mat-share-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; padding: 9px 11px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 11.5px; }
.mat-share-row + .mat-share-row { margin-top: 7px; }
.mat-share-form { display: grid; grid-template-columns: 150px minmax(0, 1fr) auto; gap: 8px; margin-bottom: 10px; }
.mat-check-row { display: flex; align-items: center; gap: 7px; padding: 6px 9px; border: 1px solid var(--line); border-radius: 9px; background: #fff; font-size: 12px; }
.mat-check-row input { width: 15px; height: 15px; accent-color: var(--navy); }
.mat-dept-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(160px, 1fr)); gap: 7px; }
.mat-subtabs { display: flex; gap: 6px; margin-bottom: 14px; flex-wrap: wrap; }
.mat-batch-bar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 12px; color: var(--muted); margin-bottom: 12px; padding: 9px 11px; border-radius: 10px; background: var(--paper); }
.mat-loading { padding: 40px; text-align: center; color: var(--muted); font-size: 12.5px; }
@media (max-width: 820px) {
  .mat-layout { grid-template-columns: 1fr; }
  .mat-sidebar { position: static; flex-direction: row; flex-wrap: wrap; max-height: none; }
  .mat-sidebar h3 { width: 100%; margin-bottom: 0; }
  .mat-form-grid { grid-template-columns: 1fr; }
  .mat-share-form { grid-template-columns: 1fr; }
}
`;

function injectStyle() {
  if (document.getElementById('material-plugin-style')) return;
  const style = document.createElement('style');
  style.id = 'material-plugin-style';
  style.textContent = STYLE;
  document.head.append(style);
}

export async function mount(root, ctx) {
  const { api, user, toast, confirm, escapeHtml: esc, icon, formatDate, query } = ctx;
  const isAdmin = Boolean(user?.isAdmin);

  injectStyle();

  const modals = [];
  let disposed = false;

  const state = {
    tab: query?.tab === 'admin' && isAdmin ? 'admin' : 'library',
    adminSub: query?.tab === 'categories' && isAdmin ? 'categories' : 'materials',
    view: 'list',
    lib: { scope: 'all', keyword: '', type: '', categoryId: '', page: 1, size: 24, data: null, loading: true },
    admin: {
      keyword: '', type: '', categoryId: '', status: '', owner: '', page: 1, size: 20,
      data: null, loading: true, selected: new Set(),
    },
    categories: [],
    departments: [],
    detail: null,
    shareToken: query?.share ? String(query.share).trim() : '',
  };

  root.innerHTML = `<section class="plugin-shell mat"><div data-view></div></section>`;
  let view = root.querySelector('[data-view]');

  // ---------- 工具 ----------

  function fmtSize(size) {
    const n = Number(size || 0);
    if (n < 1024) return `${n} B`;
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
    if (n < 1024 * 1024 * 1024) return `${(n / 1024 / 1024).toFixed(1)} MB`;
    return `${(n / 1024 / 1024 / 1024).toFixed(2)} GB`;
  }

  function fmtTime(ts) {
    if (!ts) return '-';
    try {
      return formatDate(new Date(ts), { time: true });
    } catch {
      return new Date(ts).toLocaleString();
    }
  }

  function typeLabel(type) {
    const found = TYPE_OPTIONS.find(([key]) => key === type);
    return found ? found[1] : type || '其他';
  }

  function iconFor(type) {
    return icon(ICONS[type] || 'file');
  }

  function visChip(visibility) {
    return `<span class="mat-chip ${visibility === 'PUBLIC' ? 'is-ok' : visibility === 'DEPT' ? 'is-warn' : ''}">${esc(VIS_LABELS[visibility] || visibility || '仅自己可见')}</span>`;
  }

  function categoryChips(categories) {
    if (!categories || !categories.length) return '';
    return `<div class="mat-chips">${categories.map((c) => `<span class="mat-chip is-strong">${esc(c.name)}</span>`).join('')}</div>`;
  }

  function modeBase(mode) {
    return mode === 'admin' ? ADMIN : ME;
  }

  function downloadUrl(mode, id, version) {
    const base = modeBase(mode);
    return `/api${base}/material-download?id=${encodeURIComponent(id)}${version ? `&version=${version}` : ''}`;
  }

  function zipDownloadUrl(mode, id) {
    const base = modeBase(mode);
    return `/api${base}/material-zip?id=${encodeURIComponent(id)}`;
  }

  async function copyText(text) {
    try {
      await navigator.clipboard.writeText(text);
      toast('已复制到剪贴板', 'success');
    } catch {
      const input = document.createElement('textarea');
      input.value = text;
      document.body.append(input);
      input.select();
      document.execCommand('copy');
      input.remove();
      toast('已复制到剪贴板', 'success');
    }
  }

  function openModal({ title, body, wide = false, onMount }) {
    const overlay = document.createElement('div');
    overlay.className = 'mat-overlay';
    overlay.innerHTML = `<div class="mat-dialog ${wide ? 'is-wide' : ''}"><div class="mat-dialog-head"><h2>${esc(title)}</h2><button class="mat-icon-btn" data-close type="button">×</button></div><div class="mat-dialog-body">${body}</div></div>`;
    document.body.append(overlay);
    modals.push(overlay);
    let closed = false;
    const cleanups = [];
    const close = () => {
      if (closed) return;
      closed = true;
      cleanups.forEach((fn) => { try { fn(); } catch {} });
      overlay.remove();
    };
    overlay.addEventListener('click', (event) => {
      if (event.target === overlay || event.target.closest('[data-close]')) close();
    });
    const onKey = (event) => { if (event.key === 'Escape') close(); };
    document.addEventListener('keydown', onKey);
    cleanups.push(() => document.removeEventListener('keydown', onKey));
    if (onMount) onMount(overlay, close);
    return { el: overlay, close };
  }

  function debounce(fn, wait = 280) {
    let timer = null;
    return (...args) => {
      clearTimeout(timer);
      timer = setTimeout(() => { if (!disposed) fn(...args); }, wait);
    };
  }

  async function uploadFile(file) {
    if (!file) throw new Error('请选择文件');
    const buffer = await file.arrayBuffer();
    const filename = encodeURIComponent(file.name || 'file');
    return api.upload(`${API}/upload?filename=${filename}`, buffer, file.type || 'application/octet-stream');
  }

  function filePickerHtml({ attr, title, hint, directory = false, multiple = false }) {
    return `
      <label class="mat-filepick" data-filepick>
        <input type="file" ${attr} ${directory ? 'webkitdirectory directory' : ''} ${multiple ? 'multiple' : ''} hidden />
        <span class="mat-filepick-icon">${icon('upload')}</span>
        <span class="mat-filepick-text">
          <strong data-filepick-title>${esc(title)}</strong>
          <small data-filepick-sub>${esc(hint || '')}</small>
        </span>
        <span class="mat-filepick-btn">${directory ? '选择文件夹' : '选择文件'}</span>
      </label>`;
  }

  function bindFilePicker(overlay, inputSelector, formatSelection) {
    const input = overlay.querySelector(inputSelector);
    if (!input) return;
    const box = input.closest('.mat-filepick');
    const title = box?.querySelector('[data-filepick-title]');
    const sub = box?.querySelector('[data-filepick-sub]');
    const fallbackTitle = title?.textContent || '';
    const fallbackSub = sub?.textContent || '';
    input.addEventListener('change', () => {
      const files = Array.from(input.files || []);
      if (!files.length) {
        box?.classList.remove('has-file');
        if (title) title.textContent = fallbackTitle;
        if (sub) sub.textContent = fallbackSub;
        return;
      }
      box?.classList.add('has-file');
      const info = formatSelection ? formatSelection(files) : {};
      if (title) title.textContent = info.title || files[0].name;
      if (sub) sub.textContent = info.sub || (files.length === 1 ? fmtSize(files[0].size) : `共 ${files.length} 个文件`);
    });
  }

  function downloadLinkHtml(url, label = '下载文件', className = 'btn mat-btn-sm', iconName = 'download', filename = '') {
    const nameAttr = filename ? ` download="${esc(filename)}"` : ' download';
    return `<a class="${className}" href="${url}"${nameAttr}>${iconName ? icon(iconName) : ''}${esc(label)}</a>`;
  }

  function fileDownloadName(name, ext) {
    if (!name) return '';
    if (!ext) return name;
    return name.toLowerCase().endsWith(`.${ext.toLowerCase()}`) ? name : `${name}.${ext}`;
  }

  async function loadCategories(force = false) {
    if (!force && state.categories.length) return state.categories;
    try {
      const data = await api.get(`${ME}/categories`);
      state.categories = data.records || [];
    } catch {
      state.categories = [];
    }
    return state.categories;
  }

  // ---------- 页面骨架 ----------

  function renderShell() {
    if (state.shareToken) return;
    const tabs = [
      ['library', '物料库'],
      ...(isAdmin ? [['admin', '管理后台']] : []),
    ];
    root.innerHTML = `
      <section class="plugin-shell mat">
        <header class="plugin-head">
          <div>
            <p class="eyebrow">PLUGIN · MATERIAL</p>
            <h1>物料库</h1>
            <p class="plugin-lead">统一管理图片、视频、文档与设计稿：组合物料、独立版本链、在线预览与多分类管理。</p>
          </div>
          <div class="plugin-head-actions">
            <div class="mat-tabs" role="tablist">
              ${tabs.map(([key, label]) => `<button class="chip ${state.tab === key ? 'is-active' : ''}" data-tab="${key}" role="tab" type="button">${label}</button>`).join('')}
            </div>
          </div>
        </header>
        <div data-view></div>
      </section>`;
    root.querySelectorAll('[data-tab]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.tab = btn.dataset.tab;
        state.view = 'list';
        state.detail = null;
        state.admin.selected = new Set();
        renderShell();
        if (state.tab === 'admin') loadAdminList();
        else loadLibrary();
      });
    });
    view = root.querySelector('[data-view]');
  }

  function setBodyHtml(html) {
    const target = root.querySelector('[data-view]');
    if (!target) return;
    target.innerHTML = html;
    view = target;
  }

  // ---------- 物料库 ----------

  async function loadLibrary() {
    state.lib.loading = true;
    renderLibrary();
    try {
      const [cats, data] = await Promise.all([
        loadCategories(true),
        api.get(`${ME}/materials`, {
          scope: state.lib.scope,
          keyword: state.lib.keyword,
          type: state.lib.type,
          categoryId: state.lib.categoryId,
          page: state.lib.page,
          size: state.lib.size,
        }),
      ]);
      if (disposed) return;
      state.lib.data = data;
      state.lib.loading = false;
      renderLibrary();
      loadCovers(state.lib.data.records || [], 'me');
    } catch (error) {
      state.lib.loading = false;
      state.lib.data = { records: [], total: 0, page: state.lib.page, size: state.lib.size };
      renderLibrary();
      toast(error.message || '加载物料失败', 'error');
    }
  }

  async function loadCovers(records, mode) {
    const ids = records.map((item) => item.id).filter(Boolean);
    if (!ids.length) return;
    try {
      const data = await api.get(`${modeBase(mode)}/covers`, { ids: ids.join(',') });
      const map = new Map((data.records || []).map((row) => [row.id, row.url]));
      records.forEach((item) => {
        const url = map.get(item.id);
        if (!url) return;
        const card = view.querySelector(`[data-cover-for="${CSS.escape(item.id)}"]`);
        if (card) {
          card.innerHTML = `<img src="${url}" alt="" loading="lazy" />`;
        }
      });
    } catch {
      // 封面加载失败保持类型图标
    }
  }

  function renderLibrary() {
    if (state.tab !== 'library') return;
    if (state.view === 'detail') return renderDetail();
    const lib = state.lib;
    const cats = state.categories;
    const totalPages = Math.max(1, Math.ceil((lib.data?.total || 0) / lib.size));
    const cards = (lib.data?.records || []).map((item) => `
      <article class="mat-card" data-open-detail="${esc(item.id)}">
        <div class="mat-cover">
          <div class="mat-cover-icon" data-cover-for="${esc(item.id)}">${iconFor(item.type)}</div>
          ${item.mainFilePresent ? '' : `<span class="mat-card-badge">组合物料 · ${item.itemCount || 0}</span>`}
        </div>
        <div class="mat-card-body">
          <h3 title="${esc(item.name)}">${esc(item.name)}</h3>
          <div class="mat-card-meta"><span>${esc(typeLabel(item.type))}${item.mainFilePresent ? ` · ${esc(item.ext || '')}` : ''}</span><span>${esc(item.ownerName || '')}</span></div>
          ${categoryChips(item.categories)}
          <div class="mat-card-meta"><span>${fmtTime(item.updatedAt)}</span>${visChip(item.visibility)}</div>
        </div>
      </article>`).join('');

    setBodyHtml(`
      <div class="mat-toolbar">
        <div class="mat-toolbar-left">
          <input class="mat-input mat-search" data-lib-keyword placeholder="搜索名称或分类…" value="${esc(lib.keyword)}" />
          <select class="mat-select" data-lib-type>
            <option value="">全部类型</option>
            ${TYPE_OPTIONS.map(([key, label]) => `<option value="${key}" ${lib.type === key ? 'selected' : ''}>${label}</option>`).join('')}
          </select>
          <select class="mat-select" data-lib-scope>
            <option value="all" ${lib.scope === 'all' ? 'selected' : ''}>全部可见</option>
            <option value="mine" ${lib.scope === 'mine' ? 'selected' : ''}>只看我的</option>
          </select>
        </div>
        <div class="mat-toolbar-right">
          <button class="btn btn-primary" data-action="upload" type="button">${icon('upload')}上传物料</button>
          <button class="btn" data-action="import-folder" type="button">${icon('folder')}导入文件夹</button>
        </div>
      </div>
      <div class="mat-layout">
        <aside class="mat-sidebar">
          <h3>分类</h3>
          <button class="mat-cat ${!lib.categoryId ? 'is-active' : ''}" data-cat="" type="button"><span>全部分类</span><small>${lib.data?.scopeTotal ?? lib.data?.total ?? ''}</small></button>
          ${cats.map((cat) => `<button class="mat-cat ${lib.categoryId === cat.id ? 'is-active' : ''}" data-cat="${esc(cat.id)}" type="button"><span title="${esc(cat.name)}">${esc(cat.name)}</span><small>${cat.materials || 0}</small></button>`).join('')}
          ${cats.length ? '' : '<p class="mat-note">还没有分类，上传物料时可顺手新建。</p>'}
        </aside>
        <div>
          ${lib.loading ? '<div class="mat-loading">正在加载物料…</div>' : (cards
            ? `<div class="mat-grid">${cards}</div>
               <div class="mat-pager">
                 <button class="btn mat-btn-sm" data-page="prev" ${lib.page <= 1 ? 'disabled' : ''} type="button">上一页</button>
                 <span>第 ${lib.page} / ${totalPages} 页 · 共 ${lib.data?.total || 0} 项</span>
                 <button class="btn mat-btn-sm" data-page="next" ${lib.page >= totalPages ? 'disabled' : ''} type="button">下一页</button>
                 <select class="mat-select" data-lib-size>
                   ${PAGE_SIZES.map((size) => `<option value="${size}" ${lib.size === size ? 'selected' : ''}>${size} 条/页</option>`).join('')}
                 </select>
               </div>`
            : `<div class="mat-empty"><h3>还没有物料</h3><p>上传单个文件、创建组合物料，或直接导入整个文件夹。</p><button class="btn btn-primary" data-action="upload" type="button">上传物料</button></div>`)}
        </div>
      </div>`);

    const kw = view.querySelector('[data-lib-keyword]');
    if (kw) {
      const onSearch = debounce(() => {
        state.lib.keyword = kw.value.trim();
        state.lib.page = 1;
        loadLibrary();
      }, 320);
      kw.addEventListener('input', onSearch);
      kw.addEventListener('keydown', (event) => {
        if (event.key === 'Enter') { state.lib.keyword = kw.value.trim(); state.lib.page = 1; loadLibrary(); }
      });
    }
    view.querySelector('[data-lib-type]')?.addEventListener('change', (event) => {
      state.lib.type = event.target.value;
      state.lib.page = 1;
      loadLibrary();
    });
    view.querySelector('[data-lib-scope]')?.addEventListener('change', (event) => {
      state.lib.scope = event.target.value;
      state.lib.page = 1;
      loadLibrary();
    });
    view.querySelector('[data-lib-size]')?.addEventListener('change', (event) => {
      state.lib.size = Number(event.target.value) || 24;
      state.lib.page = 1;
      loadLibrary();
    });
    view.querySelectorAll('[data-cat]').forEach((btn) => {
      btn.addEventListener('click', () => {
        state.lib.categoryId = btn.dataset.cat || '';
        state.lib.page = 1;
        loadLibrary();
      });
    });
    view.querySelectorAll('[data-page]').forEach((btn) => {
      btn.addEventListener('click', () => {
        if (btn.disabled) return;
        state.lib.page += btn.dataset.page === 'next' ? 1 : -1;
        loadLibrary();
      });
    });
    view.querySelectorAll('[data-open-detail]').forEach((card) => {
      card.addEventListener('click', () => openDetail(card.dataset.openDetail, isAdmin ? 'admin' : 'me', 'library'));
    });
    view.querySelectorAll('[data-action="upload"]').forEach((btn) => btn.addEventListener('click', openUploadModal));
    view.querySelectorAll('[data-action="import-folder"]').forEach((btn) => btn.addEventListener('click', openFolderImportModal));
  }

  // ---------- 分类选择器（上传 / 编辑共用） ----------

  function catVisShort(cat) {
    const visibility = cat.visibility || 'PUBLIC';
    if (visibility === 'DEPT') return '部门可见';
    if (visibility === 'PRIVATE') return '仅管理员';
    return '';
  }

  function categoryPickHtml(cat, isOn) {
    const visibility = cat.visibility || 'PUBLIC';
    const tag = catVisShort(cat);
    const colorClass = visibility === 'DEPT' ? 'is-dept' : visibility === 'PRIVATE' ? 'is-private' : '';
    return `
      <label class="mat-pick ${colorClass} ${isOn ? 'is-on' : ''}" title="${esc(cat.name)}${tag ? `（${tag}）` : ''}">
        <input type="checkbox" value="${esc(cat.id)}" ${isOn ? 'checked' : ''} />
        <span class="name">${esc(cat.name)}</span>
      </label>`;
  }

  function categoryAddButtonHtml() {
    return `<button type="button" class="mat-pick mat-pick-add" data-new-cat-toggle><span class="name">＋ 新建分类</span></button>`;
  }

  function categoryPickerHtml(selectedIds = []) {
    const cats = state.categories;
    return `
      <div class="mat-field is-wide">
        <span class="mat-section-title">
          <span>分类（可多选）</span>
          <span>已选 <em data-cat-count>${selectedIds.length}</em> / 最多 8 个</span>
        </span>
        <div class="mat-picker" data-cat-picker>
          ${cats.map((cat) => categoryPickHtml(cat, selectedIds.includes(cat.id))).join('')}
          ${categoryAddButtonHtml()}
        </div>
        <div class="mat-inline-add" data-new-cat-row hidden>
          <input class="mat-input" data-new-cat placeholder="输入新分类名称，回车或点击创建" />
          <button class="btn mat-btn-sm" data-add-cat type="button">创建</button>
          <button class="btn mat-btn-sm" data-cancel-new-cat type="button">取消</button>
        </div>
        <p class="mat-note">黄底为部门可见分类，红底为仅管理员分类；受限分类下的物料也会同步受限。</p>
      </div>`;
  }

  function bindCategoryPicker(container) {
    const picker = container.querySelector('[data-cat-picker]');
    const input = container.querySelector('[data-new-cat]');
    const row = container.querySelector('[data-new-cat-row]');
    const countLabel = container.querySelector('[data-cat-count]');
    const selected = new Set(Array.from(picker?.querySelectorAll('input[type="checkbox"]:checked') || []).map((el) => el.value));
    const syncCount = () => { if (countLabel) countLabel.textContent = String(selected.size); };
    const renderPicker = () => {
      if (!picker) return;
      picker.innerHTML = state.categories.map((cat) => categoryPickHtml(cat, selected.has(cat.id))).join('')
        + categoryAddButtonHtml();
      syncCount();
    };
    const closeNewRow = () => {
      if (row) row.hidden = true;
      if (input) input.value = '';
    };
    picker?.addEventListener('click', (event) => {
      if (!event.target.closest('[data-new-cat-toggle]')) return;
      if (row) row.hidden = false;
      input?.focus();
    });
    picker?.addEventListener('change', (event) => {
      if (event.target.type !== 'checkbox') return;
      if (event.target.checked) {
        if (selected.size >= 8 && !selected.has(event.target.value)) {
          event.target.checked = false;
          toast('最多选择 8 个分类', 'error');
          return;
        }
        selected.add(event.target.value);
      } else {
        selected.delete(event.target.value);
      }
      event.target.closest('.mat-pick')?.classList.toggle('is-on', event.target.checked);
      syncCount();
    });
    const create = async () => {
      const name = input.value.trim();
      if (!name) return toast('请输入分类名称', 'error');
      try {
        const created = await api.post(`${ME}/categories`, { name });
        await loadCategories(true);
        if (created?.id) selected.add(created.id);
        closeNewRow();
        renderPicker();
        toast('分类已添加', 'success');
      } catch (error) {
        toast(error.message || '新建分类失败', 'error');
      }
    };
    input?.addEventListener('keydown', (event) => {
      if (event.key === 'Enter') { event.preventDefault(); create(); }
    });
    container.querySelector('[data-add-cat]')?.addEventListener('click', create);
    container.querySelector('[data-cancel-new-cat]')?.addEventListener('click', closeNewRow);
    return { read: () => Array.from(selected) };
  }

  function visibilityFieldsHtml(visibility = 'PRIVATE', deptIds = []) {
    const useAllDepts = isAdmin && state.departments.length > 0;
    const depts = useAllDepts
      ? state.departments.map((dept) => [String(dept.id), dept.name || String(dept.id)])
      : (user?.deptIds || []).map((id, index) => [String(id), user?.deptNames?.[index] || String(id)]);
    return `
      <div class="mat-field">
        <span>可见范围</span>
        <select class="mat-select" data-visibility>
          ${VIS_OPTIONS.map(([key, label]) => `<option value="${key}" ${visibility === key ? 'selected' : ''}>${label}</option>`).join('')}
        </select>
      </div>
      <div class="mat-field is-wide" data-dept-field ${visibility === 'DEPT' ? '' : 'hidden'}>
        <span>${useAllDepts ? '可见部门（当前系统全部部门）' : '可见部门（仅列出您所在的部门）'}</span>
        <div class="mat-dept-grid">
          ${depts.length ? depts.map(([id, name]) => `
            <label class="mat-check-row">
              <input type="checkbox" value="${esc(id)}" data-dept-name="${esc(name)}" ${deptIds.includes(id) ? 'checked' : ''} />
              <span>${esc(name)}</span>
            </label>`).join('') : '<span class="mat-note">您还没有加入任何部门，无法选择「仅部门可见」。</span>'}
        </div>
      </div>`;
  }

  function bindVisibilityFields(container) {
    const select = container.querySelector('[data-visibility]');
    const deptField = container.querySelector('[data-dept-field]');
    select?.addEventListener('change', () => {
      if (deptField) deptField.hidden = select.value !== 'DEPT';
    });
    return () => {
      const checked = Array.from(container.querySelectorAll('[data-dept-field] input[type="checkbox"]:checked') || []);
      return {
        visibility: select?.value || 'PRIVATE',
        deptIds: checked.map((el) => el.value),
        deptNames: checked.map((el) => el.dataset.deptName || el.value),
      };
    };
  }

  // ---------- 上传 / 编辑 / 新建版本弹窗 ----------

  async function openUploadModal() {
    if (isAdmin) await loadDepartments(true);
    await loadCategories(true);
    let mode = 'single';
    let selectedFile = null;
    openModal({
      title: '上传物料',
      body: `
        <div class="mat-upload-panel">
          <div class="mat-section-title">
            <div class="mat-tabs" data-upload-mode>
              <button class="chip is-active" data-mode="single" type="button">单文件物料</button>
              <button class="chip" data-mode="composite" type="button">组合物料</button>
            </div>
            <span class="mat-note" data-mode-hint>上传单个文件作为物料，自动生成版本与缩略图</span>
          </div>
          <div data-file-field>
            <label class="mat-drop" data-drop>
              <input type="file" data-file hidden />
              <span class="mat-drop-icon">${icon('upload')}</span>
              <strong data-drop-title>点击选择文件，或拖拽文件到这里</strong>
              <small data-drop-sub>支持图片、视频、文档、设计稿等任意格式，单个文件最大 2GB</small>
            </label>
          </div>
          <div class="mat-composite-tip" data-composite-tip hidden>
            <strong>组合物料</strong>本身不带主文件，创建后在详情页可新增多个子物料（例如「原图」「设计稿」「成图」），每个子物料拥有独立版本链，并可指定预览主文件。
          </div>
          <div class="mat-form-grid">
            <div class="mat-field is-wide">
              <span>物料名称 <small style="font-weight:400;color:var(--muted)">（留空时使用文件名）</small></span>
              <input class="mat-input" data-name placeholder="例如：周年海报 / 明信片" />
            </div>
            ${categoryPickerHtml([])}
            ${visibilityFieldsHtml('PRIVATE', [])}
          </div>
          <div class="mat-upload-note">提示：物料可见范围控制非属主查看权限；如果所选分类设置了受限可见范围，物料也会随分类一起对未授权成员隐藏。</div>
          <div class="mat-dialog-actions">
            <button class="btn" data-close type="button">取消</button>
            <button class="btn btn-primary" data-submit type="button">开始上传</button>
          </div>
        </div>`,
      onMount: (overlay, close) => {
        const picker = bindCategoryPicker(overlay);
        const getVis = bindVisibilityFields(overlay);
        const fileField = overlay.querySelector('[data-file-field]');
        const compositeTip = overlay.querySelector('[data-composite-tip]');
        const modeHint = overlay.querySelector('[data-mode-hint]');
        const drop = overlay.querySelector('[data-drop]');
        const fileInput = overlay.querySelector('[data-file]');
        const dropTitle = overlay.querySelector('[data-drop-title]');
        const dropSub = overlay.querySelector('[data-drop-sub]');

        const updateFile = (file) => {
          selectedFile = file || null;
          drop.classList.toggle('has-file', Boolean(selectedFile));
          if (selectedFile) {
            dropTitle.textContent = selectedFile.name;
            dropSub.textContent = `${fmtSize(selectedFile.size)} · 点击或拖拽可更换文件`;
            const nameInput = overlay.querySelector('[data-name]');
            if (nameInput && !nameInput.value.trim()) {
              const dot = selectedFile.name.lastIndexOf('.');
              nameInput.placeholder = dot > 0 ? selectedFile.name.slice(0, dot) : selectedFile.name;
            }
          } else {
            dropTitle.textContent = '点击选择文件，或拖拽文件到这里';
            dropSub.textContent = '支持图片、视频、文档、设计稿等任意格式，单个文件最大 2GB';
          }
        };
        fileInput.addEventListener('change', () => updateFile(fileInput.files?.[0]));
        ['dragenter', 'dragover'].forEach((name) => drop.addEventListener(name, (event) => {
          event.preventDefault();
          drop.classList.add('is-drag');
        }));
        ['dragleave', 'dragend'].forEach((name) => drop.addEventListener(name, () => drop.classList.remove('is-drag')));
        drop.addEventListener('drop', (event) => {
          event.preventDefault();
          drop.classList.remove('is-drag');
          const dropped = event.dataTransfer?.files?.[0];
          if (dropped) updateFile(dropped);
        });

        overlay.querySelectorAll('[data-upload-mode] [data-mode]').forEach((btn) => {
          btn.addEventListener('click', () => {
            mode = btn.dataset.mode;
            overlay.querySelectorAll('[data-upload-mode] [data-mode]').forEach((b) => b.classList.toggle('is-active', b === btn));
            const single = mode === 'single';
            fileField.hidden = !single;
            compositeTip.hidden = single;
            modeHint.textContent = single
              ? '上传单个文件作为物料，自动生成版本与缩略图'
              : '创建不带主文件的组合容器，随后添加子物料';
          });
        });

        overlay.querySelector('[data-submit]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          const name = overlay.querySelector('[data-name]').value.trim();
          const categoryIds = picker.read();
          const { visibility, deptIds, deptNames } = getVis();
          if (mode === 'single' && !selectedFile) return toast('请选择要上传的文件', 'error');
          if (mode === 'composite' && !name) return toast('组合物料需要填写名称', 'error');
          if (visibility === 'DEPT' && !deptIds.length) return toast('请选择可见部门', 'error');
          button.disabled = true;
          button.textContent = mode === 'single' ? '上传中…' : '创建中…';
          try {
            let payload = { name, categoryIds, visibility, deptIds, deptNames };
            if (mode === 'single') {
              const uploaded = await uploadFile(selectedFile);
              payload = { ...payload, fileId: uploaded.fileId, filename: uploaded.filename };
            }
            await api.post(`${ME}/materials`, payload);
            close();
            toast(mode === 'single' ? '物料已上传' : '组合物料已创建', 'success');
            state.categories = [];
            await loadCategories(true);
            await loadLibrary();
          } catch (error) {
            toast(error.message || '上传失败', 'error');
            button.disabled = false;
            button.textContent = '开始上传';
          }
        });
      },
    });
  }

  async function openEditModal(material, mode = 'me') {
    if (isAdmin) await loadDepartments(true);
    await loadCategories(true);
    const base = modeBase(mode);
    openModal({
      title: '编辑物料信息',
      body: `
        <div class="mat-form-grid">
          <div class="mat-field is-wide">
            <span>物料名称</span>
            <input class="mat-input" data-name value="${esc(material.name)}" />
          </div>
          ${categoryPickerHtml(material.categoryIds || [])}
          ${visibilityFieldsHtml(material.visibility || 'PRIVATE', material.deptIds || [])}
        </div>
        <div class="mat-dialog-actions">
          <button class="btn" data-close type="button">取消</button>
          <button class="btn btn-primary" data-save type="button">保存</button>
        </div>`,
      onMount: (overlay, close) => {
        const picker = bindCategoryPicker(overlay);
        const getVis = bindVisibilityFields(overlay);
        overlay.querySelector('[data-save]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          button.disabled = true;
          try {
            const { visibility, deptIds, deptNames } = getVis();
            await api.put(`${base}/material`, {
              id: material.id,
              name: overlay.querySelector('[data-name]').value.trim(),
              categoryIds: picker.read(),
              visibility,
              deptIds,
              deptNames,
            });
            close();
            toast('已保存', 'success');
            state.categories = [];
            if (state.tab === 'admin' && mode === 'admin') await loadAdminList();
            else await loadLibrary();
            if (state.detail && state.detail.id === material.id) await openDetail(material.id, mode);
          } catch (error) {
            toast(error.message || '保存失败', 'error');
            button.disabled = false;
          }
        });
      },
    });
  }

  function openNewVersionModal(target, mode = 'me') {
    // target: { type: 'material'|'item', materialId, itemId?, name, ext }
    const base = modeBase(mode);
    const isItem = target.type === 'item';
    openModal({
      title: `上传新版本 · ${target.name}`,
      body: `
        <div class="mat-form-grid">
          <div class="mat-field is-wide">
            <span>新版本文件</span>
            ${filePickerHtml({ attr: 'data-file', title: '选择新版本文件', hint: '点击选择文件，上传后生成新的版本号' })}
          </div>
          <div class="mat-field is-wide">
            <span>版本备注（可选）</span>
            <textarea class="mat-textarea" data-note placeholder="例如：修正配色 / 替换高清原图"></textarea>
          </div>
        </div>
        <div class="mat-dialog-actions">
          <button class="btn" data-close type="button">取消</button>
          <button class="btn btn-primary" data-submit type="button">上传新版本</button>
        </div>`,
      onMount: (overlay, close) => {
        bindFilePicker(overlay, '[data-file]');
        overlay.querySelector('[data-submit]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          const file = overlay.querySelector('[data-file]').files?.[0];
          if (!file) return toast('请选择文件', 'error');
          button.disabled = true;
          button.textContent = '上传中…';
          try {
            const uploaded = await uploadFile(file);
            const payload = { fileId: uploaded.fileId, filename: uploaded.filename, note: overlay.querySelector('[data-note]').value.trim() };
            if (isItem) {
              await api.post(`${base}/item-versions`, { ...payload, materialId: target.materialId, itemId: target.itemId });
            } else {
              await api.post(`${base}/material-versions`, { ...payload, id: target.materialId });
            }
            close();
            toast('新版本已上传', 'success');
            if (state.detail && state.detail.id === target.materialId) await openDetail(target.materialId, mode);
            if (state.tab === 'admin' && state.view !== 'detail') await loadAdminList();
          } catch (error) {
            toast(error.message || '上传失败', 'error');
            button.disabled = false;
            button.textContent = '上传新版本';
          }
        });
      },
    });
  }

  function openAddItemModal(materialId, mode = 'me') {
    const base = modeBase(mode);
    openModal({
      title: '新增子物料',
      body: `
        <div class="mat-form-grid">
          <div class="mat-field is-wide">
            <span>子物料文件</span>
            ${filePickerHtml({ attr: 'data-file', title: '选择要添加的文件', hint: '点击选择图片、文档或设计稿等任意文件' })}
          </div>
          <div class="mat-field is-wide">
            <span>子物料名称（留空取文件名）</span>
            <input class="mat-input" data-name placeholder="例如：原图 / 设计稿 / 成图" />
          </div>
        </div>
        <div class="mat-dialog-actions">
          <button class="btn" data-close type="button">取消</button>
          <button class="btn btn-primary" data-submit type="button">新增子物料</button>
        </div>`,
      onMount: (overlay, close) => {
        bindFilePicker(overlay, '[data-file]');
        overlay.querySelector('[data-submit]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          const file = overlay.querySelector('[data-file]').files?.[0];
          if (!file) return toast('请选择文件', 'error');
          button.disabled = true;
          button.textContent = '上传中…';
          try {
            const uploaded = await uploadFile(file);
            await api.post(`${base}/items`, {
              materialId,
              fileId: uploaded.fileId,
              filename: uploaded.filename,
              name: overlay.querySelector('[data-name]').value.trim(),
            });
            close();
            toast('子物料已新增', 'success');
            await openDetail(materialId, mode);
          } catch (error) {
            toast(error.message || '新增失败', 'error');
            button.disabled = false;
            button.textContent = '新增子物料';
          }
        });
      },
    });
  }

  async function openFolderImportModal() {
    if (isAdmin) await loadDepartments(true);
    await loadCategories(true);
    let mode = 'FILES';
    openModal({
      title: '导入文件夹',
      wide: true,
      body: `
        <div class="mat-tabs" data-import-mode style="align-self:flex-start">
          <button class="chip is-active" data-mode="FILES" type="button">逐个文件导入</button>
          <button class="chip" data-mode="BUNDLE" type="button">导入为单个组合物料</button>
        </div>
        <p class="mat-note" data-import-hint>每个文件创建一个物料；文件夹层级仅用于生成物料名称，可在下方手动选择已有分类。</p>
        <div class="mat-form-grid">
          <div class="mat-field is-wide">
            <span>文件夹</span>
            ${filePickerHtml({ attr: 'data-folder', title: '选择本地文件夹', hint: '点击选择文件夹，将自动读取其中全部文件', directory: true })}
          </div>
          <div class="mat-field is-wide" data-bundle-name hidden>
            <span>组合物料名称（默认取文件夹名）</span>
            <input class="mat-input" data-name placeholder="例如：明信片" />
          </div>
          ${categoryPickerHtml([])}
          ${visibilityFieldsHtml('PRIVATE', [])}
        </div>
        <div class="mat-progress" data-progress hidden></div>
        <div class="mat-dialog-actions">
          <button class="btn" data-close type="button">取消</button>
          <button class="btn btn-primary" data-submit type="button">开始导入</button>
        </div>`,
      onMount: (overlay, close) => {
        const picker = bindCategoryPicker(overlay);
        const getVis = bindVisibilityFields(overlay);
        bindFilePicker(overlay, '[data-folder]', (files) => {
          const rootName = files[0]?.webkitRelativePath ? files[0].webkitRelativePath.split('/')[0] : files[0]?.name;
          return { title: rootName || `已选择 ${files.length} 个文件`, sub: `共 ${files.length} 个文件` };
        });
        const bundleName = overlay.querySelector('[data-bundle-name]');
        const hint = overlay.querySelector('[data-import-hint]');
        const progress = overlay.querySelector('[data-progress]');
        overlay.querySelectorAll('[data-import-mode] [data-mode]').forEach((btn) => {
          btn.addEventListener('click', () => {
            mode = btn.dataset.mode;
            overlay.querySelectorAll('[data-import-mode] [data-mode]').forEach((b) => b.classList.toggle('is-active', b === btn));
            bundleName.hidden = mode !== 'BUNDLE';
            hint.textContent = mode === 'BUNDLE'
              ? '整个文件夹创建为一个组合物料，每个文件成为它的子物料（最多 50 个），各自拥有独立版本链，可手动选择已有分类。'
              : '每个文件创建一个物料；文件夹层级仅用于生成物料名称，可在下方手动选择已有分类。';
          });
        });
        overlay.querySelector('[data-submit]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          const input = overlay.querySelector('[data-folder]');
          const files = Array.from(input.files || []);
          if (!files.length) return toast('请选择文件夹', 'error');
          if (files.length > 200) return toast('单次最多导入 200 个文件', 'error');
          if (mode === 'BUNDLE' && files.length > 50) return toast('组合物料最多 50 个子物料，请改用逐个文件导入', 'error');
          const rootName = files[0].webkitRelativePath ? files[0].webkitRelativePath.split('/')[0] : '';
          const categoryIds = picker.read();
          const { visibility, deptIds, deptNames } = getVis();
          button.disabled = true;
          progress.hidden = false;
          progress.textContent = `正在上传 0 / ${files.length}`;
          try {
            const items = [];
            let uploadedCount = 0;
            for (const file of files) {
              const relative = file.webkitRelativePath || file.name;
              const parts = relative.split('/');
              const segments = parts.length > 2 ? parts.slice(1, -1) : [];
              const uploaded = await uploadFile(file);
              items.push({ fileId: uploaded.fileId, filename: uploaded.filename, folderSegments: segments });
              uploadedCount++;
              progress.textContent = `正在上传 ${uploadedCount} / ${files.length}`;
            }
            progress.textContent = '正在创建物料…';
            const bundleNameInput = overlay.querySelector('[data-name]').value.trim();
            const result = await api.post(`${ME}/import-folder`, {
              mode,
              name: mode === 'BUNDLE' ? (bundleNameInput || rootName) : '',
              categoryIds,
              visibility,
              deptIds,
              deptNames,
              items,
            });
            const failures = result.failures || [];
            progress.innerHTML = `导入完成：成功 ${result.created} / ${result.total}`
              + (failures.length ? `<ul class="mat-failures">${failures.slice(0, 20).map((f) => `<li>${esc(f.filename)}：${esc(f.message)}</li>`).join('')}</ul>` : '');
            toast(`已导入 ${result.created} 个${mode === 'BUNDLE' ? '子物料' : '物料'}`, 'success');
            state.categories = [];
            await loadLibrary();
            button.textContent = '导入完成';
          } catch (error) {
            progress.textContent = `导入失败：${error.message || '未知错误'}`;
            button.disabled = false;
            button.textContent = '重新导入';
          }
        });
      },
    });
  }

  // ---------- 详情 ----------

  async function openDetail(id, mode, backTo) {
    const previousBackTo = state.detail && state.detail.id === id ? state.detail.backTo : null;
    const resolvedBackTo = backTo || previousBackTo || (mode === 'admin' ? 'admin' : 'library');
    state.tab = resolvedBackTo === 'library' ? 'library' : (mode === 'admin' ? 'admin' : 'library');
    state.view = 'detail';
    state.detail = { id, mode, loading: true, backTo: resolvedBackTo };
    renderDetail();
    try {
      const base = modeBase(mode);
      const [detail, versions, items, shares, preview] = await Promise.all([
        api.get(`${base}/material`, { id }),
        api.get(`${base}/material-versions`, { id }).catch(() => ({ records: [] })),
        api.get(`${base}/items`, { materialId: id }).catch(() => ({ records: [] })),
        api.get(`${base}/shares`, { materialId: id }).catch(() => ({ records: [] })),
        api.get(`${base}/material-preview`, { id }).catch((error) => ({ mode: 'NONE', message: error.message || '无法预览' })),
      ]);
      if (disposed) return;
      state.detail = {
        id, mode, loading: false, backTo: resolvedBackTo, detail,
        versions: versions.records || [],
        items: items.records || [],
        shares: shares.records || [],
        preview,
        expandedItems: state.detail.expandedItems || new Set(),
        itemVersions: state.detail.itemVersions || {},
      };
      renderDetail();
      mountDetailPreview();
    } catch (error) {
      state.detail = { id, mode, loading: false, backTo: resolvedBackTo, error: error.message || '加载失败' };
      renderDetail();
    }
  }

  function renderDetail() {
    const d = state.detail;
    if (!d) return;
    if (d.loading) {
      setBodyHtml('<div class="mat-loading">正在加载物料详情…</div>');
      return;
    }
    if (d.error) {
      setBodyHtml(`<div class="mat-empty"><h3>无法打开物料</h3><p>${esc(d.error)}</p><button class="btn" data-back type="button">返回</button></div>`);
      view.querySelector('[data-back]')?.addEventListener('click', backToList);
      return;
    }
    const material = d.detail.material;
    const current = d.detail.currentVersionInfo;
    const base = modeBase(d.mode);
    const isComposite = !material.mainFilePresent;
    const canEdit = d.mode === 'admin' || (material.ownerId && material.ownerId === user?.id);
    const versionRows = d.versions.map((v) => `
      <tr>
        <td>v${v.version} ${v.current ? '<span class="mat-chip is-ok">当前</span>' : ''}</td>
        <td>${esc(v.originalName || '-')}</td>
        <td>${fmtSize(v.size)}</td>
        <td>${esc(v.note || '-')}</td>
        <td>${esc(v.uploaderName || '-')}</td>
        <td>${fmtTime(v.createdAt)}</td>
        <td>
          <div class="mat-actions">
            <button class="btn mat-btn-sm" data-preview-version="${v.version}" type="button">预览</button>
            <a class="btn mat-btn-sm" href="${downloadUrl(d.mode, material.id, v.version)}" download="${esc(v.originalName || material.name)}">下载</a>
            ${v.current || !canEdit ? '' : `<button class="btn mat-btn-sm" data-restore-version="${v.version}" type="button">回滚</button>
            <button class="btn mat-btn-sm" data-delete-version="${v.version}" type="button">删除</button>`}
          </div>
        </td>
      </tr>`).join('');
    const itemRows = d.items.map((item) => {
      const expanded = d.expandedItems.has(item.id);
      const versions = d.itemVersions[item.id] || [];
      return `
        <div class="mat-item-row">
          <div class="mat-item-main">
            <span class="mat-item-icon">${iconFor(item.type)}</span>
            <div class="mat-item-meta">
              <strong>${esc(item.name)} ${material.previewItemId === item.id ? '<span class="mat-chip is-ok">预览主文件</span>' : ''}</strong>
              <span>${esc(item.typeLabel)} · ${esc(item.ext || '')} · ${fmtSize(item.size)} · 当前 v${item.currentVersion}</span>
            </div>
          </div>
          <div class="mat-actions">
            <button class="btn mat-btn-sm" data-item-preview="${esc(item.id)}" type="button">预览</button>
            <a class="btn mat-btn-sm" href="/api${base}/item-download?materialId=${encodeURIComponent(material.id)}&itemId=${encodeURIComponent(item.id)}" download="${esc(fileDownloadName(item.name, item.ext))}">下载</a>
            ${canEdit ? (material.previewItemId === item.id
              ? `<button class="btn mat-btn-sm" data-unset-preview type="button">取消主文件</button>`
              : `<button class="btn mat-btn-sm" data-set-preview="${esc(item.id)}" type="button">设为主文件</button>`)
              + `<button class="btn mat-btn-sm" data-item-rename="${esc(item.id)}" type="button">重命名</button>
            <button class="btn mat-btn-sm" data-item-new-version="${esc(item.id)}" type="button">新版本</button>
            <button class="btn mat-btn-sm" data-item-share="${esc(item.id)}" type="button">分享</button>` : ''}
            <button class="btn mat-btn-sm" data-item-versions="${esc(item.id)}" type="button">${expanded ? '收起版本' : '版本记录'}</button>
            ${canEdit ? `<button class="btn mat-btn-sm" data-item-delete="${esc(item.id)}" type="button">删除</button>` : ''}
          </div>
        </div>
        ${expanded ? `
          <div class="mat-subtable">
            <div class="mat-table-wrap">
              <table class="mat-table">
                <thead><tr><th>版本</th><th>文件名</th><th>大小</th><th>备注</th><th>上传者</th><th>时间</th><th>操作</th></tr></thead>
                <tbody>
                  ${versions.map((v) => `
                    <tr>
                      <td>v${v.version} ${v.current ? '<span class="mat-chip is-ok">当前</span>' : ''}</td>
                      <td>${esc(v.originalName || '-')}</td>
                      <td>${fmtSize(v.size)}</td>
                      <td>${esc(v.note || '-')}</td>
                      <td>${esc(v.uploaderName || '-')}</td>
                      <td>${fmtTime(v.createdAt)}</td>
                      <td><div class="mat-actions">
                        <button class="btn mat-btn-sm" data-item-preview-version="${esc(item.id)}:${v.version}" type="button">预览</button>
                        <a class="btn mat-btn-sm" href="/api${base}/item-download?materialId=${encodeURIComponent(material.id)}&itemId=${encodeURIComponent(item.id)}&version=${v.version}" download="${esc(v.originalName || item.name)}">下载</a>
                        ${v.current || !canEdit ? '' : `<button class="btn mat-btn-sm" data-item-restore="${esc(item.id)}:${v.version}" type="button">回滚</button>
                        <button class="btn mat-btn-sm" data-item-delete-version="${esc(item.id)}:${v.version}" type="button">删除</button>`}
                      </div></td>
                    </tr>`).join('')}
                </tbody>
              </table>
            </div>
          </div>` : ''}`;
    }).join('');
    const previewTarget = isComposite
      ? (d.items.find((it) => it.id === material.previewItemId) || d.items[0] || null)
      : null;
    const shareRows = d.shares.filter((share) => !share.itemId).map((share) => {
      const link = `${location.origin}${location.pathname}#/plugin/material?share=${encodeURIComponent(share.token)}`;
      return `
        <div class="mat-share-row">
          <div>
            <strong>${esc(share.note || '无备注')}</strong>
            <div class="mat-note">创建人 ${esc(share.createdByName || '-')} · ${share.expiresAt ? `到期 ${fmtTime(share.expiresAt)}` : '永久有效'} ${share.expired ? '<span class="mat-chip is-danger">已过期</span>' : ''}</div>
          </div>
          <div class="mat-actions">
            <button class="btn mat-btn-sm" data-copy-share="${esc(link)}" type="button">复制链接</button>
            <button class="btn mat-btn-sm" data-revoke-share="${esc(share.token)}" type="button">撤销</button>
          </div>
        </div>`;
    }).join('');

    setBodyHtml(`
      <div class="mat-detail-head">
        <div class="mat-detail-title">
          <button class="btn mat-btn-sm" data-back type="button" style="align-self:flex-start">← 返回${d.backTo === 'admin' ? '物料管理' : '物料库'}</button>
          <h2>${esc(material.name)}</h2>
          <div class="mat-chips">
            <span class="mat-chip">${esc(isComposite ? '组合物料' : `${typeLabel(material.type)} · .${material.ext || '?'}`)}</span>
            ${isComposite ? `<span class="mat-chip">${d.items.length} 个子物料</span>` : `<span class="mat-chip">v${material.currentVersion}</span>`}
            <span class="mat-chip ${material.status === 'ARCHIVED' ? 'is-warn' : 'is-ok'}">${STATUS_LABELS[material.status] || material.status}</span>
            ${visChip(material.visibility)}
          </div>
          ${categoryChips(material.categories)}
        </div>
        <div class="mat-actions">
          ${canEdit ? `<button class="btn mat-btn-sm" data-edit type="button">编辑信息</button>` : '<span class="mat-chip">只读</span>'}
          ${isComposite && d.items.length ? `<a class="btn mat-btn-sm" href="${zipDownloadUrl(d.mode, material.id)}" download="${esc(fileDownloadName(material.name, 'zip'))}">${icon('download')}打包下载全部子物料</a>` : ''}
          <a class="btn mat-btn-sm" href="${downloadUrl(d.mode, material.id)}" download="${esc(current?.originalName || fileDownloadName(material.name, material.ext))}">下载${isComposite ? '主文件' : '当前版本'}</a>
          ${canEdit && !isComposite ? `<button class="btn mat-btn-sm" data-new-version type="button">上传新版本</button>` : ''}
          ${canEdit ? `<button class="btn mat-btn-sm" data-delete-material type="button">删除物料</button>` : ''}
        </div>
      </div>

      <div class="mat-panel">
        <div class="mat-panel-head">
          <div><h2>在线预览</h2><p>${isComposite
            ? (previewTarget ? `预览目标：${esc(previewTarget.name)}（v${previewTarget.currentVersion}）` : '还没有子物料，请先新增子物料')
            : `当前版本 v${material.currentVersion}`}</p></div>
          ${!isComposite && current ? `<span class="mat-note">${esc(current.originalName || '')} · ${fmtSize(current.size)}</span>` : ''}
        </div>
        <div class="mat-preview-box" data-preview-box><div class="mat-loading">正在准备预览…</div></div>
      </div>

      <div class="mat-panel">
        <div class="mat-panel-head"><div><h2>基本信息</h2></div></div>
        <div class="mat-info-grid">
          <div class="mat-info-item"><span>上传者</span><strong>${esc(material.ownerName || '-')}</strong></div>
          <div class="mat-info-item"><span>可见范围</span><strong>${esc(VIS_LABELS[material.visibility] || material.visibility)}${material.visibility === 'DEPT' && material.deptNames?.length ? `：${esc(material.deptNames.join('、'))}` : ''}</strong></div>
          <div class="mat-info-item"><span>当前版本</span><strong>${isComposite ? `组合物料（${d.items.length} 个子物料）` : `v${material.currentVersion}`}</strong></div>
          <div class="mat-info-item"><span>大小</span><strong>${fmtSize(material.size)}</strong></div>
          <div class="mat-info-item"><span>创建时间</span><strong>${fmtTime(material.createdAt)}</strong></div>
          <div class="mat-info-item"><span>更新时间</span><strong>${fmtTime(material.updatedAt)}</strong></div>
        </div>
      </div>

      ${isComposite ? '' : `
      <div class="mat-panel">
        <div class="mat-panel-head">
          <div><h2>版本历史</h2><p>共 ${d.versions.length} 个版本${canEdit ? '，可预览、回滚或删除历史版本' : ''}</p></div>
          ${canEdit ? `<button class="btn mat-btn-sm" data-new-version type="button">上传新版本</button>` : ''}
        </div>
        <div class="mat-table-wrap">
          <table class="mat-table">
            <thead><tr><th>版本</th><th>文件名</th><th>大小</th><th>备注</th><th>上传者</th><th>时间</th><th>操作</th></tr></thead>
            <tbody>${versionRows || '<tr><td colspan="7">暂无版本</td></tr>'}</tbody>
          </table>
        </div>
      </div>`}

      <div class="mat-panel">
        <div class="mat-panel-head">
          <div><h2>子物料</h2><p>组合物料下的具名文件槽，每个子物料有独立版本链${canEdit ? '；可指定预览主文件' : ''}</p></div>
          ${canEdit ? `<button class="btn mat-btn-sm" data-add-item type="button">新增子物料</button>` : ''}
        </div>
        ${itemRows || `<div class="mat-empty" style="padding:26px"><p>${canEdit ? '还没有子物料，点击右上角「新增子物料」添加文件。' : '还没有子物料。'}</p></div>`}
      </div>

      <div class="mat-panel" data-share-panel>
        <div class="mat-panel-head">
          <div><h2>分享外链</h2><p>${!canEdit ? '仅物料所有者可管理分享链接' : isComposite ? '组合物料没有主文件，暂不支持生成分享链接，请分享具体子物料' : '分享始终指向当前版本，可随时撤销'}</p></div>
        </div>
        ${!canEdit ? '' : isComposite ? '' : `
        <div class="mat-share-form">
          <select class="mat-select" data-share-hours>
            <option value="">永久有效</option>
            <option value="24">24 小时</option>
            <option value="72">72 小时</option>
            <option value="168">7 天</option>
            <option value="720">30 天</option>
          </select>
          <input class="mat-input" data-share-note placeholder="备注（可选，最多 100 字）" />
          <button class="btn btn-primary mat-btn-sm" data-create-share type="button">创建分享</button>
        </div>
        ${shareRows || '<p class="mat-note">暂无分享链接</p>'}`}
      </div>`);

    bindDetailEvents(material, d.mode, base);
  }

  function bindDetailEvents(material, mode, base) {
    const d = state.detail;
    view.querySelector('[data-back]')?.addEventListener('click', backToList);
    view.querySelector('[data-edit]')?.addEventListener('click', () => openEditModal(material, mode));
    view.querySelectorAll('[data-new-version]').forEach((btn) => btn.addEventListener('click', () => {
      openNewVersionModal({ type: 'material', materialId: material.id, name: material.name }, mode);
    }));
    view.querySelector('[data-delete-material]')?.addEventListener('click', async () => {
      const ok = await confirm({ title: '删除物料', message: `确定删除「${material.name}」及其全部版本/子物料文件？此操作不可恢复。`, confirmText: '删除', danger: true });
      if (!ok) return;
      try {
        await api.del(`${base}/material?id=${encodeURIComponent(material.id)}`);
        toast('物料已删除', 'success');
        state.categories = [];
        if (state.tab === 'admin') { state.view = 'list'; await loadAdminList(); } else { state.view = 'list'; await loadLibrary(); }
      } catch (error) {
        toast(error.message || '删除失败', 'error');
      }
    });

    view.querySelectorAll('[data-preview-version]').forEach((btn) => btn.addEventListener('click', async () => {
      const version = Number(btn.dataset.previewVersion);
      try {
        const preview = await api.get(`${base}/material-preview`, { id: material.id, version });
        openPreviewModal(`${material.name} · v${version}`, preview, downloadUrl(mode, material.id, version));
      } catch (error) {
        toast(error.message || '获取预览失败', 'error');
      }
    }));
    view.querySelectorAll('[data-restore-version]').forEach((btn) => btn.addEventListener('click', async () => {
      const version = Number(btn.dataset.restoreVersion);
      const ok = await confirm({ title: '回滚版本', message: `将当前版本回滚到 v${version}？`, confirmText: '回滚' });
      if (!ok) return;
      try {
        await api.post(`${base}/material-restore`, { id: material.id, version });
        toast('已回滚', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '回滚失败', 'error');
      }
    }));
    view.querySelectorAll('[data-delete-version]').forEach((btn) => btn.addEventListener('click', async () => {
      const version = Number(btn.dataset.deleteVersion);
      const ok = await confirm({ title: '删除版本', message: `确定删除历史版本 v${version} 及其文件？`, confirmText: '删除', danger: true });
      if (!ok) return;
      try {
        await api.del(`${base}/material-version?id=${encodeURIComponent(material.id)}&version=${version}`);
        toast('版本已删除', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '删除失败', 'error');
      }
    }));

    view.querySelector('[data-add-item]')?.addEventListener('click', () => openAddItemModal(material.id, mode));
    view.querySelectorAll('[data-item-preview]').forEach((btn) => btn.addEventListener('click', () => previewItem(material.id, btn.dataset.itemPreview, mode)));
    view.querySelectorAll('[data-set-preview]').forEach((btn) => btn.addEventListener('click', async () => {
      try {
        await api.put(`${base}/material-preview-item`, { id: material.id, itemId: btn.dataset.setPreview });
        toast('已设为预览主文件', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '设置失败', 'error');
      }
    }));
    view.querySelector('[data-unset-preview]')?.addEventListener('click', async () => {
      try {
        await api.put(`${base}/material-preview-item`, { id: material.id, itemId: '' });
        toast('已取消预览主文件', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '操作失败', 'error');
      }
    });
    view.querySelectorAll('[data-item-rename]').forEach((btn) => btn.addEventListener('click', () => {
      const item = d.items.find((it) => it.id === btn.dataset.itemRename);
      if (!item) return;
      openModal({
        title: '重命名子物料',
        body: `
          <div class="mat-field"><span>子物料名称</span><input class="mat-input" data-name value="${esc(item.name)}" /></div>
          <div class="mat-dialog-actions"><button class="btn" data-close type="button">取消</button><button class="btn btn-primary" data-save type="button">保存</button></div>`,
        onMount: (overlay, close) => {
          overlay.querySelector('[data-save]').addEventListener('click', async () => {
            try {
              await api.put(`${base}/item`, { materialId: material.id, itemId: item.id, name: overlay.querySelector('[data-name]').value.trim() });
              close();
              toast('已重命名', 'success');
              await openDetail(material.id, mode);
            } catch (error) {
              toast(error.message || '重命名失败', 'error');
            }
          });
        },
      });
    }));
    view.querySelectorAll('[data-item-new-version]').forEach((btn) => btn.addEventListener('click', () => {
      const item = d.items.find((it) => it.id === btn.dataset.itemNewVersion);
      if (item) openNewVersionModal({ type: 'item', materialId: material.id, itemId: item.id, name: item.name }, mode);
    }));
    view.querySelectorAll('[data-item-versions]').forEach((btn) => btn.addEventListener('click', async () => {
      const itemId = btn.dataset.itemVersions;
      if (d.expandedItems.has(itemId)) {
        d.expandedItems.delete(itemId);
        renderDetail();
        mountDetailPreview();
        return;
      }
      try {
        const data = await api.get(`${base}/item-versions`, { materialId: material.id, itemId });
        d.itemVersions[itemId] = data.records || [];
        d.expandedItems.add(itemId);
        renderDetail();
        mountDetailPreview();
      } catch (error) {
        toast(error.message || '加载版本失败', 'error');
      }
    }));
    view.querySelectorAll('[data-item-preview-version]').forEach((btn) => btn.addEventListener('click', () => {
      const [itemId, version] = btn.dataset.itemPreviewVersion.split(':');
      previewItem(material.id, itemId, mode, Number(version));
    }));
    view.querySelectorAll('[data-item-restore]').forEach((btn) => btn.addEventListener('click', async () => {
      const [itemId, version] = btn.dataset.itemRestore.split(':');
      const ok = await confirm({ title: '回滚子物料版本', message: `将该子物料回滚到 v${version}？`, confirmText: '回滚' });
      if (!ok) return;
      try {
        await api.post(`${base}/item-restore`, { materialId: material.id, itemId, version: Number(version) });
        toast('已回滚', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '回滚失败', 'error');
      }
    }));
    view.querySelectorAll('[data-item-delete-version]').forEach((btn) => btn.addEventListener('click', async () => {
      const [itemId, version] = btn.dataset.itemDeleteVersion.split(':');
      const ok = await confirm({ title: '删除历史版本', message: `确定删除该子物料的历史版本 v${version}？`, confirmText: '删除', danger: true });
      if (!ok) return;
      try {
        await api.del(`${base}/item-version?materialId=${encodeURIComponent(material.id)}&itemId=${encodeURIComponent(itemId)}&version=${version}`);
        toast('版本已删除', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '删除失败', 'error');
      }
    }));
    view.querySelectorAll('[data-item-delete]').forEach((btn) => btn.addEventListener('click', async () => {
      const item = d.items.find((it) => it.id === btn.dataset.itemDelete);
      if (!item) return;
      const ok = await confirm({ title: '删除子物料', message: `确定删除子物料「${item.name}」及其全部版本与文件？`, confirmText: '删除', danger: true });
      if (!ok) return;
      try {
        await api.del(`${base}/item?materialId=${encodeURIComponent(material.id)}&itemId=${encodeURIComponent(item.id)}`);
        toast('子物料已删除', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '删除失败', 'error');
      }
    }));

    view.querySelectorAll('[data-item-share]').forEach((btn) => btn.addEventListener('click', () => {
      const item = d.items.find((it) => it.id === btn.dataset.itemShare);
      if (item) openItemShareModal(material, item, mode, base);
    }));

    view.querySelector('[data-create-share]')?.addEventListener('click', async () => {
      const rawHours = view.querySelector('[data-share-hours]').value;
      const note = view.querySelector('[data-share-note]').value.trim();
      try {
        await api.post(`${base}/shares`, {
          materialId: material.id,
          expiresInHours: rawHours ? Number(rawHours) : null,
          note,
        });
        toast('分享链接已创建', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '创建失败', 'error');
      }
    });
    view.querySelectorAll('[data-copy-share]').forEach((btn) => btn.addEventListener('click', () => copyText(btn.dataset.copyShare)));
    view.querySelectorAll('[data-revoke-share]').forEach((btn) => btn.addEventListener('click', async () => {
      const ok = await confirm({ title: '撤销分享', message: '撤销后该链接立即失效，确定继续？', confirmText: '撤销', danger: true });
      if (!ok) return;
      try {
        await api.del(`${base}/share?materialId=${encodeURIComponent(material.id)}&shareId=${encodeURIComponent(btn.dataset.revokeShare)}`);
        toast('分享已撤销', 'success');
        await openDetail(material.id, mode);
      } catch (error) {
        toast(error.message || '撤销失败', 'error');
      }
    }));
  }

  function openItemShareModal(material, item, mode, base) {
    openModal({
      title: `分享外链 · ${item.name}`,
      body: '<div data-item-share-body><div class="mat-loading">正在加载分享链接…</div></div>',
      onMount: (overlay) => {
        const body = overlay.querySelector('[data-item-share-body]');
        const loadAndRender = async () => {
          let shares = [];
          try {
            const data = await api.get(`${base}/shares`, { materialId: material.id });
            shares = (data.records || []).filter((share) => (share.itemId || '') === item.id);
          } catch (error) {
            shares = [];
          }
          const rows = shares.map((share) => {
            const link = `${location.origin}${location.pathname}#/plugin/material?share=${encodeURIComponent(share.token)}`;
            return `<div class="mat-share-row">
              <div>
                <strong>${esc(share.note || '无备注')}</strong>
                <div class="mat-note">创建人 ${esc(share.createdByName || '-')} · ${share.expiresAt ? `到期 ${fmtTime(share.expiresAt)}` : '永久有效'} ${share.expired ? '<span class="mat-chip is-danger">已过期</span>' : ''}</div>
              </div>
              <div class="mat-actions">
                <button class="btn mat-btn-sm" data-item-share-copy="${esc(link)}" type="button">复制链接</button>
                <button class="btn mat-btn-sm" data-item-share-revoke="${esc(share.token)}" type="button">撤销</button>
              </div>
            </div>`;
          }).join('');
          body.innerHTML = `
            <div class="mat-share-form">
              <select class="mat-select" data-item-share-hours>
                <option value="">永久有效</option>
                <option value="24">24 小时</option>
                <option value="72">72 小时</option>
                <option value="168">7 天</option>
                <option value="720">30 天</option>
              </select>
              <input class="mat-input" data-item-share-note placeholder="备注（可选，最多 100 字）" />
              <button class="btn btn-primary mat-btn-sm" data-item-share-create type="button">创建分享</button>
            </div>
            ${rows || '<p class="mat-note">该子物料暂无分享链接</p>'}`;
          body.querySelector('[data-item-share-create]')?.addEventListener('click', async () => {
            const rawHours = body.querySelector('[data-item-share-hours]').value;
            const note = body.querySelector('[data-item-share-note]').value.trim();
            try {
              await api.post(`${base}/shares`, {
                materialId: material.id,
                itemId: item.id,
                expiresInHours: rawHours ? Number(rawHours) : null,
                note,
              });
              toast('子物料分享链接已创建', 'success');
              await loadAndRender();
            } catch (error) {
              toast(error.message || '创建失败', 'error');
            }
          });
          body.querySelectorAll('[data-item-share-copy]').forEach((btn) => btn.addEventListener('click', () => copyText(btn.dataset.itemShareCopy)));
          body.querySelectorAll('[data-item-share-revoke]').forEach((btn) => btn.addEventListener('click', async () => {
            const ok = await confirm({ title: '撤销分享', message: '撤销后该链接立即失效，确定继续？', confirmText: '撤销', danger: true });
            if (!ok) return;
            try {
              await api.del(`${base}/share?materialId=${encodeURIComponent(material.id)}&shareId=${encodeURIComponent(btn.dataset.itemShareRevoke)}`);
              toast('分享已撤销', 'success');
              await loadAndRender();
            } catch (error) {
              toast(error.message || '撤销失败', 'error');
            }
          }));
        };
        loadAndRender();
      },
    });
  }

  function mountDetailPreview() {
    const box = view.querySelector('[data-preview-box]');
    const d = state.detail;
    if (!box || !d || !d.preview) return;
    renderPreviewInto(box, d.preview, downloadUrl(d.mode, d.id));
  }

  async function previewItem(materialId, itemId, mode, version) {
    const base = modeBase(mode);
    try {
      const params = { materialId, itemId };
      if (version) params.version = version;
      const preview = await api.get(`${base}/item-preview`, params);
      const download = `/api${base}/item-download?materialId=${encodeURIComponent(materialId)}&itemId=${encodeURIComponent(itemId)}${version ? `&version=${version}` : ''}`;
      openPreviewModal(preview.filename || '子物料预览', preview, download);
    } catch (error) {
      toast(error.message || '获取预览失败', 'error');
    }
  }

  async function enterFullscreenPreview(target) {
    if (!target) return;
    try {
      if (document.fullscreenElement) {
        await document.exitFullscreen();
        return;
      }
      if (typeof target.requestFullscreen === 'function') await target.requestFullscreen();
      else toast('当前浏览器不支持全屏显示', 'info');
    } catch {
      toast('无法进入全屏显示', 'error');
    }
  }

  function openPreviewModal(title, preview, download) {
    openModal({
      title,
      wide: true,
      body: `<div class="mat-preview-box" data-modal-preview style="min-height:220px"><div class="mat-loading">正在加载预览…</div></div>`,
      onMount: (overlay) => {
        renderPreviewInto(overlay.querySelector('[data-modal-preview]'), preview, download);
      },
    });
  }

  const PREVIEW_ASSET_BASE = '/plugin-assets/material/assets';

  function isLocalPreviewHost() {
    const host = String(location.hostname || '').toLowerCase();
    if (!host || host === 'localhost' || host === '127.0.0.1' || host === '::1' || host === '[::1]') return true;
    if (host.endsWith('.local') || host.endsWith('.localhost')) return true;
    if (/^10\./.test(host) || /^192\.168\./.test(host) || /^172\.(1[6-9]|2\d|3[01])\./.test(host)) return true;
    return false;
  }

  function localPreviewKind(preview) {
    if (!preview) return null;
    const ext = String(preview.ext || '').toLowerCase();
    if (preview.kind === 'pdf') return 'pdf';
    if (preview.kind !== 'office') return null;
    if (ext === 'docx') return 'docx';
    if (['xlsx', 'xls', 'ods', 'et'].includes(ext)) return 'xlsx';
    if (ext === 'pptx') return 'pptx';
    return null;
  }

  function loadScriptOnce(src) {
    return new Promise((resolve, reject) => {
      const existing = document.querySelector(`script[data-mat-lib="${src}"]`);
      if (existing && existing.dataset.loaded === '1') return resolve();
      if (existing) {
        existing.addEventListener('load', () => resolve(), { once: true });
        existing.addEventListener('error', () => reject(new Error('预览组件加载失败')), { once: true });
        return;
      }
      const script = document.createElement('script');
      script.src = src;
      script.async = true;
      script.dataset.matLib = src;
      script.addEventListener('load', () => { script.dataset.loaded = '1'; resolve(); }, { once: true });
      script.addEventListener('error', () => reject(new Error('预览组件加载失败')), { once: true });
      document.head.append(script);
    });
  }

  async function ensureWindowGlobal(key, file) {
    if (window[key]) return window[key];
    await loadScriptOnce(`${PREVIEW_ASSET_BASE}/${file}`);
    if (!window[key]) throw new Error(`预览组件不可用：${key}`);
    return window[key];
  }

  let pdfjsModulePromise = null;
  async function loadPdfJs() {
    if (!pdfjsModulePromise) {
      pdfjsModulePromise = import(`${PREVIEW_ASSET_BASE}/pdf.min.mjs`).then((mod) => {
        const pdfjs = mod.default || mod;
        if (pdfjs.GlobalWorkerOptions) {
          pdfjs.GlobalWorkerOptions.workerSrc = `${PREVIEW_ASSET_BASE}/pdf.worker.min.mjs`;
        }
        return pdfjs;
      }).catch((error) => {
        pdfjsModulePromise = null;
        throw error;
      });
    }
    return pdfjsModulePromise;
  }

  async function fetchPreviewBuffer(url) {
    const response = await fetch(url, { credentials: 'same-origin' });
    if (!response.ok) throw new Error(response.status === 403 ? '没有权限读取该文件' : `读取文件失败（${response.status}）`);
    return response.arrayBuffer();
  }

  function sanitizePreviewHtml(html) {
    const template = document.createElement('template');
    template.innerHTML = html || '';
    template.content.querySelectorAll('script, style, iframe, object, embed, link, meta, base, form, input, textarea, button, svg, math').forEach((el) => el.remove());
    template.content.querySelectorAll('*').forEach((el) => {
      Array.from(el.attributes).forEach((attr) => {
        const name = attr.name.toLowerCase();
        const value = String(attr.value || '');
        if (name.startsWith('on') || name === 'srcdoc') {
          el.removeAttribute(attr.name);
        } else if ((name === 'href' || name === 'src' || name === 'xlink:href')
          && /^\s*(javascript|vbscript|data:text\/html)/i.test(value)) {
          el.removeAttribute(attr.name);
        } else if (name === 'style' && /url\s*\(|expression\s*\(/i.test(value)) {
          el.removeAttribute(attr.name);
        }
      });
      if (el.tagName === 'A') {
        el.setAttribute('target', '_blank');
        el.setAttribute('rel', 'noopener noreferrer');
      }
    });
    return template.innerHTML;
  }

  function resetPreviewUrls(container) {
    (container._matUrls || []).forEach((url) => {
      try { URL.revokeObjectURL(url); } catch {}
    });
    container._matUrls = [];
  }

  async function renderPdfPreview(target, url) {
    const pdfjs = await loadPdfJs();
    const buffer = await fetchPreviewBuffer(url);
    const doc = await pdfjs.getDocument({ data: new Uint8Array(buffer), isEvalSupported: false }).promise;
    const wrapper = document.createElement('div');
    wrapper.className = 'mat-pdf-preview';
    const maxPages = Math.min(doc.numPages, 80);
    const available = Math.max(420, target.clientWidth || 760);
    for (let pageNumber = 1; pageNumber <= maxPages; pageNumber++) {
      const page = await doc.getPage(pageNumber);
      const baseViewport = page.getViewport({ scale: 1 });
      const scale = Math.max(0.6, Math.min(2.2, available / baseViewport.width));
      const viewport = page.getViewport({ scale });
      const canvas = document.createElement('canvas');
      canvas.width = Math.floor(viewport.width);
      canvas.height = Math.floor(viewport.height);
      canvas.style.width = '100%';
      canvas.style.height = 'auto';
      const context = canvas.getContext('2d');
      await page.render({ canvasContext: context, viewport }).promise;
      wrapper.append(canvas);
    }
    if (doc.numPages > maxPages) {
      const note = document.createElement('div');
      note.className = 'mat-preview-loading-note';
      note.textContent = `仅显示前 ${maxPages} 页，共 ${doc.numPages} 页，请下载查看完整内容`;
      wrapper.append(note);
    }
    target.innerHTML = '';
    target.append(wrapper);
  }

  async function renderDocxPreview(target, url) {
    const mammoth = await ensureWindowGlobal('mammoth', 'mammoth.browser.min.js');
    const buffer = await fetchPreviewBuffer(url);
    const result = await mammoth.convertToHtml({ arrayBuffer: buffer });
    if (!result || !result.value || !result.value.trim()) throw new Error('未从文档中提取到可显示内容');
    target.innerHTML = `<div class="mat-docx-preview">${sanitizePreviewHtml(result.value)}</div>`;
  }

  async function renderXlsxPreview(target, url) {
    const XLSX = await ensureWindowGlobal('XLSX', 'xlsx.full.min.js');
    const buffer = await fetchPreviewBuffer(url);
    const workbook = XLSX.read(new Uint8Array(buffer), { type: 'array', cellDates: true, sheetRows: 2000 });
    const sheets = (workbook.SheetNames || []).filter((sheetName) => workbook.Sheets[sheetName]);
    if (!sheets.length) throw new Error('工作簿中没有可显示的工作表');
    target.innerHTML = `<div class="mat-xlsx-preview">
      <div class="mat-xlsx-tabs">${sheets.map((sheetName, index) => `<button type="button" class="mat-xlsx-tab ${index === 0 ? 'is-active' : ''}" data-xlsx-sheet="${index}">${esc(sheetName)}</button>`).join('')}</div>
      <div class="mat-xlsx-body" data-xlsx-body></div>
    </div>`;
    const body = target.querySelector('[data-xlsx-body]');
    const showSheet = (index) => {
      target.querySelectorAll('[data-xlsx-sheet]').forEach((btn) => {
        btn.classList.toggle('is-active', Number(btn.dataset.xlsxSheet) === index);
      });
      const html = XLSX.utils.sheet_to_html(workbook.Sheets[sheets[index]], { editable: false });
      const template = document.createElement('template');
      template.innerHTML = html;
      const table = template.content.querySelector('table');
      if (!table) {
        body.innerHTML = '<div class="mat-loading">（空工作表）</div>';
        return;
      }
      body.innerHTML = sanitizePreviewHtml(table.outerHTML);
    };
    target.querySelectorAll('[data-xlsx-sheet]').forEach((btn) => {
      btn.addEventListener('click', () => showSheet(Number(btn.dataset.xlsxSheet)));
    });
    showSheet(0);
  }

  function parseXmlDocument(text) {
    return new DOMParser().parseFromString(text || '', 'application/xml');
  }

  function xmlElementsByLocalName(root, localName) {
    return Array.from(root.getElementsByTagName('*')).filter((el) => el.localName === localName);
  }

  async function renderPptxPreview(target, url) {
    const JSZip = await ensureWindowGlobal('JSZip', 'jszip.min.js');
    const buffer = await fetchPreviewBuffer(url);
    const zip = await JSZip.loadAsync(buffer);
    const slidePaths = [];
    const presFile = zip.file('ppt/presentation.xml');
    const presRels = zip.file('ppt/_rels/presentation.xml.rels');
    if (presFile && presRels) {
      const presXml = parseXmlDocument(await presFile.async('string'));
      const relsXml = parseXmlDocument(await presRels.async('string'));
      const relMap = new Map();
      xmlElementsByLocalName(relsXml, 'Relationship').forEach((rel) => {
        relMap.set(rel.getAttribute('Id'), rel.getAttribute('Target'));
      });
      xmlElementsByLocalName(presXml, 'sldId').forEach((sld) => {
        const rid = sld.getAttribute('r:id')
          || sld.getAttributeNS('http://schemas.openxmlformats.org/officeDocument/2006/relationships', 'id');
        const relTarget = relMap.get(rid);
        if (!relTarget) return;
        let path = String(relTarget).replace(/\\/g, '/');
        if (path.startsWith('/')) path = path.slice(1);
        else if (path.startsWith('../')) path = 'ppt/' + path.slice(3);
        else path = 'ppt/' + path.replace(/^\.\//, '');
        if (zip.file(path)) slidePaths.push(path);
      });
    }
    if (!slidePaths.length) {
      const fallback = Object.keys(zip.files)
        .filter((path) => /^ppt\/slides\/slide\d+\.xml$/.test(path))
        .sort((a, b) => Number(a.match(/(\d+)\.xml$/)[1]) - Number(b.match(/(\d+)\.xml$/)[1]));
      slidePaths.push(...fallback);
    }
    if (!slidePaths.length) throw new Error('未找到幻灯片内容');
    const imageMimes = { png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', bmp: 'image/bmp', webp: 'image/webp', svg: 'image/svg+xml' };
    const limit = Math.min(slidePaths.length, 100);
    const slides = [];
    for (let index = 0; index < limit; index++) {
      const slidePath = slidePaths[index];
      const slideXml = parseXmlDocument(await zip.file(slidePath).async('string'));
      const lines = xmlElementsByLocalName(slideXml, 'p')
        .map((node) => String(node.textContent || '').trim())
        .filter((line) => line.length > 0)
        .slice(0, 200);
      const slideName = slidePath.split('/').pop();
      const slideRelsPath = `ppt/slides/_rels/${slideName}.rels`;
      const images = [];
      const slideRelsFile = zip.file(slideRelsPath);
      if (slideRelsFile) {
        const relsXml = parseXmlDocument(await slideRelsFile.async('string'));
        for (const rel of xmlElementsByLocalName(relsXml, 'Relationship')) {
          const targetRel = String(rel.getAttribute('Target') || '').replace(/\\/g, '/');
          if (!/\.(png|jpe?g|gif|bmp|webp|svg)$/i.test(targetRel)) continue;
          const mediaPath = targetRel.startsWith('/') ? targetRel.slice(1)
            : targetRel.startsWith('../') ? 'ppt/' + targetRel.slice(3)
              : `ppt/slides/${targetRel}`;
          const mediaFile = zip.file(mediaPath);
          if (!mediaFile) continue;
          const ext = mediaPath.split('.').pop().toLowerCase();
          const bytes = await mediaFile.async('uint8array');
          const blobUrl = URL.createObjectURL(new Blob([bytes], { type: imageMimes[ext] || 'application/octet-stream' }));
          target._matUrls.push(blobUrl);
          images.push(blobUrl);
        }
      }
      slides.push({ index: index + 1, lines, images });
    }
    target.innerHTML = `<div class="mat-pptx-preview">${slides.map((slide) => `
      <section class="mat-pptx-slide">
        <h4>第 ${slide.index} 页</h4>
        ${slide.lines.length ? `<p class="mat-pptx-text">${esc(slide.lines.join('\n'))}</p>` : '<p class="mat-pptx-text mat-preview-loading-note">（本页无文本内容）</p>'}
        ${slide.images.length ? `<div class="mat-pptx-images">${slide.images.map((src) => `<img src="${src}" alt="" />`).join('')}</div>` : ''}
      </section>`).join('')}${slidePaths.length > limit ? `<div class="mat-preview-loading-note">仅显示前 ${limit} 页，共 ${slidePaths.length} 页</div>` : ''}</div>`;
  }

  function previewFullscreenButton() {
    return `<button class="btn mat-btn-sm" data-preview-fullscreen type="button">${icon('eye')}全屏展示</button>`;
  }

  function previewDownloadLink(download, preview) {
    return downloadLinkHtml(download, '下载文件', 'btn mat-btn-sm', 'download', preview?.filename || '');
  }

  function previewShellHtml(contentHtml, statusText, actionsHtml) {
    return `<div class="mat-preview-view">
      <div class="mat-preview-main" data-preview-main>${contentHtml}</div>
      <div class="mat-preview-bar">
        <span class="mat-preview-bar-text">${esc(statusText)}</span>
        <div class="mat-preview-actions">${actionsHtml}</div>
      </div>
    </div>`;
  }

  function bindPreviewShellActions(container, toggleHandler) {
    container.querySelector('[data-preview-fullscreen]')?.addEventListener('click', () => {
      enterFullscreenPreview(container.querySelector('.mat-preview-view'));
    });
    container.querySelector('[data-preview-toggle]')?.addEventListener('click', () => {
      if (toggleHandler) toggleHandler();
    });
  }

  async function fillLocalPreviewContent(main, url, localKind) {
    const renderer = localKind === 'pdf' ? renderPdfPreview
      : localKind === 'docx' ? renderDocxPreview
        : localKind === 'xlsx' ? renderXlsxPreview
          : localKind === 'pptx' ? renderPptxPreview : null;
    if (!renderer) {
      main.innerHTML = '<div class="mat-preview-empty"><span>该格式暂不支持本地解析预览</span></div>';
      return;
    }
    main.innerHTML = '<div class="mat-loading">正在本地解析预览…</div>';
    try {
      await renderer(main, url);
    } catch (error) {
      main.innerHTML = `<div class="mat-preview-empty"><span>${esc(error.message || '文件解析失败')}</span></div>`;
    }
  }

  async function renderPreviewInto(container, preview, download, forcedMode) {
    if (!container) return;
    resetPreviewUrls(container);
    if (!preview) {
      container.innerHTML = '<div class="mat-preview-empty"><span>无法预览</span></div>';
      return;
    }
    const url = preview.url || '';
    const name = preview.filename || preview.ext || '文件';
    if (preview.mode === 'NONE' || !preview.kind) {
      container.innerHTML = previewShellHtml(
        `<div class="mat-preview-empty"><span>${esc(preview.message || '该格式暂不支持在线预览，请下载后查看')}</span></div>`,
        '该文件暂不支持在线预览',
        previewDownloadLink(download, preview),
      );
      return;
    }
    if (preview.kind === 'image' || preview.kind === 'video' || preview.kind === 'audio') {
      const media = preview.kind === 'image' ? `<img src="${url}" alt="${esc(name)}" />`
        : preview.kind === 'video' ? `<video src="${url}" controls preload="metadata"></video>`
          : `<audio src="${url}" controls preload="metadata"></audio>`;
      const status = preview.kind === 'image' ? '图片预览' : preview.kind === 'video' ? '视频预览' : '音频预览';
      container.innerHTML = previewShellHtml(media, status, `${previewFullscreenButton()}${previewDownloadLink(download, preview)}`);
      bindPreviewShellActions(container);
      return;
    }
    if (preview.kind === 'office' || preview.kind === 'pdf') {
      const localKind = localPreviewKind(preview);
      const hasEmbed = Boolean(preview.embedUrl);
      const hasLocal = Boolean(localKind);
      let mode = forcedMode;
      if (mode !== 'online' && mode !== 'local') {
        if (!isLocalPreviewHost() && hasEmbed) mode = 'online';
        else if (hasLocal) mode = 'local';
        else mode = hasEmbed ? 'online' : 'none';
      }
      if (mode === 'online' && !hasEmbed) mode = hasLocal ? 'local' : 'none';
      if (mode === 'local' && !hasLocal) mode = hasEmbed ? 'online' : 'none';
      if (mode === 'none') {
        container.innerHTML = previewShellHtml(
          `<div class="mat-preview-empty"><span>该格式暂不支持在线预览，请下载后查看</span></div>`,
          '暂不支持预览',
          previewDownloadLink(download, preview),
        );
        return;
      }
      const toggleButton = mode === 'online' && hasLocal
        ? `<button class="btn mat-btn-sm" data-preview-toggle type="button">本地解析预览</button>`
        : mode === 'local' && hasEmbed
          ? `<button class="btn mat-btn-sm" data-preview-toggle type="button">切回在线预览</button>`
          : '';
      const extra = preview.kind === 'pdf' && mode === 'local'
        ? `<a class="btn mat-btn-sm" href="${url}" target="_blank" rel="noopener">${icon('external')}浏览器打开</a>` : '';
      const status = mode === 'online' ? '正在使用在线文档查看器预览' : '当前使用本地解析预览';
      const actions = `${toggleButton}${previewFullscreenButton()}${extra}${previewDownloadLink(download, preview)}`;
      if (mode === 'online') {
        const iframe = `<iframe class="mat-office-frame" src="${esc(preview.embedUrl)}" title="${esc(name)} 在线预览" loading="lazy"></iframe>`;
        container.innerHTML = previewShellHtml(iframe, status, actions);
        bindPreviewShellActions(container, () => renderPreviewInto(container, preview, download, 'local'));
        return;
      }
      container.innerHTML = previewShellHtml('<div class="mat-loading">正在本地解析预览…</div>', status, actions);
      bindPreviewShellActions(container, () => renderPreviewInto(container, preview, download, 'online'));
      await fillLocalPreviewContent(container.querySelector('[data-preview-main]'), url, localKind);
      return;
    }
    if (preview.kind === 'text') {
      container.innerHTML = previewShellHtml(
        '<div class="mat-loading">正在读取文本…</div>',
        '文本预览',
        `${previewFullscreenButton()}${previewDownloadLink(download, preview)}`,
      );
      bindPreviewShellActions(container);
      const main = container.querySelector('[data-preview-main]');
      try {
        const response = await fetch(url, { credentials: 'same-origin' });
        if (!response.ok) throw new Error(`读取失败（${response.status}）`);
        const text = await response.text();
        main.innerHTML = `<pre class="mat-text-preview">${esc(text.slice(0, 500000))}</pre>`;
      } catch (error) {
        main.innerHTML = `<div class="mat-preview-empty"><span>${esc(error.message || '文本读取失败')}</span></div>`;
      }
      return;
    }
    container.innerHTML = previewShellHtml(
      `<div class="mat-preview-empty"><span>该格式暂不支持在线预览</span></div>`,
      '暂不支持预览',
      previewDownloadLink(download, preview),
    );
  }

  function backToList() {
    const backTo = state.detail?.backTo || (state.tab === 'admin' ? 'admin' : 'library');
    state.detail = null;
    state.view = 'list';
    if (backTo === 'admin') {
      state.tab = 'admin';
      loadAdminList();
    } else {
      state.tab = 'library';
      loadLibrary();
    }
  }

  // ---------- 管理后台 ----------

  async function loadAdminList() {
    state.admin.loading = true;
    renderAdmin();
    try {
      const [cats, data] = await Promise.all([
        loadCategories(true),
        api.get(`${ADMIN}/materials`, {
          keyword: state.admin.keyword,
          type: state.admin.type,
          categoryId: state.admin.categoryId,
          status: state.admin.status,
          owner: state.admin.owner,
          page: state.admin.page,
          size: state.admin.size,
        }),
      ]);
      if (disposed) return;
      state.admin.data = data;
      state.admin.loading = false;
      renderAdmin();
      loadCovers(data.records || [], 'admin');
    } catch (error) {
      state.admin.loading = false;
      state.admin.data = { records: [], total: 0, page: state.admin.page, size: state.admin.size };
      renderAdmin();
      toast(error.message || '加载失败', 'error');
    }
  }

  async function loadDepartments(force = false) {
    if (!force && state.departments.length) return state.departments;
    try {
      const data = await api.get('/admin/departments');
      state.departments = data.items || [];
    } catch {
      state.departments = [];
    }
    return state.departments;
  }

  function categoryVisibilityHtml(visibility = 'PUBLIC', deptIds = []) {
    const depts = state.departments;
    return `
      <div class="mat-field is-wide">
        <span>分类可见范围</span>
        <select class="mat-select" data-cat-visibility>
          <option value="PUBLIC" ${(!visibility || visibility === 'PUBLIC') ? 'selected' : ''}>公开（所有登录用户可见）</option>
          <option value="DEPT" ${visibility === 'DEPT' ? 'selected' : ''}>仅指定部门可见</option>
          <option value="PRIVATE" ${visibility === 'PRIVATE' ? 'selected' : ''}>仅管理员可见</option>
        </select>
        <p class="mat-note">未知部门或用户：受限分类只对授权成员显示，分类下的物料对非属主同步受限。</p>
      </div>
      <div class="mat-field is-wide" data-cat-dept-field ${visibility === 'DEPT' ? '' : 'hidden'}>
        <span>可见部门</span>
        <div class="mat-dept-grid">
          ${depts.length ? depts.map((dept) => `
            <label class="mat-check-row">
              <input type="checkbox" value="${esc(dept.id)}" ${deptIds.includes(dept.id) ? 'checked' : ''} />
              <span>${esc(dept.name)}</span>
            </label>`).join('') : '<span class="mat-note">暂无可用部门</span>'}
        </div>
      </div>`;
  }

  function bindCategoryVisibility(container) {
    const select = container.querySelector('[data-cat-visibility]');
    const deptField = container.querySelector('[data-cat-dept-field]');
    select?.addEventListener('change', () => {
      if (deptField) deptField.hidden = select.value !== 'DEPT';
    });
    return () => {
      const visibility = select?.value || 'PUBLIC';
      const deptIds = visibility === 'DEPT'
        ? Array.from(container.querySelectorAll('[data-cat-dept-field] input[type="checkbox"]:checked') || []).map((el) => el.value)
        : [];
      const deptNames = deptIds.map((id) => state.departments.find((dept) => String(dept.id) === String(id))?.name || id);
      return { visibility, deptIds, deptNames };
    };
  }

  function categoryScopeText(cat) {
    const visibility = cat.visibility || 'PUBLIC';
    if (visibility === 'DEPT') {
      const names = cat.deptNames?.length ? cat.deptNames : (cat.deptIds || []);
      return `仅部门可见${names.length ? `：${names.join('、')}` : ''}`;
    }
    if (visibility === 'PRIVATE') return '仅管理员可见';
    return '公开';
  }

  async function loadAdminCategories() {
    try {
      const [data] = await Promise.all([
        api.get(`${ADMIN}/categories`),
        loadDepartments(true),
      ]);
      state.categories = data.records || [];
    } catch (error) {
      toast(error.message || '加载分类失败', 'error');
    }
    renderAdmin();
  }

  function renderAdmin() {
    if (state.tab !== 'admin') return;
    if (state.view === 'detail') return renderDetail();
    if (state.adminSub === 'categories') {
      const rows = state.categories.map((cat) => `
        <tr>
          <td><strong style="color:var(--navy)">${esc(cat.name)}</strong></td>
          <td><span class="mat-chip ${cat.visibility === 'PUBLIC' || !cat.visibility ? 'is-ok' : cat.visibility === 'DEPT' ? 'is-warn' : 'is-danger'}">${esc(categoryScopeText(cat))}</span></td>
          <td>${cat.materials || 0}</td>
          <td>${fmtTime(cat.createdAt)}</td>
          <td><div class="mat-actions">
            <button class="btn mat-btn-sm" data-cat-edit="${esc(cat.id)}" type="button">编辑</button>
            <button class="btn mat-btn-sm" data-cat-delete="${esc(cat.id)}" type="button">删除</button>
          </div></td>
        </tr>`).join('');
      setBodyHtml(`
        <div class="mat-subtabs">
          <button class="btn mat-btn-sm" data-admin-sub="materials" type="button">物料管理</button>
          <button class="btn btn-primary mat-btn-sm" data-admin-sub="categories" type="button">分类管理</button>
        </div>
        <div class="mat-panel">
          <div class="mat-panel-head">
            <div><h2>分类管理</h2><p>物料可关联多个分类；可按分类设置可见范围，受限分类及其中物料仅对授权成员可见；删除前需要先移出该分类下的全部物料</p></div>
            <button class="btn btn-primary mat-btn-sm" data-cat-create type="button">${icon('plus')}新建分类</button>
          </div>
          <div class="mat-table-wrap">
            <table class="mat-table">
              <thead><tr><th>名称</th><th>可见范围</th><th>物料数</th><th>创建时间</th><th>操作</th></tr></thead>
              <tbody>${rows || '<tr><td colspan="5">暂无分类</td></tr>'}</tbody>
            </table>
          </div>
        </div>`);
      bindAdminSubtabs();
      view.querySelector('[data-cat-create]')?.addEventListener('click', () => openCategoryModal(null));
      view.querySelectorAll('[data-cat-edit]').forEach((btn) => btn.addEventListener('click', () => {
        const cat = state.categories.find((c) => c.id === btn.dataset.catEdit);
        if (cat) openCategoryModal(cat);
      }));
      view.querySelectorAll('[data-cat-delete]').forEach((btn) => btn.addEventListener('click', async () => {
        const cat = state.categories.find((c) => c.id === btn.dataset.catDelete);
        if (!cat) return;
        const ok = await confirm({ title: '删除分类', message: `确定删除分类「${cat.name}」？`, confirmText: '删除', danger: true });
        if (!ok) return;
        try {
          await api.del(`${ADMIN}/category?id=${encodeURIComponent(cat.id)}`);
          toast('分类已删除', 'success');
          await loadAdminCategories();
        } catch (error) {
          toast(error.message || '删除失败', 'error');
        }
      }));
      return;
    }

    const a = state.admin;
    const cats = state.categories;
    const totalPages = Math.max(1, Math.ceil((a.data?.total || 0) / a.size));
    const records = a.data?.records || [];
    const selected = a.selected;
    const rows = records.map((item) => `
      <tr>
        <td><input type="checkbox" data-row-check value="${esc(item.id)}" ${selected.has(item.id) ? 'checked' : ''} /></td>
        <td>
          <strong style="color:var(--navy)">${esc(item.name)}</strong>
          ${item.mainFilePresent ? '' : '<span class="mat-chip" style="margin-left:6px">组合物料</span>'}
        </td>
        <td>${esc(item.mainFilePresent ? typeLabel(item.type) : `组合 · ${item.itemCount || 0}`)}</td>
        <td>${(item.categories || []).map((c) => `<span class="mat-chip is-strong">${esc(c.name)}</span>`).join(' ') || '-'}</td>
        <td>${esc(item.ownerName || '-')}</td>
        <td>${item.mainFilePresent ? `v${item.currentVersion} · ${fmtSize(item.size)}` : `${item.itemCount || 0} 个子物料`}</td>
        <td><span class="mat-chip ${item.status === 'ARCHIVED' ? 'is-warn' : 'is-ok'}">${STATUS_LABELS[item.status] || item.status}</span></td>
        <td>${fmtTime(item.updatedAt)}</td>
        <td>
          <div class="mat-actions">
            <button class="btn mat-btn-sm" data-admin-open="${esc(item.id)}" type="button">查看</button>
            <button class="btn mat-btn-sm" data-admin-edit="${esc(item.id)}" type="button">编辑</button>
            <button class="btn mat-btn-sm" data-admin-status="${esc(item.id)}:${item.status === 'ARCHIVED' ? 'ACTIVE' : 'ARCHIVED'}" type="button">${item.status === 'ARCHIVED' ? '恢复' : '归档'}</button>
            <button class="btn mat-btn-sm" data-admin-delete="${esc(item.id)}" type="button">删除</button>
          </div>
        </td>
      </tr>`).join('');

    setBodyHtml(`
      <div class="mat-subtabs">
        <button class="btn btn-primary mat-btn-sm" data-admin-sub="materials" type="button">物料管理</button>
        <button class="btn mat-btn-sm" data-admin-sub="categories" type="button">分类管理</button>
      </div>
      <div class="mat-toolbar">
        <div class="mat-toolbar-left">
          <input class="mat-input mat-search" data-admin-keyword placeholder="搜索名称或分类…" value="${esc(a.keyword)}" />
          <select class="mat-select" data-admin-type>
            <option value="">全部类型</option>
            <option value="COMPOSITE" ${a.type === 'COMPOSITE' ? 'selected' : ''}>组合物料</option>
            ${TYPE_OPTIONS.map(([key, label]) => `<option value="${key}" ${a.type === key ? 'selected' : ''}>${label}</option>`).join('')}
          </select>
          <select class="mat-select" data-admin-category>
            <option value="">全部分类</option>
            ${cats.map((cat) => `<option value="${esc(cat.id)}" ${a.categoryId === cat.id ? 'selected' : ''}>${esc(cat.name)}</option>`).join('')}
          </select>
          <select class="mat-select" data-admin-status>
            <option value="">全部状态</option>
            <option value="ACTIVE" ${a.status === 'ACTIVE' ? 'selected' : ''}>正常</option>
            <option value="ARCHIVED" ${a.status === 'ARCHIVED' ? 'selected' : ''}>已归档</option>
          </select>
          <input class="mat-input" data-admin-owner placeholder="上传者" value="${esc(a.owner)}" style="width:120px" />
          <button class="btn mat-btn-sm" data-admin-search type="button">查询</button>
        </div>
        <div class="mat-toolbar-right">
          <button class="btn mat-btn-sm" data-admin-refresh type="button">${icon('refresh')}刷新</button>
        </div>
      </div>
      <div class="mat-batch-bar">
        <span>已选 <strong data-selected-count>${selected.size}</strong> 项</span>
        <button class="btn mat-btn-sm" data-batch-categories type="button" ${selected.size ? '' : 'disabled'}>批量分类</button>
        <button class="btn mat-btn-sm" data-batch-status="ARCHIVED" type="button" ${selected.size ? '' : 'disabled'}>批量归档</button>
        <button class="btn mat-btn-sm" data-batch-status="ACTIVE" type="button" ${selected.size ? '' : 'disabled'}>批量恢复</button>
        <button class="btn mat-btn-sm" data-batch-delete type="button" ${selected.size ? '' : 'disabled'}>批量删除</button>
        <label class="mat-check-row" style="margin-left:auto"><input type="checkbox" data-check-all ${records.length && records.every((r) => selected.has(r.id)) ? 'checked' : ''} /> 全选本页</label>
      </div>
      ${a.loading ? '<div class="mat-loading">正在加载物料…</div>' : (records.length ? `
        <div class="mat-table-wrap">
          <table class="mat-table" style="min-width:980px">
            <thead><tr><th style="width:32px"></th><th>名称</th><th>类型</th><th>分类</th><th>上传者</th><th>版本 / 大小</th><th>状态</th><th>更新时间</th><th>操作</th></tr></thead>
            <tbody>${rows}</tbody>
          </table>
        </div>
        <div class="mat-pager">
          <button class="btn mat-btn-sm" data-admin-page="prev" ${a.page <= 1 ? 'disabled' : ''} type="button">上一页</button>
          <span>第 ${a.page} / ${totalPages} 页 · 共 ${a.data?.total || 0} 项</span>
          <button class="btn mat-btn-sm" data-admin-page="next" ${a.page >= totalPages ? 'disabled' : ''} type="button">下一页</button>
        </div>` : '<div class="mat-empty"><h3>没有匹配的物料</h3><p>调整筛选条件后再试。</p></div>')}`);

    bindAdminSubtabs();
    const rerenderBatch = () => {
      view.querySelectorAll('[data-row-check]').forEach((check) => {
        check.checked = state.admin.selected.has(check.value);
      });
      const count = view.querySelector('[data-selected-count]');
      if (count) count.textContent = String(state.admin.selected.size);
      view.querySelectorAll('[data-batch-categories],[data-batch-status],[data-batch-delete]').forEach((btn) => {
        btn.disabled = state.admin.selected.size === 0;
      });
      const checkAll = view.querySelector('[data-check-all]');
      if (checkAll) checkAll.checked = records.length > 0 && records.every((r) => state.admin.selected.has(r.id));
    };
    view.querySelectorAll('[data-row-check]').forEach((check) => check.addEventListener('change', () => {
      if (check.checked) state.admin.selected.add(check.value);
      else state.admin.selected.delete(check.value);
      rerenderBatch();
    }));
    view.querySelector('[data-check-all]')?.addEventListener('change', (event) => {
      records.forEach((r) => {
        if (event.target.checked) state.admin.selected.add(r.id);
        else state.admin.selected.delete(r.id);
      });
      rerenderBatch();
    });

    const applyFilters = () => {
      state.admin.keyword = view.querySelector('[data-admin-keyword]').value.trim();
      state.admin.type = view.querySelector('[data-admin-type]').value;
      state.admin.categoryId = view.querySelector('[data-admin-category]').value;
      state.admin.status = view.querySelector('[data-admin-status]').value;
      state.admin.owner = view.querySelector('[data-admin-owner]').value.trim();
      state.admin.page = 1;
      loadAdminList();
    };
    view.querySelector('[data-admin-search]')?.addEventListener('click', applyFilters);
    view.querySelector('[data-admin-keyword]')?.addEventListener('keydown', (event) => { if (event.key === 'Enter') applyFilters(); });
    ['data-admin-type', 'data-admin-category', 'data-admin-status'].forEach((attr) => {
      view.querySelector(`[${attr}]`)?.addEventListener('change', applyFilters);
    });
    view.querySelector('[data-admin-refresh]')?.addEventListener('click', () => { state.categories = []; loadAdminList(); });
    view.querySelectorAll('[data-admin-page]').forEach((btn) => btn.addEventListener('click', () => {
      if (btn.disabled) return;
      state.admin.page += btn.dataset.adminPage === 'next' ? 1 : -1;
      loadAdminList();
    }));

    view.querySelectorAll('[data-admin-open]').forEach((btn) => btn.addEventListener('click', () => openDetail(btn.dataset.adminOpen, 'admin')));
    view.querySelectorAll('[data-admin-edit]').forEach((btn) => btn.addEventListener('click', () => {
      const item = records.find((r) => r.id === btn.dataset.adminEdit);
      if (item) openEditModal(item, 'admin');
    }));
    view.querySelectorAll('[data-admin-status]').forEach((btn) => btn.addEventListener('click', async () => {
      const [id, status] = btn.dataset.adminStatus.split(':');
      try {
        await api.put(`${ADMIN}/material-status`, { id, status });
        toast(status === 'ARCHIVED' ? '已归档' : '已恢复', 'success');
        await loadAdminList();
      } catch (error) {
        toast(error.message || '操作失败', 'error');
      }
    }));
    view.querySelectorAll('[data-admin-delete]').forEach((btn) => btn.addEventListener('click', async () => {
      const item = records.find((r) => r.id === btn.dataset.adminDelete);
      if (!item) return;
      const ok = await confirm({ title: '删除物料', message: `确定删除「${item.name}」及其全部版本/子物料文件？`, confirmText: '删除', danger: true });
      if (!ok) return;
      try {
        await api.del(`${ADMIN}/material?id=${encodeURIComponent(item.id)}`);
        state.admin.selected.delete(item.id);
        toast('物料已删除', 'success');
        state.categories = [];
        await loadAdminList();
      } catch (error) {
        toast(error.message || '删除失败', 'error');
      }
    }));

    view.querySelector('[data-batch-categories]')?.addEventListener('click', () => openBatchCategoryModal());
    view.querySelectorAll('[data-batch-status]').forEach((btn) => btn.addEventListener('click', async () => {
      if (!state.admin.selected.size) return;
      try {
        const result = await api.put(`${ADMIN}/batch-status`, { ids: Array.from(state.admin.selected), status: btn.dataset.batchStatus });
        toast(`已处理 ${result.succeeded} / ${result.total} 项`, result.failures?.length ? 'info' : 'success');
        state.admin.selected = new Set();
        await loadAdminList();
      } catch (error) {
        toast(error.message || '批量操作失败', 'error');
      }
    }));
    view.querySelector('[data-batch-delete]')?.addEventListener('click', async () => {
      if (!state.admin.selected.size) return;
      const ok = await confirm({ title: '批量删除', message: `确定删除选中的 ${state.admin.selected.size} 个物料？此操作不可恢复。`, confirmText: '删除', danger: true });
      if (!ok) return;
      try {
        const result = await api.post(`${ADMIN}/batch-delete`, { ids: Array.from(state.admin.selected) });
        toast(`已删除 ${result.succeeded} / ${result.total} 项${result.failures?.length ? `，${result.failures.length} 项失败` : ''}`, result.failures?.length ? 'info' : 'success');
        state.admin.selected = new Set();
        state.categories = [];
        await loadAdminList();
      } catch (error) {
        toast(error.message || '批量删除失败', 'error');
      }
    });
  }

  async function openCategoryModal(cat) {
    await loadDepartments(true);
    openModal({
      title: cat ? '编辑分类' : '新建分类',
      body: `
        <div class="mat-form-grid">
          <div class="mat-field is-wide">
            <span>分类名称</span>
            <input class="mat-input" data-name value="${esc(cat?.name || '')}" placeholder="最多 30 字" />
          </div>
          ${categoryVisibilityHtml(cat?.visibility || 'PUBLIC', cat?.deptIds || [])}
        </div>
        <div class="mat-dialog-actions">
          <button class="btn" data-close type="button">取消</button>
          <button class="btn btn-primary" data-save type="button">${cat ? '保存' : '创建'}</button>
        </div>`,
      onMount: (overlay, close) => {
        const getScope = bindCategoryVisibility(overlay);
        overlay.querySelector('[data-save]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          const name = overlay.querySelector('[data-name]').value.trim();
          if (!name) return toast('请输入分类名称', 'error');
          const { visibility, deptIds, deptNames } = getScope();
          if (visibility === 'DEPT' && !deptIds.length) return toast('请选择可见部门', 'error');
          button.disabled = true;
          try {
            if (cat) {
              await api.put(`${ADMIN}/categories`, { id: cat.id, name, visibility, deptIds, deptNames });
            } else {
              await api.post(`${ADMIN}/categories`, { name, visibility, deptIds, deptNames });
            }
            close();
            toast(cat ? '已保存' : '分类已创建', 'success');
            state.categories = [];
            await loadAdminCategories();
          } catch (error) {
            toast(error.message || '保存失败', 'error');
            button.disabled = false;
          }
        });
      },
    });
  }

  function bindAdminSubtabs() {
    view.querySelectorAll('[data-admin-sub]').forEach((btn) => btn.addEventListener('click', async () => {
      state.adminSub = btn.dataset.adminSub;
      if (state.adminSub === 'categories') {
        state.categories = [];
        state.view = 'list';
        await loadAdminCategories();
      } else {
        loadAdminList();
      }
    }));
  }

  async function openBatchCategoryModal() {
    await loadCategories(true);
    const ids = Array.from(state.admin.selected);
    openModal({
      title: `批量设置分类（${ids.length} 项）`,
      body: `
        <div class="mat-field is-wide">
          <span>方式</span>
          <select class="mat-select" data-mode>
            <option value="APPEND">追加（保留原有分类）</option>
            <option value="REPLACE">覆盖（替换原有分类）</option>
          </select>
        </div>
        ${categoryPickerHtml([])}
        <div class="mat-dialog-actions"><button class="btn" data-close type="button">取消</button><button class="btn btn-primary" data-apply type="button">应用</button></div>`,
      onMount: (overlay, close) => {
        const picker = bindCategoryPicker(overlay);
        overlay.querySelector('[data-apply]').addEventListener('click', async (event) => {
          const button = event.currentTarget;
          button.disabled = true;
          try {
            const result = await api.put(`${ADMIN}/batch-categories`, {
              ids,
              categoryIds: picker.read(),
              mode: overlay.querySelector('[data-mode]').value,
            });
            close();
            toast(`已处理 ${result.succeeded} / ${result.total} 项${result.failures?.length ? `，${result.failures.length} 项失败` : ''}`, result.failures?.length ? 'info' : 'success');
            state.admin.selected = new Set();
            state.categories = [];
            await loadAdminList();
          } catch (error) {
            toast(error.message || '批量操作失败', 'error');
            button.disabled = false;
          }
        });
      },
    });
  }

  // ---------- 分享公开页 ----------

  async function renderShareView() {
    root.innerHTML = `<section class="plugin-shell mat"><div class="mat-loading">正在打开分享链接…</div></section>`;
    try {
      const share = await api.get(`${API}/share/view`, { token: state.shareToken });
      if (disposed) return;
      const material = share.material || {};
      const current = share.currentVersionInfo;
      root.innerHTML = `
        <section class="plugin-shell mat">
          <header class="plugin-head">
            <div>
              <p class="eyebrow">MATERIAL SHARE</p>
              <h1>${esc(material.name || '物料分享')}</h1>
              <p class="plugin-lead">${esc(material.mainFilePresent ? `.${material.ext || '?'} · ${fmtSize(current?.size)} · 当前版本 v${current?.version || 1}` : '')}</p>
            </div>
            <div class="plugin-head-actions">
              <a class="btn btn-primary" href="${share.downloadUrl}" download="${esc(current?.originalName || fileDownloadName(material.name, material.ext))}">${icon('download')}下载文件</a>
            </div>
          </header>
          <div class="mat-panel">
            <div class="mat-preview-box" data-share-preview style="min-height:260px"><div class="mat-loading">正在加载预览…</div></div>
          </div>
        </section>`;
      renderPreviewInto(root.querySelector('[data-share-preview]'), share.preview, share.downloadUrl);
    } catch (error) {
      if (disposed) return;
      root.innerHTML = `
        <section class="plugin-shell mat">
          <div class="mat-empty">
            <h3>分享链接无效或已过期</h3>
            <p>${esc(error.message || '该分享链接可能已被撤销、过期或对应物料已删除。')}</p>
          </div>
        </section>`;
    }
  }

  // ---------- 启动 ----------

  if (state.shareToken) {
    await renderShareView();
    return () => {
      disposed = true;
      modals.splice(0).forEach((el) => el.remove());
    };
  }

  if (!user) {
    root.innerHTML = `
      <section class="plugin-shell mat">
        <div class="mat-empty">
          <h3>请先登录后使用物料库</h3>
          <p>物料库需要登录账号，登录后即可浏览、上传与管理物料。</p>
          <a class="btn btn-primary" href="#/login">前往登录</a>
        </div>
      </section>`;
    return () => { disposed = true; };
  }

  renderShell();
  await loadCategories(true);
  if (state.tab === 'admin' && state.adminSub === 'categories') {
    await loadAdminCategories();
  } else if (state.tab === 'admin') {
    await loadAdminList();
  } else {
    await loadLibrary();
  }

  return () => {
    disposed = true;
    modals.splice(0).forEach((el) => el.remove());
  };
}
