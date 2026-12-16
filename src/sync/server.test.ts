// @vitest-environment node
import { spawn, type ChildProcess } from 'node:child_process';
import { existsSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  applyChanges,
  conflicts,
  decode,
  emptyReplica,
  encode,
  merge,
  resolve,
  track,
  type Replica,
  type Task,
} from '../../scripts/sync-core.mjs';
import { task } from './cases.js';

// The real server (scripts/serve.mjs), started as the installer starts it,
// on a port the system picks, with its data in a directory of the test's.

interface Server {
  url: string;
  proc: ChildProcess;
  stop(): Promise<void>;
}

let dir: string;
const running: Server[] = [];

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), 'todo-matrix-serve-'));
  writeFileSync(join(dir, 'index.html'), '<!doctype html><title>To Do Matrix</title>');
});

afterEach(async () => {
  await Promise.all(running.splice(0).map((s) => s.stop()));
  rmSync(dir, { recursive: true, force: true });
});

function start(extra: string[] = [], data = join(dir, 'state', 'sync.json')): Promise<Server> {
  return new Promise((done, fail) => {
    const proc = spawn(
      process.execPath,
      [join(process.cwd(), 'scripts/serve.mjs'), '--dir', dir, '--port', '0', '--host', '127.0.0.1', '--data', data, ...extra],
      { stdio: ['ignore', 'pipe', 'pipe'], env: { ...process.env, TODOMATRIX_SYNC_ORIGINS: '', TODOMATRIX_DATA: '' } },
    );
    let out = '';
    const exited = new Promise<void>((r) => proc.once('exit', () => r()));
    const server = (url: string): Server => ({
      url,
      proc,
      stop: async () => {
        proc.kill('SIGTERM');
        await exited;
      },
    });
    proc.stdout!.on('data', (chunk: Buffer) => {
      out += chunk.toString();
      const m = /serving .* on http:\/\/127\.0\.0\.1:(\d+)/.exec(out);
      if (m) {
        const s = server(`http://127.0.0.1:${m[1]}`);
        running.push(s);
        done(s);
      }
    });
    proc.stderr!.on('data', (chunk: Buffer) => (out += chunk.toString()));
    proc.once('exit', (code) => fail(new Error(`serve.mjs exited ${code}: ${out}`)));
  });
}

const post = (s: Server, body: unknown, headers: Record<string, string> = { 'content-type': 'application/json' }) =>
  fetch(`${s.url}/api/sync/exchange`, { method: 'POST', headers, body: typeof body === 'string' ? body : JSON.stringify(body) });

/** A device as src/sync/ drives one: a task list and a replica, exchanging with the server over HTTP. */
class Device {
  replica: Replica;
  tasks: Task[] = [];

  constructor(instance: string) {
    this.replica = emptyReplica(instance);
  }

  edit(fn: (tasks: Task[]) => Task[]) {
    this.tasks = fn(this.tasks);
  }

  async sync(s: Server) {
    const mine = track(this.replica, this.tasks);
    const res = await post(s, encode(mine));
    if (res.status !== 200) throw new Error(`exchange answered ${res.status}`);
    const theirs = decode(await res.json());
    if (!theirs.ok) throw new Error('the server answered with something that is not a replica');
    const out = merge(mine, theirs.replica);
    this.replica = out.replica;
    this.tasks = applyChanges(this.tasks, out.changes);
  }

  keep(id: string, version: Task | null) {
    const out = resolve(track(this.replica, this.tasks), id, version);
    this.replica = out.replica;
    this.tasks = applyChanges(this.tasks, out.changes);
  }

  get titles() {
    return this.tasks.map((t) => t.title);
  }
}

const rename = (id: string, title: string) => (tasks: Task[]) => tasks.map((t) => (t.id === id ? { ...t, title } : t));

describe('serve.mjs: the static server it always was', () => {
  it('serves the app, the health check and the SPA fallback', async () => {
    const s = await start();
    expect(await (await fetch(`${s.url}/`)).text()).toContain('To Do Matrix');
    expect(await (await fetch(`${s.url}/some/route`)).text()).toContain('To Do Matrix');
    expect(await (await fetch(`${s.url}/healthz`)).json()).toEqual({ ok: true });
    expect((await fetch(`${s.url}/missing.js`)).status).toBe(404);
    expect((await fetch(`${s.url}/`, { method: 'POST' })).status).toBe(405);
  });
});

describe('serve.mjs: syncing', () => {
  it('says that it syncs, and writes nothing until something is synced', async () => {
    const s = await start();
    const status = await (await fetch(`${s.url}/api/sync`)).json();
    expect(status).toMatchObject({ ok: true, app: 'todo-matrix', format: 1, tasks: 0, conflicts: 0 });
    expect(status.instance).toMatch(/^server-/);
    expect(existsSync(join(dir, 'state'))).toBe(false);
  });

  it('two devices diverge, one of them offline, and converge through it; a conflict waits for a pick made on either', async () => {
    const s = await start();
    const a = new Device('a');
    const b = new Device('b');

    // a adds two tasks; b, coming to the server for the first time with one
    // of its own, gets them — a merge, not a replace.
    a.edit(() => [task('rent', { title: 'Pay rent' }), task('milk', { title: 'Buy milk', createdAt: '2026-12-01T09:30:00.000Z' })]);
    b.edit(() => [task('walk', { title: 'Walk the dog', createdAt: '2026-12-02T09:00:00.000Z' })]);
    await a.sync(s);
    await b.sync(s);
    await a.sync(s);
    expect(b.titles).toEqual(['Pay rent', 'Buy milk', 'Walk the dog']);
    expect(a.titles).toEqual(b.titles);

    // b goes offline. Both change the rent task differently, each changes a
    // task the other leaves alone, and a deletes one.
    a.edit(rename('rent', 'Pay rent (a)'));
    a.edit(rename('milk', 'Buy oat milk'));
    b.edit(rename('rent', 'Pay rent (b)'));
    b.edit((ts) => ts.map((t) => (t.id === 'walk' ? { ...t, completedAt: '2026-12-02T10:00:00.000Z' } : t)));
    await a.sync(s);
    await a.sync(s);

    // b comes back: everything that does not collide arrives both ways…
    await b.sync(s);
    expect(b.titles).toEqual(['Pay rent (b)', 'Buy oat milk', 'Walk the dog']);
    // …and the collision is kept, both ways round, on b and at the server.
    expect(conflicts(b.replica)).toEqual([
      { id: 'rent', title: 'Pay rent (b)', versions: [task('rent', { title: 'Pay rent (b)' }), task('rent', { title: 'Pay rent (a)' })] },
    ]);
    expect(await (await fetch(`${s.url}/api/sync`)).json()).toMatchObject({ tasks: 3, conflicts: 1 });

    // a hears of it at its next exchange, still showing its own copy.
    await a.sync(s);
    expect(a.titles).toEqual(['Pay rent (a)', 'Buy oat milk', 'Walk the dog']);
    expect(a.tasks.find((t) => t.id === 'walk')?.completedAt).toBe('2026-12-02T10:00:00.000Z');
    expect(conflicts(a.replica).map((c) => c.versions.map((v) => v?.title))).toEqual([['Pay rent (a)', 'Pay rent (b)']]);

    // The pick is made on a — for b's version — and travels as a change.
    a.keep('rent', task('rent', { title: 'Pay rent (b)' }));
    await a.sync(s);
    await b.sync(s);
    for (const d of [a, b]) {
      expect(d.titles).toEqual(['Pay rent (b)', 'Buy oat milk', 'Walk the dog']);
      expect(conflicts(d.replica)).toEqual([]);
    }
    expect(a.replica.records).toEqual(b.replica.records);
    expect(await (await fetch(`${s.url}/api/sync`)).json()).toMatchObject({ tasks: 3, conflicts: 0 });
  });

  it('a deletion made while the other was changing the task is asked about, and a plain one just arrives', async () => {
    const s = await start();
    const a = new Device('a');
    const b = new Device('b');
    a.edit(() => [task('x'), task('y')]);
    await a.sync(s);
    await b.sync(s);
    a.edit((ts) => ts.filter((t) => t.id !== 'y'));
    a.edit((ts) => ts.filter((t) => t.id !== 'x'));
    b.edit(rename('x', 'Still wanted'));
    await a.sync(s);
    await b.sync(s);
    expect(b.titles).toEqual(['Still wanted']);
    expect(conflicts(b.replica)).toEqual([{ id: 'x', title: 'Still wanted', versions: [task('x', { title: 'Still wanted' }), null] }]);
    await a.sync(s);
    expect(a.titles).toEqual([]);
    expect(conflicts(a.replica).map((c) => c.versions)).toEqual([[null, task('x', { title: 'Still wanted' })]]);
    b.keep('x', null);
    await b.sync(s);
    await a.sync(s);
    expect([a.titles, b.titles, conflicts(a.replica), conflicts(b.replica)]).toEqual([[], [], [], []]);
  });

  it('keeps its copy across a restart, and a device that was away catches up from it', async () => {
    const data = join(dir, 'state', 'sync.json');
    let s = await start([], data);
    const a = new Device('a');
    a.edit(() => [task('x'), task('y')]);
    await a.sync(s);
    const saved = readFileSync(data, 'utf8');
    expect(decode(JSON.parse(saved))).toMatchObject({ ok: true });
    // An exchange that changes nothing writes nothing.
    await a.sync(s);
    expect(readFileSync(data, 'utf8')).toBe(saved);
    expect(readdirSync(join(dir, 'state'))).toEqual(['sync.json']);

    await s.stop();
    // While it is down a device keeps working, and an exchange simply fails.
    a.edit(rename('x', 'Changed while the server was down'));
    await expect(a.sync(s)).rejects.toThrow();
    expect(a.titles).toEqual(['Changed while the server was down', 'Task y']);

    s = await start([], data);
    const late = new Device('late');
    await late.sync(s);
    expect(late.titles).toEqual(['Task x', 'Task y']);
    await a.sync(s);
    await late.sync(s);
    expect(late.titles).toEqual(['Changed while the server was down', 'Task y']);
  });

  it('a lost data file costs nothing: the devices bring everything back', async () => {
    const data = join(dir, 'state', 'sync.json');
    let s = await start([], data);
    const a = new Device('a');
    a.edit(() => [task('x'), task('gone')]);
    await a.sync(s);
    a.edit((ts) => ts.filter((t) => t.id !== 'gone'));
    await a.sync(s);
    await s.stop();
    rmSync(data);
    s = await start([], data);
    expect(await (await fetch(`${s.url}/api/sync`)).json()).toMatchObject({ tasks: 0 });
    await a.sync(s);
    const b = new Device('b');
    await b.sync(s);
    expect(b.titles).toEqual(['Task x']);
    expect(b.replica.records).toEqual(a.replica.records);
  });

  it('sets a data file it cannot read aside rather than writing over it', async () => {
    const data = join(dir, 'state.json');
    for (const bad of ['{ half a file', '[]', '{"format":1}', 'null']) {
      writeFileSync(data, bad);
      const s = await start([], data);
      expect(await (await fetch(`${s.url}/api/sync`)).json()).toMatchObject({ ok: true, tasks: 0 });
      const aside = readdirSync(dir).filter((f) => f.startsWith('state.unreadable-'));
      expect(aside).toHaveLength(1);
      expect(readFileSync(join(dir, aside[0]!), 'utf8')).toBe(bad);
      const a = new Device('a');
      a.edit(() => [task('x')]);
      await a.sync(s);
      expect(decode(JSON.parse(readFileSync(data, 'utf8')))).toMatchObject({ ok: true });
      await s.stop();
      rmSync(join(dir, aside[0]!));
      rmSync(data);
    }
  });

  it('does not touch a data file from a newer version, and does not sync until upgraded', async () => {
    const data = join(dir, 'state.json');
    const newer = JSON.stringify({ format: 2, instance: 'server-x', records: [], somethingNew: true });
    writeFileSync(data, newer);
    const s = await start([], data);
    expect((await fetch(`${s.url}/api/sync`)).status).toBe(503);
    expect((await post(s, encode(emptyReplica('a')))).status).toBe(503);
    expect(readFileSync(data, 'utf8')).toBe(newer);
    expect(readdirSync(dir).sort()).toEqual(['index.html', 'state.json']);
    // The app itself is still served.
    expect((await fetch(`${s.url}/healthz`)).status).toBe(200);
  });

  it('refuses what is not an exchange', async () => {
    const s = await start();
    expect((await post(s, 'not json')).status).toBe(400);
    expect((await post(s, '[]')).status).toBe(400);
    expect((await post(s, { format: 1, instance: 'a' })).status).toBe(400);
    expect((await post(s, { format: 1, instance: 'not an id!', records: [] })).status).toBe(400);
    // A later format is told so, so the device can say "update both".
    const newer = await post(s, { format: 2, instance: 'a', records: [] });
    expect(newer.status).toBe(409);
    expect(await newer.json()).toEqual({ error: 'format', format: 1 });
    // Nothing but JSON, which is what keeps other sites' pages out.
    expect((await post(s, encode(emptyReplica('a')), { 'content-type': 'text/plain' })).status).toBe(415);
    expect((await post(s, encode(emptyReplica('a')), {})).status).toBe(415);
    expect((await fetch(`${s.url}/api/sync/exchange`)).status).toBe(405);
    expect((await fetch(`${s.url}/api/sync/other`)).status).toBe(404);
    // Rows that are not records are dropped, not fatal — and not stored.
    const res = await post(s, { format: 1, instance: 'a', records: [{ id: 'x', versions: [{ vv: { a: 1 }, task: { id: 'x' } }] }, 7] });
    expect(res.status).toBe(200);
    expect((await res.json()).records).toEqual([]);
    expect(existsSync(join(dir, 'state'))).toBe(false);
  });

  it('refuses a body past its limit without storing any of it', async () => {
    const s = await start();
    const huge = JSON.stringify({ format: 1, instance: 'a', records: [], pad: 'x'.repeat(9 * 1024 * 1024) });
    const status = await post(s, huge).then(
      (r) => r.status,
      () => 'closed',
    );
    expect([413, 'closed']).toContain(status);
    expect(await (await fetch(`${s.url}/api/sync`)).json()).toMatchObject({ ok: true, tasks: 0 });
    expect(existsSync(join(dir, 'state'))).toBe(false);
  });

  it('takes exchanges that arrive together one at a time', async () => {
    const s = await start();
    const devices = Array.from({ length: 8 }, (_, i) => {
      const d = new Device(`d${i}`);
      d.edit(() => [task(`t${i}`)]);
      return d;
    });
    await Promise.all(devices.map((d) => d.sync(s)));
    await Promise.all(devices.map((d) => d.sync(s)));
    for (const d of devices) expect(d.tasks.map((t) => t.id)).toEqual(devices.map((_, i) => `t${i}`));
    expect(await (await fetch(`${s.url}/api/sync`)).json()).toMatchObject({ tasks: 8 });
  });

  it('can be told not to sync at all', async () => {
    const s = await start([], 'off');
    expect((await fetch(`${s.url}/api/sync`)).status).toBe(404);
    expect((await post(s, encode(emptyReplica('a')))).status).toBe(404);
    expect((await fetch(`${s.url}/healthz`)).status).toBe(200);
  });
});

describe('serve.mjs: pages of other origins', () => {
  const preflight = (s: Server, origin: string) =>
    fetch(`${s.url}/api/sync/exchange`, {
      method: 'OPTIONS',
      headers: { origin, 'access-control-request-method': 'POST', 'access-control-request-headers': 'content-type' },
    });

  it('are not let in unless listed', async () => {
    const s = await start();
    const res = await preflight(s, 'https://elsewhere.example');
    expect(res.headers.get('access-control-allow-origin')).toBeNull();
    expect(res.headers.get('access-control-allow-methods')).toBeNull();
    const status = await fetch(`${s.url}/api/sync`, { headers: { origin: 'https://elsewhere.example' } });
    expect(status.headers.get('access-control-allow-origin')).toBeNull();
  });

  it('are let in by name, on the sync endpoints only', async () => {
    const s = await start(['--sync-origins', 'https://todo.example.com/, http://localhost:5173']);
    for (const origin of ['https://todo.example.com', 'http://localhost:5173']) {
      const res = await preflight(s, origin);
      expect(res.status).toBe(204);
      expect(res.headers.get('access-control-allow-origin')).toBe(origin);
      expect(res.headers.get('access-control-allow-headers')).toBe('content-type');
      const done = await post(s, encode(emptyReplica('a')), { 'content-type': 'application/json', origin });
      expect(done.headers.get('access-control-allow-origin')).toBe(origin);
      expect(done.headers.get('access-control-allow-credentials')).toBeNull();
    }
    expect((await preflight(s, 'https://elsewhere.example')).headers.get('access-control-allow-origin')).toBeNull();
    const page = await fetch(`${s.url}/`, { headers: { origin: 'https://todo.example.com' } });
    expect(page.headers.get('access-control-allow-origin')).toBeNull();
    expect((await fetch(`${s.url}/healthz`, { headers: { origin: 'https://todo.example.com' } })).headers.get('access-control-allow-origin')).toBeNull();
  });

  it('are all let in by *', async () => {
    const s = await start(['--sync-origins', '*']);
    expect((await preflight(s, 'https://anywhere.example')).headers.get('access-control-allow-origin')).toBe('https://anywhere.example');
  });
});
