// @ts-check
/**
 * Syncing To Do Matrix instances — the merge, and nothing else.
 *
 * Every copy of the tasks is an *instance*: each browser or installed PWA,
 * the Android app's phone mode, and a self-hosted server (scripts/serve.mjs),
 * which is only the place the others meet. Each is whole by itself and keeps
 * working when it can reach nobody. This file is what makes any two of them
 * that exchange state end up holding the same tasks. Nothing here does I/O:
 * serve.mjs and src/sync/ carry state from one to another, and this module —
 * the same file, imported by both — decides what to do with what arrives.
 * (The Android app's phone mode has it again in Kotlin, core/Sync.kt, held to
 * this one by the shared cases in apps/android/core/src/test/resources/
 * sync-cases.json.)
 *
 * The contract:
 *
 *   - A task carries a version vector (VV): for each instance that changed
 *     it, how many changes that instance made. A copy that has seen
 *     everything another has is the newer one and replaces it — that is how
 *     a change made while apart arrives later.
 *   - A deletion is a version too (`task: null`, a tombstone), so "deleted
 *     over there" can be told from "never heard of it".
 *   - Where two copies each hold a change the other has not seen, and they
 *     differ, nothing is overwritten: the record keeps *both* versions (and
 *     passes both on) until a person picks one (`resolve`). The pick is a
 *     version newer than all of them, so it travels like any other change
 *     and settles the question everywhere. The same change made twice is not
 *     a conflict; changes to different tasks never are.
 *   - Folding in the same state twice, or an old one, changes nothing, so an
 *     exchange that is lost or repeated does no harm.
 *
 * A record's first version is the one its instance shows in the task list;
 * the others, when there are any, are what the conflict sheet asks about.
 *
 * Plain JavaScript on purpose: Node runs it as it is (serve.mjs has no build
 * step and no dependencies), Vite bundles it, and tsc checks it (checkJs).
 */

/** The version of what an exchange carries and of the stored replica. */
export const FORMAT = 1;

/** The quadrant ids, as src/types.ts has them (a test holds the two together). */
export const QUADRANT_IDS = /** @type {const} */ (['do', 'schedule', 'delegate', 'later']);

/**
 * @typedef {{ id: string, title: string, quadrant: 'do' | 'schedule' | 'delegate' | 'later', createdAt: string, completedAt: string | null }} Task
 * @typedef {Record<string, number>} VV  instance id → changes made; keys kept sorted
 * @typedef {{ vv: VV, task: Task | null }} Version  `task: null` is a deletion
 * @typedef {{ id: string, versions: Version[] }} SyncRecord  one or more versions, none older than another
 * @typedef {{ instance: string, records: SyncRecord[] }} Replica  records sorted by id
 * @typedef {{ id: string, from: Task | null, to: Task | null }} Change  what a task list is to do: `from` is what it must still hold
 * @typedef {{ id: string, title: string, versions: Array<Task | null> }} Conflict  first: the copy shown here
 * @typedef {'equal' | 'newer' | 'older' | 'concurrent'} Order
 */

const INSTANCE = /^[A-Za-z0-9._-]{1,64}$/;

/** @param {string} a @param {string} b */
function byCodeUnit(a, b) {
  return a < b ? -1 : a > b ? 1 : 0;
}

// ---------------------------------------------------------------------------
// Version vectors

/**
 * How `a` stands to `b`: `newer` when a has seen everything b has and more.
 * @param {VV} a @param {VV} b @returns {Order}
 */
export function compare(a, b) {
  let ahead = false;
  let behind = false;
  for (const k of Object.keys(a)) if ((a[k] ?? 0) > (b[k] ?? 0)) ahead = true;
  for (const k of Object.keys(b)) if ((b[k] ?? 0) > (a[k] ?? 0)) behind = true;
  if (ahead && behind) return 'concurrent';
  if (ahead) return 'newer';
  if (behind) return 'older';
  return 'equal';
}

/**
 * A version that has seen everything either has.
 * @param {VV} a @param {VV} b @returns {VV}
 */
export function mergeVV(a, b) {
  /** @type {VV} */
  const out = {};
  for (const k of [...new Set([...Object.keys(a), ...Object.keys(b)])].sort(byCodeUnit)) {
    out[k] = Math.max(a[k] ?? 0, b[k] ?? 0);
  }
  return out;
}

/**
 * `a` with one more change by `instance`.
 * @param {VV} a @param {string} instance @returns {VV}
 */
export function bump(a, instance) {
  return mergeVV(a, { [instance]: (a[instance] ?? 0) + 1 });
}

// ---------------------------------------------------------------------------
// Tasks

/**
 * Whether `value` is a task (src/store.ts isTask, which the server cannot import).
 * @param {unknown} value @returns {value is Task}
 */
export function isTask(value) {
  if (typeof value !== 'object' || value === null) return false;
  const t = /** @type {Record<string, unknown>} */ (value);
  return (
    typeof t['id'] === 'string' &&
    typeof t['title'] === 'string' &&
    QUADRANT_IDS.some((q) => q === t['quadrant']) &&
    typeof t['createdAt'] === 'string' &&
    (t['completedAt'] === null || typeof t['completedAt'] === 'string')
  );
}

/** Just the task's own fields, in the order the web app writes them. @param {Task} t @returns {Task} */
function plain(t) {
  return { id: t.id, title: t.title, quadrant: t.quadrant, createdAt: t.createdAt, completedAt: t.completedAt };
}

/**
 * Whether two copies say the same thing (two deletions do).
 * @param {Task | null} a @param {Task | null} b
 */
export function sameTask(a, b) {
  if (a === null || b === null) return a === b;
  return (
    a.id === b.id &&
    a.title === b.title &&
    a.quadrant === b.quadrant &&
    a.createdAt === b.createdAt &&
    a.completedAt === b.completedAt
  );
}

// ---------------------------------------------------------------------------
// Deciding: one version meets the versions a record already holds

/**
 * Folds `v` into `versions` — the whole of the deciding:
 *
 *   - `v` is older than a version held, or is one of them → nothing changes;
 *   - `v` says the same as a version held → they become one, at a version
 *     that has seen both (the same change made twice is not a conflict);
 *   - `v` is newer than versions held → it takes their place;
 *   - otherwise `v` is concurrent with what is held and differs → it is kept
 *     beside them, and the record is in conflict until `resolve`.
 *
 * The result never holds a version older than another, nor two that say the
 * same; the order of what was held is kept, so the first stays the first.
 *
 * @param {Version[]} versions @param {Version} v @returns {Version[]}
 */
export function fold(versions, v) {
  for (const e of versions) {
    const order = compare(v.vv, e.vv);
    // Equal with different content cannot come from a healthy instance (it
    // takes two with one id — a copied browser profile); kept as a conflict
    // rather than dropped unseen.
    if (order === 'older' || (order === 'equal' && sameTask(e.task, v.task))) return versions;
  }
  const twin = versions.findIndex((e) => sameTask(e.task, v.task));
  if (twin !== -1) {
    const held = /** @type {Version} */ (versions[twin]);
    const joined = { vv: mergeVV(held.vv, v.vv), task: held.task };
    return versions.flatMap((e, i) => (i === twin ? [joined] : compare(e.vv, joined.vv) === 'older' ? [] : [e]));
  }
  /** @type {Version[]} */
  const out = [];
  let placed = false;
  for (const e of versions) {
    if (compare(e.vv, v.vv) !== 'older') out.push(e);
    else if (!placed) {
      out.push(v);
      placed = true;
    }
  }
  if (!placed) out.push(v);
  return out;
}

/** @param {Version[]} versions @returns {Version[]} */
function settle(versions) {
  return versions.reduce(fold, /** @type {Version[]} */ ([]));
}

/** @param {SyncRecord | undefined} record @returns {Task | null} */
function shown(record) {
  return record?.versions[0]?.task ?? null;
}

// ---------------------------------------------------------------------------
// Replicas

/** @param {string} instance @returns {Replica} */
export function emptyReplica(instance) {
  return { instance, records: [] };
}

/** @param {Replica} replica @param {Map<string, SyncRecord>} records @returns {Replica} */
function withRecords(replica, records) {
  return {
    instance: replica.instance,
    records: [...records.values()].sort((a, b) => byCodeUnit(a.id, b.id)),
  };
}

/** @param {Replica} replica */
function recordMap(replica) {
  return new Map(replica.records.map((r) => [r.id, r]));
}

/**
 * Counts what this instance changed since the replica was last brought up to
 * date, by comparing it with the task list as it is now: a task the replica
 * has not heard of is new, one that reads differently was edited, one that is
 * gone was deleted. Because it looks at the result rather than at how it came
 * about, no way of changing the list — a reducer action, an import, another
 * tab — can go uncounted. Tracking twice counts nothing twice (the second
 * time returns the replica it was given).
 *
 * @param {Replica} replica @param {readonly Task[]} tasks @returns {Replica}
 */
export function track(replica, tasks) {
  const records = recordMap(replica);
  const listed = new Map(tasks.map((t) => [t.id, plain(t)]));
  let counted = false;
  for (const record of replica.records) {
    const [first, ...others] = record.versions;
    if (!first) continue;
    const now = listed.get(record.id) ?? null;
    if (sameTask(first.task, now)) continue;
    const mine = { vv: bump(first.vv, replica.instance), task: now };
    records.set(record.id, { id: record.id, versions: settle([mine, ...others]) });
    counted = true;
  }
  for (const [id, task] of listed) {
    if (records.has(id)) continue;
    records.set(id, { id, versions: [{ vv: bump({}, replica.instance), task }] });
    counted = true;
  }
  // The replica itself when there was nothing to count, so a caller can tell.
  return counted ? withRecords(replica, records) : replica;
}

/**
 * Folds another instance's state into this one. Returns the replica as it
 * now stands and what the task list is to do about it (`applyChanges`).
 * `track` first, so that what this instance changed is counted as its own.
 *
 * @param {Replica} replica @param {Replica} remote
 * @returns {{ replica: Replica, changes: Change[] }}
 */
export function merge(replica, remote) {
  const records = recordMap(replica);
  /** @type {Change[]} */
  const changes = [];
  for (const theirs of remote.records) {
    const mine = records.get(theirs.id);
    const versions = theirs.versions.reduce(fold, mine?.versions ?? []);
    if (versions.length === 0) continue;
    const next = { id: theirs.id, versions };
    records.set(theirs.id, next);
    if (!sameTask(shown(mine), shown(next))) changes.push({ id: theirs.id, from: shown(mine), to: shown(next) });
  }
  return { replica: withRecords(replica, records), changes: changes.sort((a, b) => byCodeUnit(a.id, b.id)) };
}

/**
 * The records with more than one version: what was changed in two places
 * while they were apart, waiting for someone to pick.
 * @param {Replica} replica @returns {Conflict[]}
 */
export function conflicts(replica) {
  return replica.records
    .filter((r) => r.versions.length > 1)
    .map((r) => ({
      id: r.id,
      title: r.versions.find((v) => v.task !== null)?.task?.title ?? '',
      versions: r.versions.map((v) => v.task),
    }));
}

/**
 * Settles a conflict by keeping the version that says `keep` (`null`: the
 * deletion). The result has seen every version the record held and counts as
 * one more change by this instance, so every other instance takes it without
 * asking again. Where the record holds no such version (the conflict was
 * settled elsewhere in the meantime) nothing changes.
 *
 * @param {Replica} replica @param {string} id @param {Task | null} keep
 * @returns {{ replica: Replica, changes: Change[] }}
 */
export function resolve(replica, id, keep) {
  const records = recordMap(replica);
  const record = records.get(id);
  const kept = record?.versions.find((v) => sameTask(v.task, keep));
  if (!record || !kept || record.versions.length < 2) return { replica, changes: [] };
  const seen = record.versions.reduce((vv, v) => mergeVV(vv, v.vv), /** @type {VV} */ ({}));
  records.set(id, { id, versions: [{ vv: bump(seen, replica.instance), task: kept.task }] });
  const from = shown(record);
  return {
    replica: withRecords(replica, records),
    changes: sameTask(from, kept.task) ? [] : [{ id, from, to: kept.task }],
  };
}

/**
 * Applies a merge's changes to a task list. Each change names what the list
 * must still hold for it to apply (`from`); a task that was edited, deleted
 * or added again in the meantime is left as it is — the next `track` counts
 * that as a change of this instance's, newer than what arrived. Tasks keep
 * their order; an arriving task goes in by its creation time (then its id,
 * so every instance places it the same).
 *
 * @param {readonly Task[]} tasks @param {readonly Change[]} changes @returns {Task[]}
 */
export function applyChanges(tasks, changes) {
  if (changes.length === 0) return [...tasks];
  const byId = new Map(changes.map((c) => [c.id, c]));
  const held = new Set(tasks.map((t) => t.id));
  /** @type {Task[]} */
  const out = [];
  for (const t of tasks) {
    const c = byId.get(t.id);
    if (!c || !sameTask(t, c.from)) out.push(t);
    else if (c.to !== null) out.push(c.to);
  }
  const arriving = changes
    .filter((c) => c.from === null && c.to !== null && !held.has(c.id))
    .map((c) => /** @type {Task} */ (c.to))
    .sort((a, b) => byCodeUnit(a.createdAt, b.createdAt) || byCodeUnit(a.id, b.id));
  for (const t of arriving) {
    const at = out.findIndex((o) => (byCodeUnit(o.createdAt, t.createdAt) || byCodeUnit(o.id, t.id)) > 0);
    if (at === -1) out.push(t);
    else out.splice(at, 0, t);
  }
  return out;
}

// ---------------------------------------------------------------------------
// The replica as JSON: what an exchange carries each way, and what each
// instance stores.
//
//   { "format": 1, "instance": "…",
//     "records": [ { "id": "…", "versions": [ { "vv": { "…": 2 }, "task": {…} | null } ] } ] }

/** @param {Replica} replica */
export function encode(replica) {
  return { format: FORMAT, instance: replica.instance, records: replica.records };
}

/**
 * Reads a replica out of parsed JSON. Strict about the envelope — a state in
 * a later format is refused (`format`), so two instances that disagree about
 * it do not sync until they run the same To Do Matrix — and lenient about
 * rows: what is not a record or a version is dropped, as a malformed task is
 * on load.
 *
 * @param {unknown} value
 * @returns {{ ok: true, replica: Replica } | { ok: false, error: 'invalid' | 'format' }}
 */
export function decode(value) {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return { ok: false, error: 'invalid' };
  const o = /** @type {Record<string, unknown>} */ (value);
  if (typeof o['format'] !== 'number') return { ok: false, error: 'invalid' };
  if (o['format'] !== FORMAT) return { ok: false, error: 'format' };
  const instance = o['instance'];
  const rows = o['records'];
  if (typeof instance !== 'string' || !INSTANCE.test(instance) || !Array.isArray(rows)) {
    return { ok: false, error: 'invalid' };
  }
  /** @type {Map<string, SyncRecord>} */
  const records = new Map();
  for (const row of rows) {
    if (typeof row !== 'object' || row === null) continue;
    const { id, versions } = /** @type {Record<string, unknown>} */ (row);
    if (typeof id !== 'string' || !Array.isArray(versions)) continue;
    const read = settle(versions.flatMap((v) => decodeVersion(id, v)));
    if (read.length > 0) records.set(id, { id, versions: (records.get(id)?.versions ?? []).concat(read).reduce(fold, []) });
  }
  return { ok: true, replica: withRecords({ instance, records: [] }, records) };
}

/** @param {string} id @param {unknown} value @returns {Version[]} */
function decodeVersion(id, value) {
  if (typeof value !== 'object' || value === null) return [];
  const o = /** @type {Record<string, unknown>} */ (value);
  const raw = o['vv'];
  const task = o['task'];
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) return [];
  if (task !== null && !(isTask(task) && task.id === id)) return [];
  /** @type {VV} */
  let vv = {};
  for (const [k, n] of Object.entries(raw)) {
    if (INSTANCE.test(k) && typeof n === 'number' && Number.isSafeInteger(n) && n > 0) vv = mergeVV(vv, { [k]: n });
  }
  // A version nobody made is not one.
  if (Object.keys(vv).length === 0) return [];
  return [{ vv, task: task === null ? null : plain(task) }];
}

/** A new instance id: `prefix` and a random UUID. @param {string} prefix */
export function newInstance(prefix) {
  const c = globalThis.crypto;
  const id =
    c && 'randomUUID' in c
      ? c.randomUUID()
      : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}-${Math.random().toString(36).slice(2, 12)}`;
  return `${prefix}-${id}`;
}
