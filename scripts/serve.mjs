#!/usr/bin/env node
/**
 * The production server — the whole "backend" of To Do Matrix.
 *
 * It hands out the built PWA, and it is where instances that sync meet.
 * Tasks live on each device (a browser's localStorage, the Android app's
 * file) and every device works without this server; one that has sync turned
 * on calls POST /api/sync/exchange with what it holds, the server folds that
 * into its own copy and answers with the result, and the device folds that
 * in. The merge is ./sync-core.mjs — the same file the PWA bundles — so the
 * server is just one more instance, with no rules of its own.
 *
 * Deliberately dependency-free (node: built-ins and sync-core.mjs only): the
 * quickstart installs no npm packages on the serving path, and there is
 * nothing to upgrade or audit beyond Node itself.
 *
 *   node scripts/serve.mjs --dir dist --port 8688 --host 0.0.0.0 --data ./todo-matrix-sync.json
 *
 * Flags override env vars, which override defaults — the same precedence
 * CountRoster's serve command uses:
 *
 *   --dir           WEB_DIR                  dist
 *   --port          PORT                     8688
 *   --host          HOST                     0.0.0.0
 *   --data          TODOMATRIX_DATA          todo-matrix-sync.json (in the working directory); `off` to not sync
 *   --sync-origins  TODOMATRIX_SYNC_ORIGINS  (none) other web origins whose pages may sync here, comma-separated, or *
 *
 * Behavior the PWA depends on:
 *   - SPA fallback: an extensionless path serves index.html (client routing),
 *     but a missing *file* is a real 404 — a broken asset reference must not
 *     come back as HTML.
 *   - Cache headers: hashed /assets/ are immutable; index.html, sw.js and the
 *     manifest are no-cache so a deploy is picked up on the next visit and
 *     the service worker can update itself.
 *   - /healthz answers the quickstart's health check.
 *
 * Syncing:
 *   - GET  /api/sync            says that this server syncs, and how much it holds.
 *   - POST /api/sync/exchange   takes a replica (JSON, sync-core.mjs `encode`),
 *                               answers with the server's own after folding it in.
 *   - The copy is one JSON file (--data), replaced atomically and only after
 *     it changed; the answer is sent once it is on disk. A file that cannot
 *     be read is set aside, never written over — every device still holds its
 *     tasks and the next exchange brings them back.
 *   - There is no account and no password: like the rest of this server it is
 *     for a network you trust. A page served from somewhere else may sync
 *     here only if its origin is listed (--sync-origins); every other
 *     browser page is kept out by CORS, and the exchange takes nothing but
 *     application/json, which a page cannot send across origins unasked.
 */
import { createServer } from 'node:http';
import { promises as fs, readFileSync, renameSync } from 'node:fs';
import { basename, dirname, extname, join, resolve, sep } from 'node:path';
import { decode, emptyReplica, encode, FORMAT, merge, newInstance } from './sync-core.mjs';

function arg(flag, envName, fallback) {
  const i = process.argv.indexOf(flag);
  if (i !== -1 && process.argv[i + 1]) return process.argv[i + 1];
  return process.env[envName] ?? fallback;
}

const ROOT = resolve(arg('--dir', 'WEB_DIR', 'dist'));
const PORT = Number(arg('--port', 'PORT', '8688'));
const HOST = arg('--host', 'HOST', '0.0.0.0');
const DATA = arg('--data', 'TODOMATRIX_DATA', 'todo-matrix-sync.json');
const SYNC_ORIGINS = arg('--sync-origins', 'TODOMATRIX_SYNC_ORIGINS', '')
  .split(',')
  .map((o) => o.trim().replace(/\/+$/, ''))
  .filter(Boolean);

/** The most an exchange may carry: far more than any task list, far less than memory. */
const MAX_BODY = 8 * 1024 * 1024;

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.txt': 'text/plain; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
  '.woff2': 'font/woff2',
};

async function readFileOrNull(path) {
  try {
    const stat = await fs.stat(path);
    if (!stat.isFile()) return null;
    return await fs.readFile(path);
  } catch {
    return null;
  }
}

function send(res, status, body, headers) {
  res.writeHead(status, headers);
  res.end(body);
}

const JSON_TYPE = { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' };

function sendJson(res, status, value, headers = {}) {
  send(res, status, JSON.stringify(value), { ...JSON_TYPE, ...headers });
}

// ---------------------------------------------------------------------------
// The server's copy of the tasks: a replica (sync-core.mjs) in one file.

/**
 * Reads the data file. Missing: an empty replica. Unreadable: set aside
 * under another name and an empty replica — written over, the file could
 * never be looked at again. From a later To Do Matrix: left exactly as it
 * is, and this server does not sync until it is upgraded (`error`).
 */
function openStore(file) {
  const fresh = () => emptyReplica(newInstance('server'));
  let text;
  try {
    text = readFileSync(file, 'utf8');
  } catch (e) {
    if (e.code === 'ENOENT') return { replica: fresh(), error: null };
    return { replica: null, error: `cannot read ${file}: ${e.message}` };
  }
  let read;
  try {
    read = decode(JSON.parse(text));
  } catch {
    read = { ok: false, error: 'invalid' };
  }
  if (read.ok) return { replica: read.replica, error: null };
  if (read.error === 'format') {
    return { replica: null, error: `${file} was written by a newer To Do Matrix; upgrade this server to sync` };
  }
  const aside = join(dirname(file), `${basename(file, '.json')}.unreadable-${Date.now()}.json`);
  try {
    renameSync(file, aside);
    console.error(`sync: ${file} could not be read as sync data; kept as ${aside}, starting empty`);
    return { replica: fresh(), error: null };
  } catch (e) {
    return { replica: null, error: `${file} could not be read as sync data, nor set aside: ${e.message}` };
  }
}

/** Replaces the data file, all or nothing: a crash leaves the old file or the new one. */
async function writeStore(file, replica) {
  await fs.mkdir(dirname(file), { recursive: true });
  const tmp = `${file}.${process.pid}.tmp`;
  const handle = await fs.open(tmp, 'w', 0o600);
  try {
    await handle.writeFile(`${JSON.stringify(encode(replica))}\n`);
    await handle.sync();
  } finally {
    await handle.close();
  }
  await fs.rename(tmp, file);
}

const DATA_FILE = DATA === 'off' ? null : resolve(DATA);
const store = DATA_FILE ? openStore(DATA_FILE) : { replica: null, error: null };
if (store.error) console.error(`sync: ${store.error}`);
let updatedAt = null;
// One exchange at a time: each folds into what the one before left.
let turn = Promise.resolve();

/** Folds a caller's replica into the server's and returns the server's, once it is on disk. */
function exchange(remote) {
  const run = turn.then(async () => {
    const next = merge(store.replica, remote).replica;
    if (JSON.stringify(next.records) !== JSON.stringify(store.replica.records)) {
      await writeStore(DATA_FILE, next);
      store.replica = next;
      updatedAt = new Date().toISOString();
    }
    return store.replica;
  });
  turn = run.catch(() => {});
  return run;
}

/** The request's body as text, or null once it is past MAX_BODY. */
function readBody(req) {
  return new Promise((done, fail) => {
    const chunks = [];
    let size = 0;
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY) {
        done(null);
        req.resume();
        req.removeAllListeners('data');
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => done(Buffer.concat(chunks).toString('utf8')));
    req.on('error', fail);
  });
}

/**
 * The CORS headers a request from another origin's page is answered with,
 * or null when that origin is not let in. A request with no Origin (a page
 * of this server's own, the Android app, curl) needs none.
 */
function corsHeaders(req) {
  const origin = req.headers.origin;
  if (!origin) return {};
  if (SYNC_ORIGINS.includes('*') || SYNC_ORIGINS.includes(origin)) {
    return { 'access-control-allow-origin': origin, vary: 'origin' };
  }
  // The page's own server: no header needed, and none given.
  return {};
}

async function handleSync(req, res, pathname) {
  const cors = corsHeaders(req);
  if (req.method === 'OPTIONS') {
    return send(res, 204, null, {
      ...cors,
      ...(cors['access-control-allow-origin']
        ? { 'access-control-allow-methods': 'GET, POST', 'access-control-allow-headers': 'content-type', 'access-control-max-age': '600' }
        : {}),
    });
  }
  if (!DATA_FILE) return sendJson(res, 404, { error: 'this server does not sync' }, cors);
  if (!store.replica) return sendJson(res, 503, { error: store.error }, cors);

  if (pathname === '/api/sync' && (req.method === 'GET' || req.method === 'HEAD')) {
    const records = store.replica.records;
    return sendJson(
      res,
      200,
      {
        ok: true,
        app: 'todo-matrix',
        format: FORMAT,
        instance: store.replica.instance,
        tasks: records.filter((r) => r.versions.some((v) => v.task !== null)).length,
        conflicts: records.filter((r) => r.versions.length > 1).length,
        updatedAt,
      },
      cors,
    );
  }
  if (pathname !== '/api/sync/exchange') return sendJson(res, 404, { error: 'not found' }, cors);
  if (req.method !== 'POST') return sendJson(res, 405, { error: 'method not allowed' }, { ...cors, allow: 'POST, OPTIONS' });
  // Nothing but JSON: a page on another origin cannot send that without
  // asking first (a preflight), and the answer to that is corsHeaders'.
  if ((req.headers['content-type'] ?? '').split(';')[0].trim().toLowerCase() !== 'application/json') {
    return sendJson(res, 415, { error: 'send application/json' }, cors);
  }
  if (Number(req.headers['content-length'] ?? 0) > MAX_BODY) {
    return sendJson(res, 413, { error: 'too large' }, { ...cors, connection: 'close' });
  }
  const text = await readBody(req);
  if (text === null) return sendJson(res, 413, { error: 'too large' }, { ...cors, connection: 'close' });
  let read;
  try {
    read = decode(JSON.parse(text));
  } catch {
    read = { ok: false, error: 'invalid' };
  }
  if (!read.ok) {
    return read.error === 'format'
      ? sendJson(res, 409, { error: 'format', format: FORMAT }, cors)
      : sendJson(res, 400, { error: 'not a To Do Matrix sync state' }, cors);
  }
  try {
    return sendJson(res, 200, encode(await exchange(read.replica)), cors);
  } catch (e) {
    console.error(`sync: could not save ${DATA_FILE}: ${e.message}`);
    return sendJson(res, 500, { error: 'could not save' }, cors);
  }
}

const server = createServer(async (req, res) => {
  let pathname;
  try {
    pathname = decodeURIComponent(new URL(req.url, 'http://localhost').pathname);
  } catch {
    return send(res, 400, 'bad request', { 'content-type': 'text/plain; charset=utf-8' });
  }

  if (pathname === '/api/sync' || pathname.startsWith('/api/sync/')) {
    try {
      return await handleSync(req, res, pathname);
    } catch (e) {
      console.error(`sync: ${e.stack ?? e}`);
      if (!res.headersSent) return sendJson(res, 500, { error: 'failed' });
      return res.destroy();
    }
  }

  if (req.method !== 'GET' && req.method !== 'HEAD') {
    return send(res, 405, 'method not allowed', {
      'content-type': 'text/plain; charset=utf-8',
      allow: 'GET, HEAD',
    });
  }

  if (pathname === '/healthz') {
    return send(res, 200, '{"ok":true}', { 'content-type': 'application/json; charset=utf-8' });
  }

  // Resolve inside the web root only — a `..` that escapes it is a 404, not
  // a file read.
  let filePath = resolve(join(ROOT, pathname));
  if (filePath !== ROOT && !filePath.startsWith(ROOT + sep)) {
    return send(res, 404, 'not found', { 'content-type': 'text/plain; charset=utf-8' });
  }
  if (pathname.endsWith('/')) filePath = join(filePath, 'index.html');

  let body = await readFileOrNull(filePath);
  let served = filePath;
  if (body === null) {
    // SPA fallback for extensionless navigations; missing files stay 404.
    if (extname(filePath) !== '') {
      return send(res, 404, 'not found', { 'content-type': 'text/plain; charset=utf-8' });
    }
    served = join(ROOT, 'index.html');
    body = await readFileOrNull(served);
    if (body === null) {
      return send(res, 404, 'not found', { 'content-type': 'text/plain; charset=utf-8' });
    }
  }

  const immutable = pathname.startsWith('/assets/');
  const headers = {
    'content-type': MIME[extname(served)] ?? 'application/octet-stream',
    'content-length': body.byteLength,
    'cache-control': immutable ? 'public, max-age=31536000, immutable' : 'no-cache',
  };
  if (req.method === 'HEAD') {
    res.writeHead(200, headers);
    return res.end();
  }
  return send(res, 200, body, headers);
});

server.listen(PORT, HOST, () => {
  // The port as bound: `--port 0` asks the system for a free one.
  console.log(`serving ${ROOT} on http://${HOST}:${server.address().port}`);
  console.log(DATA_FILE ? `sync data in ${DATA_FILE}` : 'sync is off (--data off)');
});

// An exchange answers only once its change is on disk, so stopping between
// requests loses nothing; let the one in flight finish.
for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => {
    server.close(() => process.exit(0));
    server.closeIdleConnections();
    setTimeout(() => process.exit(0), 5000).unref();
  });
}
