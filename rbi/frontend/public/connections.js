const group = document.body.dataset.connectionGroup;
const api = `/api/v1/${group}-connections`;
const rows = document.getElementById('connection-rows');
const feed = document.getElementById('connection-feed');
const feedback = document.getElementById('connection-feedback');
const editor = document.getElementById('connection-editor');
const form = document.getElementById('connection-form');
const add = document.getElementById('add-connection');
const save = form.querySelector('[type="submit"]');
const fields = ['unitId', 'name', 'ip', 'port', 'type', 'sub-type'];
const statusLabels = {
  NOT_CONNECTED: ['Not connected', 'connection-down'],
  HANDSHAKE_PENDING: ['Handshake waiting', 'connection-pending'],
  CONNECTED: ['Connected', 'connection-ready'],
};
const connectionStatuses = new Map();
const statusCells = new Map();
let editingId;
let listRevision = 0;

async function request(method, url, body) {
  const response = await fetch(url, {
    method,
    cache: 'no-store',
    ...(body && { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }),
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new Error(problem?.detail ?? `Request failed (${response.status}).`);
  }
  return response.status === 204 ? null : response.json();
}

function showFeedback(message, error = false) {
  feedback.textContent = message;
  feedback.hidden = !message;
  feedback.classList.toggle('error', error);
}

function renderConnections(connections) {
  statusCells.clear();
  rows.replaceChildren(...connections.map(connectionRow));
  feed.textContent = connections.length ? '' : 'No connections configured.';
  feed.hidden = connections.length > 0;
}

function connectionRow(connection) {
  const row = document.createElement('tr');
  for (const field of ['id', ...fields]) row.insertCell().textContent = connection[field] ?? '—';
  if (group === 'local') {
    const badge = document.createElement('span');
    statusCells.set(connection.id, badge);
    renderConnectionStatus(connection.id);
    row.insertCell().append(badge);
  }

  const actions = document.createElement('div');
  actions.className = 'actions';
  const edit = document.createElement('button');
  edit.type = 'button';
  edit.className = 'secondary';
  edit.textContent = 'Edit';
  edit.addEventListener('click', () => openEditor(connection));
  const remove = document.createElement('button');
  remove.type = 'button';
  remove.className = 'danger';
  remove.textContent = 'Delete';
  remove.addEventListener('click', () => removeConnection(connection, remove));
  actions.append(edit, remove);
  row.insertCell().append(actions);
  return row;
}

function renderConnectionStatus(id) {
  const badge = statusCells.get(id);
  if (!badge) return;
  const status = statusLabels[connectionStatuses.get(id)];
  badge.className = status ? `state ${status[1]}` : 'state';
  badge.textContent = status ? status[0] : 'Waiting for status';
}

function openEditor(connection) {
  if (save.disabled) return;
  editingId = connection?.id;
  document.getElementById('editor-title').textContent = editingId ? 'Edit connection' : 'Add connection';
  for (const field of fields) form.elements.namedItem(field).value = connection?.[field] ?? '';
  showFeedback('');
  editor.hidden = false;
  form.elements.namedItem('unitId').focus();
}

function closeEditor() {
  editingId = undefined;
  editor.hidden = true;
  add.focus();
}

async function refreshList() {
  const revision = ++listRevision;
  const list = await request('GET', api);
  if (revision === listRevision) renderConnections(list);
}

async function removeConnection(connection, button) {
  if (!window.confirm(`Delete “${connection.name}”?`)) return;
  button.disabled = true;
  try {
    await request('DELETE', `${api}/${encodeURIComponent(connection.id)}`);
    if (editingId === connection.id) closeEditor();
    await refreshList();
    showFeedback('Connection deleted.');
  } catch (error) {
    showFeedback(error.message, true);
  } finally {
    button.disabled = false;
  }
}

add.addEventListener('click', () => openEditor());
document.getElementById('cancel-connection').addEventListener('click', () => {
  if (!save.disabled) closeEditor();
});
form.addEventListener('submit', async event => {
  event.preventDefault();
  const id = editingId;
  const body = Object.fromEntries(fields.map(field => [field, form.elements.namedItem(field).value.trim()]));
  body.port = Number(body.port);
  save.disabled = true;
  try {
    await request(id ? 'PUT' : 'POST', id ? `${api}/${encodeURIComponent(id)}` : api, body);
    closeEditor();
    await refreshList();
    showFeedback('Connection saved.');
  } catch (error) {
    showFeedback(error.message, true);
  } finally {
    save.disabled = false;
  }
});

refreshList().catch(error => { feed.textContent = error.message; });

if (group === 'local') {
  const live = document.getElementById('connection-live');
  const events = new EventSource(api + '/events');
  events.onopen = () => { live.hidden = true; };
  events.onmessage = event => {
    const { id, status } = JSON.parse(event.data);
    connectionStatuses.set(id, status);
    renderConnectionStatus(id);
  };
  events.onerror = () => {
    live.hidden = false;
    live.textContent = events.readyState === EventSource.CLOSED
      ? 'Live status is unavailable.'
      : 'Live status interrupted. Reconnecting…';
  };
}
