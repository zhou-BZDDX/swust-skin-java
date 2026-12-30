const root = document.getElementById('pdf-preview');
if (root) {
  renderPdf(root).catch((error) => {
    root.innerHTML = '';
    const message = document.createElement('div');
    message.className = 'pdf-error';
    message.textContent = `PDF 预览加载失败：${error?.message || '未知错误'}。请点击上方「下载文件」查看。`;
    root.append(message);
  });
}

async function renderPdf(container) {
  const url = container.dataset.pdfUrl || '';
  if (!url) throw new Error('缺少文件地址');
  const moduleUrl = new URL('./pdf.min.mjs', import.meta.url).href;
  const workerUrl = new URL('./pdf.worker.min.mjs', import.meta.url).href;
  const imported = await import(moduleUrl);
  const pdfjs = imported.default || imported;
  if (pdfjs.GlobalWorkerOptions) pdfjs.GlobalWorkerOptions.workerSrc = workerUrl;
  const response = await fetch(url, { credentials: 'same-origin' });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  const buffer = await response.arrayBuffer();
  const doc = await pdfjs.getDocument({ data: new Uint8Array(buffer), isEvalSupported: false }).promise;
  const maxPages = Math.min(doc.numPages, 80);
  const available = Math.max(280, Math.min(900, container.clientWidth || window.innerWidth || 760) - 20);
  const ratio = Math.min(2, Math.max(1, window.devicePixelRatio || 1));
  container.innerHTML = '';
  for (let pageNumber = 1; pageNumber <= maxPages; pageNumber++) {
    const page = await doc.getPage(pageNumber);
    const baseViewport = page.getViewport({ scale: 1 });
    const scale = Math.max(0.5, Math.min(2.4, available / baseViewport.width));
    const viewport = page.getViewport({ scale });
    const canvas = document.createElement('canvas');
    canvas.width = Math.floor(viewport.width * ratio);
    canvas.height = Math.floor(viewport.height * ratio);
    canvas.style.width = '100%';
    canvas.style.height = 'auto';
    const context = canvas.getContext('2d');
    await page.render({ canvasContext: context, viewport, transform: ratio === 1 ? null : [ratio, 0, 0, ratio, 0, 0] }).promise;
    container.append(canvas);
  }
  if (doc.numPages > maxPages) {
    const note = document.createElement('div');
    note.className = 'pdf-loading';
    note.textContent = `仅显示前 ${maxPages} 页，共 ${doc.numPages} 页，请下载查看完整文件。`;
    container.append(note);
  }
}
