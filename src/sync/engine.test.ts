// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Change, Task } from '../../scripts/sync-core.mjs';
import { load, reduce, save, type Action, type State } from '../store.js';
import { task } from './cases.js';
import { DEBOUNCE_MS, INTERVAL_MS, SyncEngine } from './engine.js';
import { FakeServer, MemoryStorage } from './fakes.js';
import { loadSettings, storedReplica } from './storage.js';

/** A device as src/app.tsx is one: reducer state, saved to storage, then the engine told. */
class Device {
  readonly storage = new MemoryStorage();
  state: State = { tasks: [] };
  readonly applied: Change[][] = [];
  readonly engine: SyncEngine;

  constructor(server: FakeServer) {
    this.engine = new SyncEngine({
      storage: this.storage,
      origin: server.base,
      apply: (changes) => {
        this.applied.push(changes);
        this.dispatch({ type: 'sync', changes });
      },
      fetch: server.fetch,
      now: () => Date.now(),
    });
  }

  dispatch(action: Action) {
    this.state = reduce(this.state, action);
    save(this.storage, this.state);
    this.engine.changed();
  }

  add(id: string, title = `Task ${id}`, createdAt = '2026-12-01T09:00:00.000Z') {
    this.dispatch({ type: 'add', id, title, quadrant: 'do', at: createdAt });
  }

  get titles() {
    return this.state.tasks.map((t) => t.title);
  }

  get stored(): Task[] {
    return load(this.storage).tasks;
  }
}

let server: FakeServer;

beforeEach(() => {
  vi.useFakeTimers();
  server = new FakeServer();
});

afterEach(() => {
  vi.useRealTimers();
});

/** Lets every pending request and what follows it finish, without moving the clock. */
const settle = () => vi.advanceTimersByTimeAsync(0);

describe('SyncEngine', () => {
  it('sends nothing, and keeps no replica, until sync is turned on', async () => {
    const a = new Device(server);
    a.engine.start();
    a.add('x');
    await vi.advanceTimersByTimeAsync(INTERVAL_MS * 3);
    expect(server.exchanges).toBe(0);
    expect(a.engine.getStatus()).toMatchObject({ enabled: false, label: null, conflicts: [] });
    expect([...a.storage.values.keys()]).toEqual(['todo-matrix/v1']);
  });

  it('turning it on is one exchange that worked: a merge of what both hold', async () => {
    const a = new Device(server);
    const b = new Device(server);
    a.add('x', 'From a');
    b.add('y', 'From b', '2026-12-02T09:00:00.000Z');
    a.engine.start();
    b.engine.start();
    expect(await a.engine.enable('')).toBeNull();
    expect(await b.engine.enable('')).toBeNull();
    expect(b.titles).toEqual(['From a', 'From b']);
    expect(b.engine.getStatus()).toMatchObject({ enabled: true, label: 'todo.test', failure: null, syncing: false });
    expect(b.engine.getStatus().lastSyncAt).not.toBeNull();
    // a hears of b's task at its next turn.
    await vi.advanceTimersByTimeAsync(INTERVAL_MS);
    expect(a.titles).toEqual(['From a', 'From b']);
    expect(a.stored).toEqual(a.state.tasks);
  });

  it('does not turn on when the first exchange fails, and says why', async () => {
    const a = new Device(server);
    a.add('x');
    server.down = true;
    expect(await a.engine.enable('')).toBe('unreachable');
    expect(a.engine.getStatus()).toMatchObject({ enabled: false, syncing: false });
    expect(loadSettings(a.storage).enabled).toBe(false);
    expect(await a.engine.enable('ftp://nope')).toBe('unreachable');
    server.down = false;
    server.status = 404;
    expect(await a.engine.enable('')).toBe('unsupported');
    expect(a.titles).toEqual(['Task x']);
  });

  it('sends a change shortly after it is made, and several made together once', async () => {
    const a = new Device(server);
    a.engine.start();
    await a.engine.enable('');
    const before = server.exchanges;
    a.add('x');
    a.add('y');
    a.dispatch({ type: 'toggle', id: 'x', at: '2026-12-01T10:00:00.000Z' });
    expect(server.exchanges).toBe(before);
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS);
    expect(server.exchanges).toBe(before + 1);
    expect(server.replica.records.map((r) => r.id)).toEqual(['x', 'y']);
    // What arrives from the server is not a change of this device's to send back.
    const b = new Device(server);
    b.engine.start();
    await b.engine.enable('');
    const quiet = server.exchanges;
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS * 2);
    expect(server.exchanges).toBe(quiet);
  });

  it('counts every way the list changes: each action, an import, a clear', async () => {
    const a = new Device(server);
    const b = new Device(server);
    a.engine.start();
    b.engine.start();
    await a.engine.enable('');
    await b.engine.enable('');
    const both = async () => {
      await vi.advanceTimersByTimeAsync(INTERVAL_MS);
      await vi.advanceTimersByTimeAsync(INTERVAL_MS);
      expect(b.state.tasks).toEqual(a.state.tasks);
    };
    a.add('x');
    a.add('y');
    await both();
    a.dispatch({ type: 'rename', id: 'x', title: 'Renamed' });
    await both();
    a.dispatch({ type: 'move', id: 'x', quadrant: 'later' });
    await both();
    a.dispatch({ type: 'toggle', id: 'y', at: '2026-12-01T10:00:00.000Z' });
    await both();
    a.dispatch({ type: 'clearDone', quadrant: 'do' });
    await both();
    expect(b.titles).toEqual(['Renamed']);
    a.dispatch({ type: 'import', tasks: [task('x', { title: 'From a backup' }), task('z', { createdAt: '2026-12-03T09:00:00.000Z' })] });
    await both();
    expect(b.titles).toEqual(['From a backup', 'Task z']);
    a.dispatch({ type: 'remove', id: 'z' });
    await both();
    expect(b.titles).toEqual(['From a backup']);
  });

  it('works alone while the server is away, says so, and catches up when it is back', async () => {
    const a = new Device(server);
    const b = new Device(server);
    a.engine.start();
    b.engine.start();
    await a.engine.enable('');
    await b.engine.enable('');
    server.down = true;
    a.add('x', 'Added while away');
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS);
    expect(a.engine.getStatus()).toMatchObject({ enabled: true, failure: 'unreachable', syncing: false });
    expect(a.titles).toEqual(['Added while away']);
    a.dispatch({ type: 'rename', id: 'x', title: 'And renamed' });
    server.down = false;
    // Back online: no waiting for the next turn.
    a.engine.wake();
    await settle();
    expect(a.engine.getStatus().failure).toBeNull();
    b.engine.wake();
    await settle();
    expect(b.titles).toEqual(['And renamed']);
  });

  it('keeps both versions of a task changed in two places, until either device picks', async () => {
    const a = new Device(server);
    const b = new Device(server);
    a.engine.start();
    b.engine.start();
    a.add('x', 'Pay rent');
    await a.engine.enable('');
    await b.engine.enable('');
    server.down = true;
    a.dispatch({ type: 'rename', id: 'x', title: 'Pay rent (a)' });
    b.dispatch({ type: 'rename', id: 'x', title: 'Pay rent (b)' });
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS);
    server.down = false;
    a.engine.wake();
    await settle();
    b.engine.wake();
    await settle();
    expect(b.titles).toEqual(['Pay rent (b)']);
    expect(b.engine.getStatus().conflicts.map((c) => c.versions.map((v) => v?.title))).toEqual([['Pay rent (b)', 'Pay rent (a)']]);
    a.engine.wake();
    await settle();
    expect(a.titles).toEqual(['Pay rent (a)']);
    expect(a.engine.getStatus().conflicts.map((c) => c.versions.map((v) => v?.title))).toEqual([['Pay rent (a)', 'Pay rent (b)']]);

    // An edit while it waits shows in the question straight away.
    a.dispatch({ type: 'move', id: 'x', quadrant: 'later' });
    expect(a.engine.getStatus().conflicts[0]?.versions[0]).toMatchObject({ title: 'Pay rent (a)', quadrant: 'later' });

    // a keeps b's. The pick goes out at once and settles it on b too.
    a.engine.keep('x', b.state.tasks[0]!);
    expect(a.titles).toEqual(['Pay rent (b)']);
    expect(a.engine.getStatus().conflicts).toEqual([]);
    await settle();
    b.engine.wake();
    await settle();
    expect(b.engine.getStatus().conflicts).toEqual([]);
    expect(b.state.tasks).toEqual(a.state.tasks);
    expect(storedReplica(a.storage)?.records).toEqual(storedReplica(b.storage)?.records);
  });

  it('does not write over an edit made while a request was out', async () => {
    const a = new Device(server);
    const b = new Device(server);
    a.engine.start();
    b.engine.start();
    a.add('x', 'Original');
    await a.engine.enable('');
    await b.engine.enable('');
    b.dispatch({ type: 'rename', id: 'x', title: 'From b' });
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS);

    // a's request is out (it will bring "From b") when a renames the task.
    let release = () => {};
    server.gate = new Promise((r) => (release = r));
    const out = a.engine.syncNow();
    await settle();
    a.dispatch({ type: 'rename', id: 'x', title: 'From a, meanwhile' });
    server.gate = null;
    release();
    await out;
    // Neither is lost: a still shows its own, and the two are asked about.
    expect(a.titles).toEqual(['From a, meanwhile']);
    expect(a.engine.getStatus().conflicts.map((c) => c.versions.map((v) => v?.title))).toEqual([['From a, meanwhile', 'From b']]);
  });

  it('writes the tasks before the replica, so a tab closed in between loses nothing', async () => {
    const a = new Device(server);
    const b = new Device(server);
    a.engine.start();
    b.engine.start();
    a.add('x', 'Original');
    await a.engine.enable('');
    await b.engine.enable('');
    b.dispatch({ type: 'rename', id: 'x', title: 'From b' });
    await vi.advanceTimersByTimeAsync(DEBOUNCE_MS);
    const order: string[] = [];
    const setItem = a.storage.setItem.bind(a.storage);
    a.storage.setItem = (key, value) => {
      order.push(key);
      setItem(key, value);
    };
    await a.engine.syncNow();
    // The request's own bookkeeping, then the answer: tasks, then replica.
    expect(order.slice(0, 3)).toEqual(['todo-matrix/sync/v1', 'todo-matrix/v1', 'todo-matrix/sync/v1']);
    expect(a.titles).toEqual(['From b']);
  });

  it('turning it off stops the calls and keeps everything', async () => {
    const a = new Device(server);
    a.engine.start();
    a.add('x');
    await a.engine.enable('');
    a.engine.disable();
    const before = server.exchanges;
    a.add('y');
    await vi.advanceTimersByTimeAsync(INTERVAL_MS * 2);
    expect(server.exchanges).toBe(before);
    expect(a.engine.getStatus()).toMatchObject({ enabled: false, label: null });
    expect(a.titles).toEqual(['Task x', 'Task y']);
    // Turned on again, what was done meanwhile goes out.
    await a.engine.enable('');
    expect(server.replica.records.map((r) => r.id)).toEqual(['x', 'y']);
  });

  it('a reopened page carries on: same instance, same setting, an exchange straight away', async () => {
    const a = new Device(server);
    a.engine.start();
    a.add('x');
    await a.engine.enable('');
    a.engine.stop();
    const instance = storedReplica(a.storage)?.instance;

    const reopened = new SyncEngine({ storage: a.storage, origin: server.base, apply: () => {}, fetch: server.fetch });
    expect(reopened.getStatus()).toMatchObject({ enabled: true, label: 'todo.test' });
    const before = server.exchanges;
    reopened.start();
    await settle();
    expect(server.exchanges).toBe(before + 1);
    expect(storedReplica(a.storage)?.instance).toBe(instance);
    reopened.stop();
    await vi.advanceTimersByTimeAsync(INTERVAL_MS * 2);
    expect(server.exchanges).toBe(before + 1);
  });

  it('calls that pile up while one is out share one more', async () => {
    const a = new Device(server);
    a.engine.start();
    await a.engine.enable('');
    const before = server.exchanges;
    let release = () => {};
    server.gate = new Promise((r) => (release = r));
    void a.engine.syncNow();
    void a.engine.syncNow();
    a.engine.wake();
    await settle();
    expect(a.engine.getStatus().syncing).toBe(true);
    server.gate = null;
    release();
    await settle();
    expect(server.exchanges).toBe(before + 2);
    expect(a.engine.getStatus().syncing).toBe(false);
  });

  it('asks whether the page\'s own server syncs', async () => {
    const a = new Device(server);
    expect(a.engine.getStatus().ownAvailable).toBeNull();
    await a.engine.checkOwn();
    expect(a.engine.getStatus().ownAvailable).toBe(true);
    server.down = true;
    await a.engine.checkOwn();
    expect(a.engine.getStatus().ownAvailable).toBe(false);
  });

  it('tells its listeners, and stops when they leave', async () => {
    const a = new Device(server);
    let heard = 0;
    const stop = a.engine.subscribe(() => heard++);
    await a.engine.checkOwn();
    expect(heard).toBeGreaterThan(0);
    stop();
    const was = heard;
    await a.engine.checkOwn();
    expect(heard).toBe(was);
  });
});
