const listenerForm = document.getElementById('tcp-listener');
const listenerButton = listenerForm.querySelector('button');
const listenerState = document.getElementById('tcp-listener-state');
const handshakeState = document.getElementById('tcp-handshake-state');
const listenerError = document.getElementById('tcp-listener-error');
const listenIp = listenerForm.elements.ip;
const listenPort = listenerForm.elements.port;
const listenerPath = '/api/tcp-listener';
let currentListener;
let updatingListener = false;
let readingListener = false;
let listenerRevision = 0;

function showListener(listener, updateEndpoint = false) {
  currentListener = listener;
  if (updateEndpoint || listener.listening) {
    listenIp.value = listener.ip;
    listenPort.value = listener.port;
  }
  listenIp.disabled = listener.listening;
  listenPort.disabled = listener.listening;
  listenerButton.textContent = listener.listening ? 'Stop listening' : 'Start listening';
  const state = listener.connected ? 'RBI connected' : listener.listening ? 'Waiting for RBI' : 'Listener stopped';
  listenerState.textContent = listener.lastReplyHex ? `${state} · Last reply: ${listener.lastReplyHex}` : state;
  const handshake = listener.handshakeComplete === true
    ? '✓ Handshake complete'
    : listener.handshakeComplete === null ? 'Handshake status unavailable' : 'Handshake pending';
  if (handshakeState.textContent !== handshake) handshakeState.textContent = handshake;
  handshakeState.classList.toggle('handshake-complete', listener.handshakeComplete === true);
}

async function refreshListener(updateEndpoint = false) {
  if (updatingListener || readingListener) return;
  readingListener = true;
  const revision = listenerRevision;
  try {
    const listener = await call('GET', listenerPath, undefined, {
      cache: 'no-store',
      signal: AbortSignal.timeout(5000),
    });
    if (revision === listenerRevision) showListener(listener, updateEndpoint);
  } catch (err) {
    if (revision === listenerRevision) {
      listenerState.textContent = 'Listener status unavailable: ' + err.message;
      handshakeState.textContent = 'Handshake status unavailable';
      handshakeState.classList.remove('handshake-complete');
    }
  } finally {
    readingListener = false;
  }
}

listenerForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  if (updatingListener) return;
  listenerRevision++;
  updatingListener = true;
  listenerButton.disabled = true;
  listenerError.textContent = '';
  try {
    const listener = await call('PUT', listenerPath, {
      listening: !currentListener?.listening,
      ip: listenIp.value.trim(),
      port: Number(listenPort.value),
    }, { signal: AbortSignal.timeout(5000) });
    showListener(listener, true);
    refresh();
  } catch (err) {
    listenerError.textContent = err.message;
  } finally {
    updatingListener = false;
    listenerButton.disabled = false;
  }
});

refreshListener(true);
setInterval(() => refreshListener(), 2000);
