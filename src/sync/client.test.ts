// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { emptyReplica, encode } from '../../scripts/sync-core.mjs';
import { exchange, parseServer, probe, type FetchLike } from './client.js';
import { FakeServer } from './fakes.js';

const PAGE = 'https://todo.example.com';

describe('parseServer', () => {
  it('reads an address the way the Android app does', () => {
    expect(parseServer('', PAGE)).toEqual({ base: PAGE, label: 'todo.example.com' });
    expect(parseServer('   ', 'http://192.168.1.20:8688')).toEqual({ base: 'http://192.168.1.20:8688', label: '192.168.1.20:8688' });
    expect(parseServer('pi.local', PAGE)).toEqual({ base: 'http://pi.local:8688', label: 'pi.local:8688' });
    expect(parseServer(' pi.local:9000/x?y#z ', PAGE)).toEqual({ base: 'http://pi.local:9000', label: 'pi.local:9000' });
    expect(parseServer('http://pi.local', PAGE)).toEqual({ base: 'http://pi.local', label: 'pi.local' });
    expect(parseServer('HTTPS://Todo.Example.com/app', PAGE)).toEqual({ base: 'https://todo.example.com', label: 'todo.example.com' });
    expect(parseServer('192.168.1.20', PAGE)?.base).toBe('http://192.168.1.20:8688');
    expect(parseServer('[::1]:8688', PAGE)?.base).toBe('http://[::1]:8688');
  });

  it('refuses what is not a server address', () => {
    for (const bad of ['ftp://pi.local', 'http://', 'user:pw@pi.local', 'http://user@pi.local', 'not an address', 'javascript:alert(1)']) {
      expect(parseServer(bad, PAGE), bad).toBeNull();
    }
  });
});

describe('probe', () => {
  it('is true only for a To Do Matrix server that syncs', async () => {
    const server = new FakeServer();
    const at = { base: server.base, label: 'todo.test' };
    expect(await probe(at, server.fetch)).toBe(true);
    server.down = true;
    expect(await probe(at, server.fetch)).toBe(false);
    const html: FetchLike = async () => new Response('<!doctype html>', { status: 200 });
    expect(await probe(at, html)).toBe(false);
    const missing: FetchLike = async () => new Response('not found', { status: 404 });
    expect(await probe(at, missing)).toBe(false);
    const other: FetchLike = async () => new Response('{"ok":true,"app":"something-else"}', { status: 200 });
    expect(await probe(at, other)).toBe(false);
  });
});

describe('exchange', () => {
  const mine = emptyReplica('web-a');

  it('sends the replica as JSON and returns the server\'s', async () => {
    const server = new FakeServer();
    let sent: RequestInit | undefined;
    const spy: FetchLike = (input, init) => {
      sent = init;
      return server.fetch(input, init);
    };
    const out = await exchange({ base: server.base, label: 'x' }, mine, spy, PAGE);
    expect(out).toEqual({ ok: true, replica: server.replica });
    expect(sent?.method).toBe('POST');
    expect(sent?.headers).toEqual({ 'content-type': 'application/json' });
    expect(JSON.parse(String(sent?.body))).toEqual(encode(mine));
  });

  it('says why it failed', async () => {
    const server = new FakeServer();
    const at = { base: server.base, label: 'x' };
    const failure = async (fetchFn: FetchLike, page = server.base) => {
      const out = await exchange(at, mine, fetchFn, page);
      return out.ok ? null : out.failure;
    };
    server.down = true;
    expect(await failure(server.fetch)).toBe('unreachable');
    server.down = false;
    for (const [status, why] of [[409, 'format'], [403, 'refused'], [404, 'unsupported'], [405, 'unsupported'], [500, 'failed'], [503, 'failed'], [413, 'failed']] as const) {
      server.status = status;
      expect(await failure(server.fetch), String(status)).toBe(why);
    }
    // A static host that answers everything with its page; an older server.
    expect(await failure(async () => new Response('<!doctype html>', { status: 200 }))).toBe('unsupported');
    expect(await failure(async () => new Response('{"tasks":[]}', { status: 200 }))).toBe('unsupported');
    expect(await failure(async () => new Response('{"format":2,"instance":"s","records":[]}', { status: 200 }))).toBe('format');
  });

  it('tells a server that keeps this page out from one that is not there', async () => {
    const server = new FakeServer();
    // What a browser does when CORS refuses: the call fails like a dead
    // network, but an opaque request still goes through.
    const cors: FetchLike = (input, init) =>
      init?.mode === 'no-cors' ? server.fetch(input, init) : Promise.reject(new TypeError('Failed to fetch'));
    const out = await exchange({ base: server.base, label: 'x' }, mine, cors, PAGE);
    expect(out).toEqual({ ok: false, failure: 'refused' });
    // Its own page is never "kept out": that is just unreachable.
    expect(await exchange({ base: server.base, label: 'x' }, mine, cors, server.base)).toEqual({ ok: false, failure: 'unreachable' });
  });
});
