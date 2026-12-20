'use strict';
const $ = (id) => document.getElementById(id);
const state = {
  logged: false,
  tab: 'files',
  path: '/',
  filesSignature: '',
  messages: [],
  latest: '',
  selected: '',
  uploading: false,
  sending: false,
  xhr: null,
  cancel: false,
  polling: false,
};
const draftKey = 'wifi-share-draft-v1';
let toastTimer;
function toast(message) {
  $('toast').textContent = message;
  $('toast').hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => ($('toast').hidden = true), 3600);
}
function status(online, label) {
  const desktop = window.desktopConnection;
  if (online && desktop) {
    label = !desktop.online
      ? '仅本机可用'
      : desktop.pending
        ? '待确认 Wi-Fi'
        : window.recentDevice
          ? '有设备访问'
          : '共享已开启';
    online = desktop.online && !desktop.pending;
  }
  $('connection').className = 'connection ' + (online ? 'online' : 'offline');
  $('connection').lastElementChild.textContent = label;
}
function icon(name, cls = '') {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', cls);
  const use = document.createElementNS(svg.namespaceURI, 'use');
  use.setAttribute('href', '#' + name);
  svg.append(use);
  return svg;
}
function bytes(n) {
  if (n < 1024) return n + ' B';
  if (n < 1048576) return (n / 1024).toFixed(0) + ' KB';
  if (n < 1073741824) return (n / 1048576).toFixed(1) + ' MB';
  return (n / 1073741824).toFixed(1) + ' GB';
}
function time(ts) {
  return new Date(ts * 1000).toLocaleString('zh-CN', {
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  });
}
function decode(s) {
  try {
    return decodeURIComponent(s);
  } catch {
    return s;
  }
}
function safeHref(base, href) {
  const u = new URL(href, location.origin + base);
  if (u.origin !== location.origin || !u.pathname.startsWith(base)) throw new Error('文件路径无效');
  return u.pathname;
}
async function getJSON(path) {
  const r = await fetch(path, { cache: 'no-store' });
  if (r.status === 401 || r.status === 403) {
    throw Object.assign(new Error('请重新连接'), { auth: true });
  }
  if (!r.ok) throw new Error('连接暂时中断');
  const data = await r.json();
  return data;
}
function showLogin() {
  state.logged = false;
  $('loginPanel').hidden = false;
  $('filesPanel').hidden = true;
  $('textPanel').hidden = true;
  status(false, '等待连接');
}
function showTab(name) {
  state.tab = name;
  for (const id of ['files', 'text']) {
    const selected = id === name;
    $(id + 'Tab').setAttribute('aria-selected', String(selected));
    $(id + 'Tab').tabIndex = selected ? 0 : -1;
    $(id + 'Panel').hidden = !selected || !state.logged;
  }
  if (name === 'text') $('unread').hidden = true;
}
async function refreshFiles() {
  const listing = await getJSON(state.path + '?ls');
  if (!listing.perms?.includes('read'))
    throw Object.assign(new Error('请重新连接'), { auth: true });
  state.logged = true;
  $('loginPanel').hidden = true;
  showTab(state.tab);
  status(true, '已连接');
  const dirs = (listing.dirs || []).filter((f) => !['_ui/', '_text/'].includes(f.href));
  const files = (listing.files || []).sort((a, b) => b.ts - a.ts || a.href.localeCompare(b.href));
  const signature = state.path + JSON.stringify([dirs, files]);
  if (signature === state.filesSignature) return;
  state.filesSignature = signature;
  $('folderTitle').textContent =
    state.path === '/' ? '共享文件' : decode(state.path.split('/').filter(Boolean).pop());
  $('backButton').hidden = state.path === '/';
  $('fileCount').textContent = dirs.length + files.length || '';
  const list = $('fileList');
  list.replaceChildren();
  if (!dirs.length && !files.length) {
    const e = document.createElement('div');
    e.className = 'empty';
    e.append(icon('file'), '还没有文件');
    const p = document.createElement('p');
    p.textContent = '上传一个文件，另一端就能下载。';
    e.append(p);
    list.append(e);
    return;
  }
  for (const f of [...dirs, ...files]) {
    const isDir = dirs.includes(f);
    const path = safeHref(state.path, f.href);
    const row = document.createElement(isDir ? 'button' : 'div');
    row.className = 'file-row' + (isDir ? ' folder-button' : '');
    const mark = document.createElement('span');
    mark.className = 'file-icon' + (isDir ? ' folder' : '');
    mark.append(icon(isDir ? 'folder' : 'file'));
    const info = document.createElement('div');
    info.className = 'file-info';
    const name = document.createElement('div');
    name.className = 'file-name';
    name.textContent = decode(f.href.replace(/\/$/, ''));
    name.title = name.textContent;
    const sub = document.createElement('div');
    sub.className = 'file-detail';
    sub.textContent = isDir ? '文件夹' : bytes(f.sz) + ' · ' + time(f.ts);
    info.append(name, sub);
    row.append(mark, info);
    if (isDir) {
      row.append(icon('arrow', 'chevron'));
      row.onclick = () => {
        state.path = path.endsWith('/') ? path : path + '/';
        refreshFiles().catch(handleError);
      };
    } else {
      const link = document.createElement('a');
      link.className = 'download';
      link.textContent = '下载';
      link.href = path + '?dl';
      link.download = name.textContent;
      link.setAttribute('aria-label', '下载 ' + name.textContent);
      row.append(link);
    }
    list.append(row);
  }
}
function handleError(error) {
  if (error.auth) showLogin();
  else {
    status(false, '连接中断');
    toast(error.message || '操作失败，请重试');
  }
}
async function showMessage(item) {
  const r = await fetch(safeHref('/_text/', item.href), { cache: 'no-store' });
  if (!r.ok) throw new Error('文本暂时无法读取');
  const text = await r.text();
  $('receivedText').value = text;
  state.selected = item.href;
  $('copyButton').disabled = !text;
  $('receivedTime').textContent = time(item.ts);
  $('receivedHint').textContent =
    item.href === state.latest ? '手机和电脑已共享' : '之前发送的文本';
}
async function refreshText() {
  const data = await getJSON('/_text/?ls');
  const items = (data.files || [])
    .filter((f) => f.ext === 'txt' && f.sz <= 1000000)
    .sort((a, b) => b.ts - a.ts || b.href.localeCompare(a.href));
  state.messages = items;
  const latest = items[0];
  if (latest && latest.href !== state.latest) {
    const had = !!state.latest;
    state.latest = latest.href;
    await showMessage(latest);
    if (had && state.tab !== 'text') $('unread').hidden = false;
  }
  $('textHistory').hidden = items.length < 2;
  if (!$('historyList').hidden) renderHistory();
}
function renderHistory() {
  const el = $('historyList');
  el.replaceChildren();
  for (const item of state.messages.slice(0, 20)) {
    const btn = document.createElement('button');
    btn.className = 'history-row';
    btn.textContent = time(item.ts) + (item.href === state.latest ? ' · 最新' : '');
    btn.onclick = () => showMessage(item).catch(handleError);
    el.append(btn);
  }
}
function uniqueName() {
  const random = new Uint32Array(2);
  crypto.getRandomValues(random);
  return Date.now() + '-' + [...random].map((x) => x.toString(16)).join('') + '.txt';
}
function draftChanged() {
  const value = $('draft').value;
  try {
    localStorage.setItem(draftKey, value);
  } catch {}
  $('sendButton').disabled = !value.trim() || state.sending;
  $('draftStatus').textContent = value ? '草稿已保留' : '';
}
async function sendText() {
  const text = $('draft').value;
  if (!text.trim() || state.sending) return;
  state.sending = true;
  $('sendButton').disabled = true;
  $('sendButton').textContent = '发送中…';
  try {
    const r = await fetch('/_text/' + uniqueName(), {
      method: 'PUT',
      body: new Blob([text], { type: 'text/plain;charset=utf-8' }),
    });
    if (!r.ok) throw new Error('发送失败，文字已保留');
    if ($('draft').value === text) $('draft').value = '';
    draftChanged();
    await refreshText();
    toast('已发送，另一端会自动收到');
  } catch (e) {
    handleError(e);
  } finally {
    state.sending = false;
    $('sendButton').textContent = '发送';
    draftChanged();
  }
}
async function pasteText() {
  try {
    if (!navigator.clipboard?.readText) throw new Error('manual');
    const text = await Promise.race([
      navigator.clipboard.readText(),
      new Promise((_, reject) => setTimeout(() => reject(new Error('manual')), 10000)),
    ]);
    if (!text) {
      toast('剪贴板中没有文字');
      return;
    }
    const input = $('draft');
    input.setRangeText(text, input.selectionStart, input.selectionEnd, 'end');
    input.focus();
    draftChanged();
  } catch {
    $('draft').focus();
    toast(
      matchMedia('(pointer:coarse)').matches
        ? '长按输入框，选择“粘贴”'
        : '请在输入框按 Ctrl+V 粘贴',
    );
  }
}
async function copyText() {
  const text = $('receivedText').value;
  if (!text) return;
  try {
    if (!navigator.clipboard?.writeText) throw new Error('fallback');
    await navigator.clipboard.writeText(text);
    toast('已复制');
  } catch {
    const el = $('receivedText');
    el.focus();
    el.select();
    el.setSelectionRange(0, text.length);
    let copied = false;
    try {
      copied = document.execCommand('copy');
    } catch {}
    if (copied) {
      el.blur();
      window.getSelection()?.removeAllRanges();
      toast('已复制');
    } else toast('已选中文字，请长按或按 Ctrl+C 复制');
  }
}
function uploadOne(file, path, onProgress) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    state.xhr = xhr;
    xhr.open('PUT', path + encodeURIComponent(file.name));
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) onProgress(e.loaded / e.total);
    };
    xhr.onload = () =>
      xhr.status >= 200 && xhr.status < 300
        ? resolve()
        : reject(new Error('上传失败：' + file.name));
    xhr.onerror = () => reject(new Error('连接中断，请重新上传'));
    xhr.onabort = () => reject(new Error('已取消上传'));
    xhr.send(file);
  });
}
async function uploadFiles(files) {
  if (!files.length) return;
  if (state.uploading) {
    toast('请等待当前上传完成');
    return;
  }
  state.uploading = true;
  state.cancel = false;
  const destination = state.path;
  $('transfer').hidden = false;
  $('uploadButton').disabled = true;
  let done = 0;
  try {
    for (const file of files) {
      if (state.cancel) break;
      $('transferText').textContent = `${done + 1}/${files.length} · ${file.name}`;
      $('progress').value = 0;
      await uploadOne(file, destination, (percent) => ($('progress').value = percent * 100));
      done++;
    }
    toast(state.cancel ? '已取消上传' : `已上传 ${done} 个文件`);
  } catch (e) {
    toast(e.message);
  } finally {
    state.uploading = false;
    state.xhr = null;
    $('uploadButton').disabled = false;
    $('fileInput').value = '';
    $('transfer').hidden = true;
    await refreshFiles().catch(handleError);
  }
}
async function login(e) {
  e.preventDefault();
  const button = e.target.querySelector('button');
  button.disabled = true;
  $('loginError').textContent = '';
  try {
    const form = new FormData();
    form.append('act', 'login');
    form.append('uname', 'phone');
    form.append('cppwd', $('password').value);
    await fetch('/', { method: 'POST', body: form });
    await refreshFiles();
    $('password').value = '';
    await refreshText();
  } catch {
    $('loginError').textContent = '密码不正确，或电脑暂时未连接。';
  } finally {
    button.disabled = false;
  }
}
async function poll() {
  if (state.polling || state.uploading || window.qingDropDownloading || document.hidden) return;
  state.polling = true;
  try {
    await refreshFiles();
    if (state.logged) await refreshText();
  } catch (e) {
    if (e.auth) showLogin();
    else status(false, '连接中断');
  } finally {
    state.polling = false;
  }
}
$('filesTab').onclick = () => showTab('files');
$('textTab').onclick = () => showTab('text');
document.querySelector('.segmented').onkeydown = (e) => {
  if (['ArrowLeft', 'ArrowRight'].includes(e.key)) {
    e.preventDefault();
    const name = state.tab === 'files' ? 'text' : 'files';
    showTab(name);
    $(name + 'Tab').focus();
  }
};
$('loginForm').onsubmit = login;
$('refreshButton').onclick = () =>
  refreshFiles()
    .then(() => toast('已刷新'))
    .catch(handleError);
$('backButton').onclick = () => {
  state.path = state.path.replace(/[^/]+\/$/, '') || '/';
  refreshFiles().catch(handleError);
};
$('uploadButton').onclick = () => $('fileInput').click();
$('fileInput').onchange = (e) => uploadFiles(Array.from(e.target.files));
$('cancelUpload').onclick = () => {
  state.cancel = true;
  state.xhr?.abort();
};
document.addEventListener('dragover', (e) => {
  if (!e.dataTransfer?.types.includes('Files')) return;
  e.preventDefault();
  showTab('files');
  $('dropzone').classList.add('dragging');
});
document.addEventListener('dragleave', (e) => {
  if (!e.relatedTarget) $('dropzone').classList.remove('dragging');
});
document.addEventListener('drop', (e) => {
  e.preventDefault();
  $('dropzone').classList.remove('dragging');
  if (state.logged) uploadFiles(Array.from(e.dataTransfer.files));
});
$('draft').oninput = draftChanged;
$('draft').onkeydown = (e) => {
  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
    e.preventDefault();
    sendText();
  }
};
$('pasteButton').onclick = pasteText;
$('copyButton').onclick = copyText;
$('sendButton').onclick = sendText;
$('historyToggle').onclick = () => {
  $('historyList').hidden = !$('historyList').hidden;
  $('historyToggle').setAttribute('aria-expanded', String(!$('historyList').hidden));
  if (!$('historyList').hidden) renderHistory();
};
try {
  $('draft').value = localStorage.getItem(draftKey) || '';
} catch {}
draftChanged();
if (location.search.includes('pw=')) history.replaceState(null, '', location.pathname);
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) poll();
});
window.addEventListener('online', poll);
window.addEventListener('beforeunload', (e) => {
  if (state.uploading) {
    e.preventDefault();
    e.returnValue = '';
  }
});
poll();
setInterval(poll, 3000);
