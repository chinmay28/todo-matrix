// @vitest-environment node
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  applyChanges,
  bump,
  compare,
  conflicts,
  decode,
  emptyReplica,
  encode,
  fold,
  FORMAT,
  isTask,
  merge,
  mergeVV,
  QUADRANT_IDS,
  resolve,
  sameTask,
  track,
  type Replica,
  type Task,
} from '../../scripts/sync-core.mjs';
import { isTask as storeIsTask } from '../store.js';
import { QUADRANTS } from '../types.js';
import {
  applyCases,
  conflictCases,
  decodeCases,
  mergeCases,
  pickCases,
  replica,
  resolveCases,
  T1,
  task,
  trackCases,
  ver,
  wordCases,
} from './cases.js';
import * as words from './words.js';

describe('version vectors', () => {
  it('compare tells newer, older, equal and concurrent apart', () => {
    expect(compare({}, {})).toBe('equal');
    expect(compare({ a: 1 }, { a: 1 })).toBe('equal');
    expect(compare({ a: 2 }, { a: 1 })).toBe('newer');
    expect(compare({ a: 1, b: 1 }, { a: 1 })).toBe('newer');
    expect(compare({ a: 1 }, { a: 1, b: 1 })).toBe('older');
    expect(compare({}, { a: 1 })).toBe('older');
    expect(compare({ a: 2 }, { a: 1, b: 1 })).toBe('concurrent');
    expect(compare({ a: 1 }, { b: 1 })).toBe('concurrent');
  });

  it('merge has seen everything either has, and changes neither', () => {
    const a = { b: 1, a: 3 };
    const b = { c: 2, a: 1 };
    const m = mergeVV(a, b);
    expect(m).toEqual({ a: 3, b: 1, c: 2 });
    expect(Object.keys(m)).toEqual(['a', 'b', 'c']);
    expect(a).toEqual({ b: 1, a: 3 });
    expect(compare(m, a)).toBe('newer');
    expect(compare(m, b)).toBe('newer');
  });

  it('bump is one more change by that instance', () => {
    const a = { a: 1 };
    expect(bump(a, 'a')).toEqual({ a: 2 });
    expect(bump(a, 'b')).toEqual({ a: 1, b: 1 });
    expect(bump({}, 'a')).toEqual({ a: 1 });
    expect(a).toEqual({ a: 1 });
    expect(compare(bump(a, 'b'), a)).toBe('newer');
  });
});

describe('fold: one version meets the versions held', () => {
  const x = task('x');
  const y = task('x', { title: 'other' });

  it('never leaves a version older than another, nor two that say the same', () => {
    const all = [ver({ a: 1 }, x), ver({ a: 2 }, y), ver({ a: 1, b: 1 }, y), ver({ c: 1 }, null), ver({ c: 1, a: 1 }, null), ver({ a: 1 }, x)];
    const out = all.reduce(fold, []);
    for (const p of out) {
      for (const q of out) {
        if (p === q) continue;
        expect(['concurrent', 'equal']).toContain(compare(p.vv, q.vv));
        expect(sameTask(p.task, q.task)).toBe(false);
      }
    }
    expect(out).toEqual([ver({ a: 2, b: 1 }, y), ver({ a: 1, c: 1 }, null)]);
  });

  it('does not let an old copy settle a conflict it has no say in', () => {
    // b changed x to y having seen a:1; a then changed it to something else.
    // The stale a:1 copy says what one side says, but it is older than b's.
    const held = [ver({ a: 2 }, task('x', { title: 'mine' })), ver({ a: 1, b: 1 }, y)];
    expect(fold(held, ver({ a: 1 }, task('x', { title: 'mine' })))).toBe(held);
  });

  it('returns what it was given when nothing changes', () => {
    const held = [ver({ a: 2 }, x)];
    expect(fold(held, ver({ a: 1 }, y))).toBe(held);
    expect(fold(held, ver({ a: 2 }, x))).toBe(held);
  });
});

// What each merge case must mean: the copy the task list shows afterwards,
// whether the record is in conflict, and how many changes the list is given.
const meaning: Record<string, { id?: string; shown: Task | null; conflict: boolean; changes: number }> = {
  'a task never heard of arrives': { shown: task('x'), conflict: false, changes: 1 },
  'a newer copy replaces mine': { shown: task('x', { title: 'Edited on b' }), conflict: false, changes: 1 },
  'an older copy changes nothing': { shown: task('x', { title: 'Edited on a' }), conflict: false, changes: 0 },
  'the same copy changes nothing': { shown: task('x'), conflict: false, changes: 0 },
  'the same change made in both places is joined, not asked about': { shown: task('x', { quadrant: 'later' }), conflict: false, changes: 0 },
  'different changes made in both places are both kept': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'a newer deletion removes mine': { shown: null, conflict: false, changes: 1 },
  'a deletion of a task never heard of is remembered': { shown: null, conflict: false, changes: 0 },
  'a stale copy does not bring a deleted task back': { shown: null, conflict: false, changes: 0 },
  'a copy newer than my deletion brings the task back': { shown: task('x', { title: 'Edited on b' }), conflict: false, changes: 1 },
  'deleted here and changed there is a conflict': { shown: null, conflict: true, changes: 0 },
  'changed here and deleted there is a conflict': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'deleted in both places is joined': { shown: null, conflict: false, changes: 0 },
  'a conflict parked at the server reaches a device that holds one side': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'a conflict parked at the server reaches a device that holds neither side': { shown: task('x', { title: 'Edited on b' }), conflict: true, changes: 1 },
  'a pick made elsewhere settles the conflict here': { shown: task('x', { title: 'Edited on b' }), conflict: false, changes: 1 },
  'two different picks are a conflict again': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'the same pick made in two places is joined': { shown: task('x', { title: 'Edited on b' }), conflict: false, changes: 0 },
  'the same state a second time changes nothing': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'changes to different tasks never conflict': { id: 'y', shown: task('y', { completedAt: T1 }), conflict: false, changes: 1 },
  'a third change joins a conflict of two': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'a copy one side of a conflict has already seen changes nothing': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'one version number with two contents is kept as a conflict': { shown: task('x', { title: 'Edited on a' }), conflict: true, changes: 0 },
  'a newer copy takes the place of the side of a conflict it follows': { shown: task('x', { quadrant: 'later' }), conflict: true, changes: 1 },
  'a task arrives next to my own': { id: 'n', shown: task('n', { createdAt: T1 }), conflict: false, changes: 1 },
};

describe('merge, case by case', () => {
  for (const c of mergeCases) {
    it(c.name, () => {
      const want = meaning[c.name];
      if (!want) throw new Error(`no meaning given for "${c.name}"`);
      const before = JSON.stringify([c.replica, c.remote]);
      const out = merge(c.replica, c.remote);
      const id = want.id ?? 'x';
      const record = out.replica.records.find((r) => r.id === id);
      expect(record?.versions[0]?.task ?? null).toEqual(want.shown);
      expect((record?.versions.length ?? 0) > 1).toBe(want.conflict);
      expect(out.changes).toHaveLength(want.changes);
      expect(out.replica.instance).toBe(c.replica.instance);
      // Pure: neither argument is touched.
      expect(JSON.stringify([c.replica, c.remote])).toBe(before);
      // Folding the same state in again changes nothing.
      const again = merge(out.replica, c.remote);
      expect(again.replica).toEqual(out.replica);
      expect(again.changes).toEqual([]);
      // What the list is told matches what the replica now shows.
      const tasks = c.replica.records.flatMap((r) => (r.versions[0]?.task ? [r.versions[0].task] : []));
      const listed = applyChanges(tasks, out.changes);
      expect(track(out.replica, listed)).toEqual(out.replica);
    });
  }

  it('the server, taking the same two states in either order, holds the same versions', () => {
    for (const c of mergeCases) {
      const one = merge(merge(emptyReplica('s'), c.replica).replica, c.remote).replica;
      const other = merge(merge(emptyReplica('s'), c.remote).replica, c.replica).replica;
      const set = (r: Replica) =>
        r.records.map((rec) => [rec.id, rec.versions.map((v) => JSON.stringify(v)).sort()]);
      expect(set(one), c.name).toEqual(set(other));
    }
  });
});

describe('track', () => {
  it('counts each kind of change once, as this instance, and is then at rest', () => {
    for (const c of trackCases) {
      const out = track(c.replica, c.tasks);
      expect(track(out, c.tasks), c.name).toBe(out);
      const listed = new Map(c.tasks.map((t) => [t.id, t]));
      for (const r of out.records) {
        const now = listed.get(r.id);
        const first = r.versions[0]?.task ?? null;
        if (now) expect(first, c.name).toMatchObject({ title: now.title, quadrant: now.quadrant, completedAt: now.completedAt });
        else expect(first, c.name).toBeNull();
      }
    }
  });

  it('a change here is newer than what the replica held', () => {
    const before = replica('a', { x: [ver({ b: 3 }, task('x'))] });
    const after = track(before, [task('x', { completedAt: T1 })]);
    expect(after.records[0]?.versions).toEqual([ver({ a: 1, b: 3 }, task('x', { completedAt: T1 }))]);
    const gone = track(after, []);
    expect(gone.records[0]?.versions).toEqual([ver({ a: 2, b: 3 }, null)]);
  });
});

describe('resolve', () => {
  it('the pick is newer than every version there was, so everyone takes it', () => {
    for (const c of resolveCases) {
      const out = resolve(c.replica, c.id, c.keep);
      const was = c.replica.records.find((r) => r.id === c.id);
      const now = out.replica.records.find((r) => r.id === c.id);
      if (out.replica === c.replica) {
        expect(out.changes, c.name).toEqual([]);
        continue;
      }
      expect(now?.versions, c.name).toHaveLength(1);
      expect(now?.versions[0]?.task ?? null, c.name).toEqual(c.keep);
      for (const v of was?.versions ?? []) expect(compare(now!.versions[0]!.vv, v.vv), c.name).toBe('newer');
      // Any instance still holding the conflict settles on the pick.
      const other = merge({ instance: 'z', records: c.replica.records }, out.replica);
      expect(conflicts(other.replica), c.name).toEqual([]);
    }
  });

  it('leaves alone what is not a conflict or not a version held', () => {
    const untouched = resolveCases.filter((c) => resolve(c.replica, c.id, c.keep).replica === c.replica).map((c) => c.name);
    expect(untouched).toEqual([
      'a version that is no longer held changes nothing',
      'no such task changes nothing',
      'a task that is not in conflict changes nothing',
    ]);
  });
});

/** Both devices settle the conflict while apart, then exchange through a server until nothing moves. */
function pickedApart(c: (typeof pickCases)[number]) {
  const a = resolve(c.a, c.id, c.keepA).replica;
  const b = resolve(c.b, c.id, c.keepB).replica;
  let server = emptyReplica('s');
  let [a2, b2] = [a, b];
  for (let round = 0; round < 3; round++) {
    server = merge(server, a2).replica;
    a2 = merge(a2, server).replica;
    server = merge(server, b2).replica;
    b2 = merge(b2, server).replica;
  }
  return { pickedA: a, pickedB: b, a: a2, b: b2, server };
}

describe('a conflict settled on two devices before they are next in touch', () => {
  for (const c of pickCases) {
    it(c.name, () => {
      const out = pickedApart(c);
      const va = out.pickedA.records[0]!.versions;
      const vb = out.pickedB.records[0]!.versions;
      expect([va.length, vb.length]).toEqual([1, 1]);
      // Never one version number for two picks: each counts as its device's change.
      expect(compare(va[0]!.vv, vb[0]!.vv)).toBe('concurrent');
      const same = sameTask(c.keepA, c.keepB);
      for (const r of [out.a, out.b, out.server]) {
        expect(conflicts(r)).toHaveLength(same ? 0 : 1);
        expect(r.records[0]!.versions.map((v) => JSON.stringify(v)).sort()).toEqual(
          out.server.records[0]!.versions.map((v) => JSON.stringify(v)).sort(),
        );
      }
      if (same) {
        expect(out.a.records).toEqual(out.b.records);
        expect(out.a.records[0]!.versions[0]!.task).toEqual(c.keepA);
      } else {
        // Each still shows its own pick, and holds the other's to ask about.
        expect(out.a.records[0]!.versions.map((v) => v.task)).toEqual([c.keepA, c.keepB]);
        expect(out.b.records[0]!.versions.map((v) => v.task)).toEqual([c.keepB, c.keepA]);
        // Asked again, one answer settles it everywhere.
        const settled = resolve(out.a, c.id, c.keepB).replica;
        expect(conflicts(merge(out.b, settled).replica)).toEqual([]);
        expect(merge(out.b, settled).replica.records[0]!.versions[0]!.task).toEqual(c.keepB);
      }
    });
  }
});

describe('encode / decode', () => {
  it('round-trips', () => {
    for (const c of [...mergeCases, ...trackCases, ...resolveCases, ...conflictCases]) {
      const text = JSON.stringify(encode(c.replica));
      expect(decode(JSON.parse(text)), c.name).toEqual({ ok: true, replica: c.replica });
    }
    expect(encode(emptyReplica('a'))).toEqual({ format: FORMAT, instance: 'a', records: [] });
  });
});

describe('held to the rest of the app', () => {
  it('has the quadrants of src/types.ts', () => {
    expect([...QUADRANT_IDS]).toEqual(QUADRANTS.map((q) => q.id));
  });

  it('calls a task what src/store.ts does', () => {
    const rows: unknown[] = [
      task('a'),
      task('b', { completedAt: T1 }),
      { ...task('c'), quadrant: 'nope' },
      { ...task('d'), completedAt: undefined },
      { id: 1 },
      null,
      'x',
      [],
      { ...task('e'), extra: 1 },
    ];
    for (const row of rows) expect(isTask(row)).toBe(storeIsTask(row));
  });
});

// ---------------------------------------------------------------------------
// Several devices and a server, changing things and exchanging at random:
// whatever the order, once everyone has exchanged and every conflict has
// been picked, all of them hold the same tasks.

function rng(seed: number) {
  let s = seed >>> 0;
  return () => {
    s = (Math.imul(s, 1664525) + 1013904223) >>> 0;
    return s / 0x100000000;
  };
}

interface Device {
  replica: Replica;
  tasks: Task[];
}

function exchange(d: Device, server: { replica: Replica }) {
  const out = track(d.replica, d.tasks);
  // The server folds the caller's state in and answers with its own…
  server.replica = merge(server.replica, JSON.parse(JSON.stringify(out)) as Replica).replica;
  // …which the caller folds in.
  const back = merge(out, JSON.parse(JSON.stringify(server.replica)) as Replica);
  d.replica = back.replica;
  d.tasks = applyChanges(d.tasks, back.changes);
}

describe('any number of instances converge', () => {
  for (const seed of [1, 2, 3, 4, 5, 6, 7, 8]) {
    it(`seed ${seed}`, () => {
      const rand = rng(seed);
      const pick = <T,>(xs: readonly T[]): T => xs[Math.floor(rand() * xs.length)] as T;
      const server = { replica: emptyReplica('s') };
      const devices: Device[] = ['a', 'b', 'c'].map((i) => ({ replica: emptyReplica(i), tasks: [] }));
      const ids = ['t1', 't2', 't3', 't4'];
      let asked = 0;
      for (let step = 0; step < 400; step++) {
        const d = pick(devices);
        const id = pick(ids);
        const roll = rand();
        const held = d.tasks.find((t) => t.id === id);
        if (roll < 0.25) {
          exchange(d, server);
        } else if (roll < 0.35) {
          // Pick a side of a waiting conflict.
          const c = conflicts(track(d.replica, d.tasks))[0];
          if (c) {
            asked++;
            const out = resolve(track(d.replica, d.tasks), c.id, pick(c.versions));
            d.replica = out.replica;
            d.tasks = applyChanges(d.tasks, out.changes);
          }
        } else if (!held) {
          if (roll < 0.7) d.tasks = [...d.tasks, task(id, { title: `${id} from ${d.replica.instance} at ${step}` })];
        } else if (roll < 0.5) {
          d.tasks = d.tasks.filter((t) => t.id !== id);
        } else if (roll < 0.75) {
          d.tasks = d.tasks.map((t) => (t.id === id ? { ...t, title: `${id} by ${d.replica.instance} at ${step}` } : t));
        } else {
          d.tasks = d.tasks.map((t) => (t.id === id ? { ...t, quadrant: pick(QUADRANT_IDS) } : t));
        }
        // Whatever happened, a replica never shows other than its list.
        for (const dev of devices) {
          const r = track(dev.replica, dev.tasks);
          const shown = r.records.flatMap((rec) => (rec.versions[0]?.task ? [rec.versions[0].task] : []));
          expect(shown.map((t) => t.id).sort()).toEqual(dev.tasks.map((t) => t.id).sort());
        }
      }
      expect(asked).toBeGreaterThan(0);
      // Everyone back in touch; each conflict picked on whichever device sees it first.
      for (let round = 0; round < 6; round++) {
        for (const d of devices) {
          exchange(d, server);
          for (const c of conflicts(d.replica)) {
            const out = resolve(d.replica, c.id, c.versions[0] ?? null);
            d.replica = out.replica;
            d.tasks = applyChanges(d.tasks, out.changes);
          }
          // The pick goes out before the next device looks.
          exchange(d, server);
        }
      }
      const sorted = (ts: Task[]) => [...ts].sort((p, q) => (p.id < q.id ? -1 : 1));
      for (const d of devices) {
        expect(conflicts(d.replica)).toEqual([]);
        expect(sorted(d.tasks)).toEqual(sorted(devices[0]!.tasks));
        expect(d.replica.records).toEqual(server.replica.records);
      }
    });
  }
});

// ---------------------------------------------------------------------------
// The cases shared with the Android app (core/Sync.kt, core/SyncWords.kt):
// inputs from ./cases.ts, answers from this implementation, held in one file
// that SyncCasesTest runs too. UPDATE_SYNC_CASES=1 npm test rewrites it.

const CASES = join(process.cwd(), 'apps/android/core/src/test/resources/sync-cases.json');

function computed() {
  const wordFns = words as unknown as Record<string, (...args: never[]) => string>;
  return {
    about:
      'Sync cases shared by scripts/sync-core.mjs + src/sync/words.ts (src/sync/core.test.ts) and the Android ' +
      "app's core/Sync.kt + core/SyncWords.kt (SyncCasesTest). Written by UPDATE_SYNC_CASES=1 npm test from " +
      'src/sync/cases.ts; never edited by hand.',
    merge: mergeCases.map((c) => ({ ...c, replica: encode(c.replica), remote: encode(c.remote), expect: encoded(merge(c.replica, c.remote)) })),
    track: trackCases.map((c) => ({ ...c, replica: encode(c.replica), expect: encode(track(c.replica, c.tasks)) })),
    picks: pickCases.map((c) => {
      const out = pickedApart(c);
      return {
        ...c,
        a: encode(c.a),
        b: encode(c.b),
        expect: { pickedA: encode(out.pickedA), pickedB: encode(out.pickedB), a: encode(out.a), b: encode(out.b), server: encode(out.server) },
      };
    }),
    resolve: resolveCases.map((c) => ({ ...c, replica: encode(c.replica), expect: encoded(resolve(c.replica, c.id, c.keep)) })),
    apply: applyCases.map((c) => ({ ...c, expect: applyChanges(c.tasks, c.changes) })),
    conflicts: conflictCases.map((c) => ({ ...c, replica: encode(c.replica), expect: conflicts(c.replica) })),
    decode: decodeCases.map((c) => {
      const out = decode(c.input);
      return { ...c, expect: out.ok ? { ok: true, replica: encode(out.replica) } : out };
    }),
    words: Object.fromEntries(
      Object.entries(wordCases).map(([fn, calls]) => [
        fn,
        calls.map((args) => ({ args, expect: wordFns[fn]!(...(args as unknown as never[])) })),
      ]),
    ),
  };
}

function encoded(out: { replica: Replica; changes: unknown }) {
  return { replica: encode(out.replica), changes: out.changes };
}

describe('cases shared with the Android app', () => {
  it('sync-cases.json holds every case and this implementation\'s answer to it', () => {
    const text = `${JSON.stringify(computed(), null, 2)}\n`;
    if (process.env['UPDATE_SYNC_CASES'] === '1' || !existsSync(CASES)) writeFileSync(CASES, text);
    expect(readFileSync(CASES, 'utf8')).toBe(text);
  });

  it('words every function of src/sync/words.ts', () => {
    expect(Object.keys(wordCases).sort()).toEqual(Object.keys(words).sort());
  });
});
