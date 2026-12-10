const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const { runInNewContext } = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/tcp-listener.js'), 'utf8');

function setup(call) {
  const button = { disabled: false, textContent: 'Start listening' };
  const ip = { value: '127.0.0.1', disabled: false };
  const port = { value: '9100', disabled: false };
  const state = { textContent: '' };
  const handshakeClasses = new Set();
  const handshake = {
    textContent: '',
    classList: {
      toggle: (name, active) => active ? handshakeClasses.add(name) : handshakeClasses.delete(name),
      remove: name => handshakeClasses.delete(name),
    },
  };
  const error = { textContent: '' };
  let submit;
  let refresh;
  const form = {
    elements: { ip, port },
    querySelector: () => button,
    addEventListener: (_, callback) => { submit = callback; },
  };
  const elements = {
    'tcp-listener': form,
    'tcp-listener-state': state,
    'tcp-handshake-state': handshake,
    'tcp-listener-error': error,
  };
  runInNewContext(script, {
    AbortSignal,
    call,
    refresh() {},
    document: { getElementById: id => elements[id] },
    setInterval: callback => { refresh = callback; },
  });
  return { button, ip, port, state, error, handshake, handshakeClasses, submit: () => submit({ preventDefault() {} }), refresh };
}

const stopped = { listening: false, ip: '127.0.0.1', port: 9100, connected: false };
const listening = { ...stopped, listening: true };
const settle = () => new Promise(resolve => setImmediate(resolve));

test('Start listening remains available when the initial status request fails', async () => {
  const ui = setup(async (method, _path, body) => {
    if (method === 'GET') throw new Error('network unavailable');
    assert.equal(body.listening, true);
    assert.equal(body.ip, '127.0.0.1');
    assert.equal(body.port, 9100);
    return listening;
  });
  await settle();

  assert.equal(ui.button.disabled, false);
  assert.match(ui.state.textContent, /status unavailable/);
  await ui.submit();
  assert.equal(ui.button.textContent, 'Stop listening');
  assert.equal(ui.ip.disabled, true);
  assert.equal(ui.state.textContent, 'Waiting for RBI');
});

test('a late status response cannot undo a completed start', async () => {
  const pendingStatus = Promise.withResolvers();
  const ui = setup(method => method === 'GET' ? pendingStatus.promise : Promise.resolve(listening));
  await ui.submit();
  pendingStatus.resolve(stopped);
  await settle();

  assert.equal(ui.button.textContent, 'Stop listening');
  assert.equal(ui.port.disabled, true);
});

test('a bind error survives polling and clears after a successful retry', async () => {
  let attempts = 0;
  const ui = setup(async (method, _path, body) => {
    if (method === 'GET') return stopped;
    if (++attempts === 1) throw new Error('port already in use');
    return body.listening ? { ...listening, ip: body.ip, port: body.port } : stopped;
  });
  await settle();
  await ui.submit();
  await ui.refresh();

  assert.equal(ui.error.textContent, 'port already in use');
  assert.equal(ui.button.disabled, false);
  ui.port.value = '9101';
  ui.ip.value = '0.0.0.0';
  await ui.submit();
  assert.equal(ui.ip.value, '0.0.0.0');
  assert.equal(ui.error.textContent, '');
  assert.equal(ui.button.textContent, 'Stop listening');
  await ui.submit();
  assert.equal(ui.button.textContent, 'Start listening');
  assert.equal(ui.ip.disabled, false);
  assert.equal(ui.port.disabled, false);
});

test('the handshake check follows RBI completion and clears on disconnect', async () => {
  let current = { ...listening, connected: true, handshakeComplete: false };
  const ui = setup(async () => current);
  await settle();
  assert.equal(ui.handshake.textContent, 'Handshake pending');

  current = { ...current, handshakeComplete: true };
  await ui.refresh();
  assert.equal(ui.handshake.textContent, '✓ Handshake complete');
  assert.equal(ui.handshakeClasses.has('handshake-complete'), true);

  current = { ...listening, handshakeComplete: false };
  await ui.refresh();
  assert.equal(ui.handshake.textContent, 'Handshake pending');
  assert.equal(ui.handshakeClasses.has('handshake-complete'), false);
});
