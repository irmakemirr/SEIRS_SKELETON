function createMessageSchedules(send, onError) {
  const schedules = new Map();

  function stop(id) {
    const schedule = schedules.get(id);
    if (!schedule) return;
    clearTimeout(schedule.timer);
    schedules.delete(id);
  }

  async function sendNext(id, schedule) {
    const startedAt = performance.now();
    try {
      const message = await send(id);
      schedule.periodMs = message.definition.periodMs;
    } catch (error) {
      if (schedules.get(id) === schedule) onError(error);
    }

    if (schedules.get(id) === schedule) {
      const elapsed = performance.now() - startedAt;
      schedule.timer = setTimeout(() => sendNext(id, schedule), Math.max(0, schedule.periodMs - elapsed));
    }
  }

  return {
    isRunning: id => schedules.has(id),
    start(id, periodMs) {
      if (schedules.has(id)) return;
      const schedule = { periodMs, timer: undefined };
      schedules.set(id, schedule);
      sendNext(id, schedule);
    },
    stop,
    stopAll() {
      for (const id of schedules.keys()) stop(id);
    },
  };
}
