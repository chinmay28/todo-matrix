import { decode, encode, type Replica } from '../../scripts/sync-core.mjs';
import type { SyncFailure } from './words.js';

/**
 * Carrying a replica to a server and back — one request (see the header of
 * scripts/serve.mjs). No state of its own; src/sync/engine.ts decides when.
 */

/** The port scripts/serve.mjs listens on unless told otherwise. */
export const DEFAULT_PORT = 8688;

const TIMEOUT_MS = 20_000;

export interface Server {
  /** Scheme, host and port, no trailing slash: what requests are made to. */
  base: string;
  /** What the screen calls it: the host, and the port when it is not the scheme's own. */
  label: string;
}

/**
 * Reads a server address as the Android app's first screen does
 * (core/ServerOrigin.kt): nothing typed is the server this page came from;
 * no scheme means http, and a bare host means serve.mjs's own port —
 * "pi.local" is "http://pi.local:8688". A path is dropped.
 */
export function parseServer(input: string, pageOrigin: string): Server | null {
  const text = input.trim();
  const hasScheme = /^[a-z][a-z0-9+.-]*:\/\//i.test(text);
  let url: URL;
  try {
    url = new URL(text === '' ? pageOrigin : hasScheme ? text : `http://${text}`);
  } catch {
    return null;
  }
  if ((url.protocol !== 'http:' && url.protocol !== 'https:') || url.hostname === '' || url.username !== '' || url.password !== '') {
    return null;
  }
  if (text !== '' && !hasScheme && url.port === '') url.port = String(DEFAULT_PORT);
  return { base: url.origin, label: url.host };
}

export type FetchLike = (input: string, init?: RequestInit) => Promise<Response>;

async function timed(fetchFn: FetchLike, url: string, init: RequestInit): Promise<Response> {
  const abort = new AbortController();
  const timer = setTimeout(() => abort.abort(), TIMEOUT_MS);
  try {
    return await fetchFn(url, { ...init, signal: abort.signal, cache: 'no-store' });
  } finally {
    clearTimeout(timer);
  }
}

/** Whether `server` is a To Do Matrix server that syncs (GET /api/sync). */
export async function probe(server: Server, fetchFn: FetchLike): Promise<boolean> {
  try {
    const res = await timed(fetchFn, `${server.base}/api/sync`, { method: 'GET' });
    if (!res.ok) return false;
    const o = (await res.json()) as { ok?: unknown; app?: unknown };
    return o.ok === true && o.app === 'todo-matrix';
  } catch {
    return false;
  }
}

export type ExchangeResult = { ok: true; replica: Replica } | { ok: false; failure: SyncFailure };

/**
 * One exchange: sends `replica`, returns the server's, which by then has
 * taken it in. `pageOrigin` only helps say why a call failed.
 */
export async function exchange(server: Server, replica: Replica, fetchFn: FetchLike, pageOrigin: string): Promise<ExchangeResult> {
  let res: Response;
  try {
    res = await timed(fetchFn, `${server.base}/api/sync/exchange`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(encode(replica)),
    });
  } catch {
    return { ok: false, failure: (await refusedByCors(server, fetchFn, pageOrigin)) ? 'refused' : 'unreachable' };
  }
  if (res.status === 409) return { ok: false, failure: 'format' };
  if (res.status === 403) return { ok: false, failure: 'refused' };
  if (res.status === 404 || res.status === 405) return { ok: false, failure: 'unsupported' };
  if (!res.ok) return { ok: false, failure: 'failed' };
  let body: unknown;
  try {
    body = await res.json();
  } catch {
    // A static host answering every path with its page.
    return { ok: false, failure: 'unsupported' };
  }
  const out = decode(body);
  if (!out.ok) return { ok: false, failure: out.error === 'format' ? 'format' : 'unsupported' };
  return { ok: true, replica: out.replica };
}

/**
 * A browser reports a server that is there but does not let this page's
 * origin in exactly as it reports one that is not there. An opaque request,
 * which needs no permission, tells the two apart.
 */
async function refusedByCors(server: Server, fetchFn: FetchLike, pageOrigin: string): Promise<boolean> {
  if (server.base === pageOrigin) return false;
  try {
    await timed(fetchFn, `${server.base}/healthz`, { method: 'GET', mode: 'no-cors' });
    return true;
  } catch {
    return false;
  }
}
