const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const { runInNewContext } = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/message-schedules.js'), 'utf8');
const message = { definition: { periodMs: 1000 } };
const settle = () => new Promise(resolve => setImmediate(resolve));

function setup(send) {
  const timers = new Map();
  const errors = [];
  let nextId = 0;
  const create = runInNewContext(script + '\ncreateMessageSchedules;', {
    performance: { now: () => 0 },
    setTimeout(callback, delay) {
      const id = ++nextId;
      timers.set(id, { callback, delay });
      return id;
    },
    clearTimeout: id => timers.delete(id),
  });
  return { schedules: create(send, error => errors.push(error)), timers, errors };
}

test('start sends immediately and each completed send schedules the next request', async () => {
  const requests = [];
  const { schedules, timers } = setup(async id => {
    requests.push(id);
    return message;
  });
  schedules.start('first', 1000);
  schedules.start('first', 1000);
  assert.deepEqual(requests, ['first']);
  await settle();

  const [[timerId, next]] = timers;
  assert.equal(next.delay, 1000);
  timers.delete(timerId);
  await next.callback();
  assert.deepEqual(requests, ['first', 'first']);
  schedules.stopAll();
  assert.equal(timers.size, 0);
});

test('a disconnected schedule reports each error and resumes delivery when the connection returns', async () => {
  const error = new Error('Send failed: TCP listener is stopped');
  let connected = false;
  let attempts = 0;
  const { schedules, timers, errors } = setup(async () => {
    attempts++;
    if (!connected) throw error;
    return message;
  });
  schedules.start('first', 1000);
  await settle();

  assert.deepEqual(errors, [error]);
  assert.equal(schedules.isRunning('first'), true);
  const [[retryId, retry]] = timers;
  assert.equal(retry.delay, 1000);
  timers.delete(retryId);
  await retry.callback();
  assert.deepEqual(errors, [error, error]);

  connected = true;
  const [[resumeId, resume]] = timers;
  timers.delete(resumeId);
  await resume.callback();
  assert.equal(attempts, 3);
  assert.deepEqual(errors, [error, error]);
  assert.equal(schedules.isRunning('first'), true);
  schedules.stop('first');
  assert.equal(timers.size, 0);
});

test('stopping an in-flight schedule prevents it from creating another timer', async () => {
  const pending = Promise.withResolvers();
  const { schedules, timers } = setup(() => pending.promise);
  schedules.start('first', 1000);
  schedules.stop('first');
  pending.resolve(message);
  await settle();

  assert.equal(schedules.isRunning('first'), false);
  assert.equal(timers.size, 0);
});
