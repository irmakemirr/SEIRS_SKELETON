const handshakeBadge = document.getElementById('simulator-handshake');
const handshakeLabels = {
  DISABLED: 'Simulator disabled',
  DISCONNECTED: 'Simulator disconnected',
  CONNECTED: 'Handshake pending',
  HANDSHAKE: '✓ Handshake complete',
};

async function refreshSimulatorStatus() {
  try {
    const response = await fetch('/api/v1/simulator-connection', {
      cache: 'no-store',
      signal: AbortSignal.timeout(3000),
    });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const { status } = await response.json();
    renderSimulatorStatus(status);
  } catch {
    renderSimulatorStatus();
  } finally {
    setTimeout(refreshSimulatorStatus, 1000);
  }
}

function renderSimulatorStatus(status) {
  const label = handshakeLabels[status] ?? 'Handshake status unavailable';
  if (handshakeBadge.textContent !== label) handshakeBadge.textContent = label;
  handshakeBadge.classList.toggle('on', status === 'HANDSHAKE');
  handshakeBadge.classList.toggle('off', status !== 'HANDSHAKE');
}

refreshSimulatorStatus();
