/**
 * e2e setup: neutralize a known Bull 4 teardown race.
 *
 * Queue.prototype.setWorkerName issues `CLIENT SETNAME` on the blocking Redis
 * client; during app shutdown the stream is already closed and ioredis throws
 * "Stream isn't writeable and enableOfflineQueue options is false" inside a
 * floating promise whose .catch re-throws — surfacing in jest-circus as
 * "Test suite failed to run / thrown: undefined" AFTER every test passed.
 *
 * Wrapping the method here (test-only, never in app code) makes the promise
 * settle silently. Real Redis failures still surface through queue error
 * events and HTTP behavior; this only swallows the setname bookkeeping call.
 */
try {
  // eslint-disable-next-line @typescript-eslint/no-var-requires
  const Queue = require('bull');
  const proto = Queue && Queue.prototype;
  if (proto && typeof proto.setWorkerName === 'function' && !proto.setWorkerName.__e2ePatched) {
    const original = proto.setWorkerName;
    const wrapped = function wrappedSetWorkerName() {
      try {
        const result = original.apply(this, arguments);
        return Promise.resolve(result).catch(() => undefined);
      } catch {
        return Promise.resolve();
      }
    };
    wrapped.__e2ePatched = true;
    proto.setWorkerName = wrapped;
  }
} catch {
  // bull not installed / different layout — nothing to patch.
}
