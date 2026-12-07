// ---- küçük HTTP client ----
async function call(method, path, body, options = {}) {
  const res = await fetch(path, {
    method,
    headers: body ? { 'Content-Type': 'application/json' } : {},
    body: body ? JSON.stringify(body) : undefined,
    ...options,
  });
  if (res.status === 204) return null;
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error((data && (data.detail || data.title)) || `HTTP ${res.status}`);
  return data;
}

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') node.className = v;
    else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
    else if (v !== undefined && v !== null && v !== false) node.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) {
    if (c === null || c === undefined) continue;
    node.append(c instanceof Node ? c : document.createTextNode(String(c)));
  }
  return node;
}

const statusEl = document.getElementById('status');
function setStatus(message, kind) {
  statusEl.textContent = message || '';
  statusEl.className = 'status' + (kind ? ' ' + kind : '');
}

function formatTime(iso) {
  if (!iso) return '-';
  return new Date(iso).toLocaleTimeString('tr-TR', { hour12: false }) + '.' + String(new Date(iso).getMilliseconds()).padStart(3, '0');
}

// ---- hedef ----
const targetForm = document.getElementById('target');

async function loadTarget() {
  const t = await call('GET', '/api/target');
  targetForm.elements.host.value = t.host;
  targetForm.elements.udpPort.value = t.udpPort;
}

targetForm.addEventListener('submit', async (e) => {
  e.preventDefault();
  const f = targetForm.elements;
  try {
    await call('PUT', '/api/target', { host: f.host.value.trim(), udpPort: Number(f.udpPort.value) });
    setStatus('Hedef kaydedildi; bağlantılar bir sonraki gönderimde yenilenir.', 'ok');
  } catch (err) {
    setStatus('Hedef kaydedilemedi: ' + err.message, 'error');
  }
});

// ---- mesaj formu ----
const form = document.getElementById('message');
const fieldsBox = document.getElementById('fields');
const payloadLabel = document.getElementById('payload-label');
const submitBtn = document.getElementById('submit');
const cancelBtn = document.getElementById('cancel');
const formTitle = document.getElementById('form-title');
let editingId = null;

function syncMode() {
  const raw = form.elements.mode.value === 'RAW';
  fieldsBox.hidden = raw;
  payloadLabel.firstChild.textContent = raw ? 'Ham mesaj (hex) — olduğu gibi gönderilir' : 'Gövde (hex) — başlıktan sonra eklenir';
}
form.elements.mode.addEventListener('change', syncMode);

document.getElementById('random').addEventListener('click', () => {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  form.elements.payloadHex.value = [...bytes].map((b) => b.toString(16).padStart(2, '0').toUpperCase()).join(' ');
});

function readForm() {
  const f = form.elements;
  const num = (v) => (v === '' ? null : Number(v));
  return {
    name: f.name.value.trim(),
    protocol: f.protocol.value,
    periodMs: Number(f.periodMs.value),
    mode: f.mode.value,
    payloadHex: f.payloadHex.value,
    radarId: f.radarId.value.trim(),
    radarType: f.radarType.value.trim(),
    messageName: f.messageName.value.trim(),
    messageType: f.messageType.value.trim(),
    messageCode: num(f.messageCode.value),
    subCode: num(f.subCode.value),
    direction: f.direction.value,
  };
}

function fillForm(m) {
  const d = m.definition;
  const h = d.header || {};
  const f = form.elements;
  f.name.value = d.name;
  f.protocol.value = d.protocol;
  f.periodMs.value = d.periodMs;
  f.mode.value = d.mode;
  f.payloadHex.value = d.payloadHex;
  f.radarId.value = h.radarId || '';
  f.radarType.value = h.radarType || '';
  f.messageName.value = h.messageName || '';
  f.messageType.value = h.messageType || '';
  f.messageCode.value = h.messageCode ?? '';
  f.subCode.value = h.subCode ?? '';
  f.direction.value = h.direction || 'RECEIVED';
  syncMode();
}

function startEdit(m) {
  editingId = m.id;
  fillForm(m);
  formTitle.textContent = `Düzenle: ${m.definition.name}`;
  submitBtn.textContent = 'Güncelle';
  cancelBtn.hidden = false;
  form.scrollIntoView({ behavior: 'smooth' });
  render(lastList);
}

function endEdit() {
  editingId = null;
  form.reset();
  syncMode();
  formTitle.textContent = 'Yeni mesaj';
  submitBtn.textContent = 'Ekle';
  cancelBtn.hidden = true;
  render(lastList);
}
cancelBtn.addEventListener('click', endEdit);

form.addEventListener('submit', async (e) => {
  e.preventDefault();
  const body = readForm();
  try {
    if (editingId) {
      await call('PUT', '/api/messages/' + editingId, body);
      setStatus(`"${body.name}" güncellendi.`, 'ok');
      endEdit();
    } else {
      await call('POST', '/api/messages', body);
      setStatus(`"${body.name}" eklendi. Göndermek için Başlat'a basın.`, 'ok');
      form.elements.name.value = '';
    }
    refresh();
  } catch (err) {
    setStatus('Kaydedilemedi: ' + err.message, 'error');
  }
});

// ---- liste ----
const tbody = document.getElementById('messages');
const summaryEl = document.getElementById('summary');
let lastList = [];
const armedDeletes = new Set(); // iki adımlı silme onayı bekleyen id'ler
const messageSchedules = createMessageSchedules(sendMessage, (error) => {
  const message = 'Gönderilemedi: ' + error.message;
  if (statusEl.textContent !== message) setStatus(message, 'error');
});

function sendMessage(id) {
  return call('POST', `/api/messages/${id}/send`);
}

async function act(fn, ok, errPrefix) {
  try {
    await fn();
    if (ok) setStatus(ok, 'ok');
  } catch (err) {
    setStatus(`${errPrefix}: ${err.message}`, 'error');
  }
  refresh();
}

function contentSummary(d) {
  if (d.mode === 'RAW') return 'Ham hex';
  const h = d.header;
  return `${h.radarId} · ${h.messageType} · kod ${h.messageCode}${h.subCode != null ? '/' + h.subCode : ''} · ${h.direction}`;
}

function renderRow(m) {
  const d = m.definition;
  const path = '/api/messages/' + m.id;

  const running = messageSchedules.isRunning(m.id);
  const toggle = el('button', { type: 'button', class: running ? 'secondary' : '' }, running ? 'Durdur' : 'Başlat');
  toggle.addEventListener('click', () => {
    if (messageSchedules.isRunning(m.id)) {
      messageSchedules.stop(m.id);
    } else {
      messageSchedules.start(m.id, d.periodMs);
    }
    render(lastList);
  });

  const once = el('button', { type: 'button', class: 'secondary', title: 'Mesajı hemen bir kez gönderir' }, 'Bir kez gönder');
  once.addEventListener('click', () => act(() => sendMessage(m.id), `"${d.name}" gönderildi.`, 'Gönderilemedi'));

  const edit = el('button', { type: 'button', class: 'secondary' }, 'Düzenle');
  edit.addEventListener('click', () => startEdit(m));

  const armed = armedDeletes.has(m.id);
  const del = el('button', { type: 'button', class: 'danger' }, armed ? 'Emin misiniz?' : 'Sil');
  del.addEventListener('click', () => {
    if (!armedDeletes.has(m.id)) {
      armedDeletes.add(m.id);
      setTimeout(() => { armedDeletes.delete(m.id); render(lastList); }, 3000);
      render(lastList);
      return;
    }
    armedDeletes.delete(m.id);
    messageSchedules.stop(m.id);
    if (editingId === m.id) endEdit();
    act(() => call('DELETE', path), `"${d.name}" silindi.`, 'Silinemedi');
  });

  return el('tr', { class: editingId === m.id ? 'editing' : '' },
    el('td', {}, el('strong', {}, d.name), el('div', { class: 'preview mono' }, m.preview)),
    el('td', {}, d.protocol),
    el('td', { class: 'num' }, `${d.periodMs} ms`),
    el('td', {}, contentSummary(d)),
    el('td', { class: 'num' }, `${m.sizeBytes} B`),
    el('td', {}, el('span', { class: 'state ' + (running ? 'on' : 'off') }, running ? 'Çalışıyor' : 'Durdu')),
    el('td', { class: 'num' }, m.sentCount, el('div', { class: 'hint' }, formatTime(m.lastSentAt))),
    el('td', { class: 'num err' }, m.errorCount || '', m.lastError ? el('div', {}, m.lastError) : null),
    el('td', {}, el('div', { class: 'actions' }, toggle, once, edit, del)),
  );
}

function render(list) {
  lastList = list;
  tbody.replaceChildren(...(list.length
    ? list.map(renderRow)
    : [el('tr', {}, el('td', { colspan: '9', class: 'empty' }, 'Henüz mesaj yok.'))]));
  const running = list.filter((m) => messageSchedules.isRunning(m.id));
  const rate = running.reduce((s, m) => s + 1000 / m.definition.periodMs, 0);
  summaryEl.textContent = list.length ? `— ${running.length}/${list.length} çalışıyor, ≈ ${rate.toFixed(1)} mesaj/sn` : '';
}

async function refresh() {
  try {
    render(await call('GET', '/api/messages'));
  } catch (err) {
    setStatus('Mesajlar alınamadı: ' + err.message, 'error');
  }
}

document.getElementById('start-all').addEventListener('click', () => {
  lastList.forEach((message) => messageSchedules.start(message.id, message.definition.periodMs));
  render(lastList);
});
document.getElementById('stop-all').addEventListener('click', () => {
  messageSchedules.stopAll();
  render(lastList);
});

syncMode();
loadTarget().catch((err) => setStatus('Hedef alınamadı: ' + err.message, 'error'));
refresh();
setInterval(refresh, 2000); // sayaçları güncel tut
