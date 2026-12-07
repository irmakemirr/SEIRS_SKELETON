const handshakeBadge = document.getElementById('mry-handshake');
const handshakeLabels = {
  DISCONNECTED: 'MRY disconnected',
  CONNECTED: 'Handshake pending',
  HANDSHAKE: '✓ Handshake complete',
};

async function refreshMryStatus() {
  try {
    const response = await fetch('/api/v1/mry-connection', {
      cache: 'no-store',
      signal: AbortSignal.timeout(3000),
    });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const { status } = await response.json();
    renderMryStatus(status);
  } catch {
    renderMryStatus();
  } finally {
    setTimeout(refreshMryStatus, 1000);
  }
}

function renderMryStatus(status) {
  const label = handshakeLabels[status] ?? 'Handshake status unavailable';
  if (handshakeBadge.textContent !== label) handshakeBadge.textContent = label;
  handshakeBadge.classList.toggle('on', status === 'HANDSHAKE');
  handshakeBadge.classList.toggle('off', status !== 'HANDSHAKE');
}

refreshMryStatus();
