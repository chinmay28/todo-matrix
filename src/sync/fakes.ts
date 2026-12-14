import { decode, emptyReplica, encode, merge, type Replica } from '../../scripts/sync-core.mjs';
import type { FetchLike } from './client.js';

/** localStorage, in memory. */
export class MemoryStorage implements Pick<Storage, 'getItem' | 'setItem'> {
  readonly values = new Map<string, string>();
  getItem(key: string): string | null {
    return this.values.get(key) ?? null;
  }
  setItem(key: string, value: string): void {
    this.values.set(key, value);
  }
}

/**
 * scripts/serve.mjs's sync endpoints as a `fetch`, for tests that are not
 * about the server (src/sync/server.test.ts runs the real one): the same
 * merge, the same answers, and a switch to be unreachable.
 */
export class FakeServer {
  replica: Replica = emptyReplica('server-fake');
  down = false;
  /** Answered with instead of an exchange, when set. */
  status: number | null = null;
  exchanges = 0;
  /** Held until released, to change things while a request is out. */
  gate: Promise<void> | null = null;

  constructor(readonly base = 'http://todo.test') {}

  fetch: FetchLike = async (input, init) => {
    if (this.down || !input.startsWith(`${this.base}/`)) throw new TypeError('Failed to fetch');
    const path = input.slice(this.base.length);
    const json = (status: number, body: unknown) =>
      new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
    if (path === '/healthz') return json(200, { ok: true });
    if (path === '/api/sync') return json(200, { ok: true, app: 'todo-matrix', format: 1 });
    if (path !== '/api/sync/exchange') return new Response('<!doctype html>', { status: 200 });
    if (this.status !== null) return json(this.status, { error: 'x' });
    const read = decode(JSON.parse(String(init?.body)));
    if (!read.ok) return json(read.error === 'format' ? 409 : 400, { error: read.error });
    this.exchanges++;
    this.replica = merge(this.replica, read.replica).replica;
    const answer = json(200, encode(this.replica));
    if (this.gate) await this.gate;
    return answer;
  };
}
