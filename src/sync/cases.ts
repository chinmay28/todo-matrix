import type { Change, Replica, Task, Version, VV } from '../../scripts/sync-core.mjs';
import { encode } from '../../scripts/sync-core.mjs';

/**
 * The inputs of the shared sync cases. core.test.ts runs each through
 * scripts/sync-core.mjs and src/sync/words.ts and holds the answers in
 * apps/android/core/src/test/resources/sync-cases.json, which the Android
 * app's SyncCasesTest runs through core/Sync.kt and core/SyncWords.kt — so
 * the two implementations cannot drift apart. What each case must *mean* is
 * asserted by name in core.test.ts.
 *
 * Instances: `a` and `b` are devices, `s` a server. `a` is "here".
 */

export const T0 = '2026-12-01T09:00:00.000Z';
export const T1 = '2026-12-01T10:00:00.000Z';
export const T2 = '2026-12-01T11:00:00.000Z';

export const task = (id: string, extra: Partial<Task> = {}): Task => ({
  id,
  title: `Task ${id}`,
  quadrant: 'do',
  createdAt: T0,
  completedAt: null,
  ...extra,
});

export const ver = (vv: VV, t: Task | null): Version => ({ vv, task: t });

export const replica = (instance: string, records: Record<string, Version[]> = {}): Replica => ({
  instance,
  records: Object.keys(records)
    .sort()
    .map((id) => ({ id, versions: records[id] ?? [] })),
});

const x = task('x');
const xa = task('x', { title: 'Edited on a' });
const xb = task('x', { title: 'Edited on b' });
const xc = task('x', { quadrant: 'later' });

export const mergeCases: Array<{ name: string; replica: Replica; remote: Replica }> = [
  {
    name: 'a task never heard of arrives',
    replica: replica('a'),
    remote: replica('s', { x: [ver({ b: 1 }, x)] }),
  },
  {
    name: 'a newer copy replaces mine',
    replica: replica('a', { x: [ver({ a: 1 }, x)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xb)] }),
  },
  {
    name: 'an older copy changes nothing',
    replica: replica('a', { x: [ver({ a: 2, b: 1 }, xa)] }),
    remote: replica('s', { x: [ver({ b: 1 }, x)] }),
  },
  {
    name: 'the same copy changes nothing',
    replica: replica('a', { x: [ver({ a: 1 }, x)] }),
    remote: replica('s', { x: [ver({ a: 1 }, x)] }),
  },
  {
    name: 'the same change made in both places is joined, not asked about',
    replica: replica('a', { x: [ver({ a: 2 }, xc)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xc)] }),
  },
  {
    name: 'different changes made in both places are both kept',
    replica: replica('a', { x: [ver({ a: 2 }, xa)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xb)] }),
  },
  {
    name: 'a newer deletion removes mine',
    replica: replica('a', { x: [ver({ a: 1 }, x)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, null)] }),
  },
  {
    name: 'a deletion of a task never heard of is remembered',
    replica: replica('a'),
    remote: replica('s', { x: [ver({ b: 2 }, null)] }),
  },
  {
    name: 'a stale copy does not bring a deleted task back',
    replica: replica('a', { x: [ver({ a: 2, b: 1 }, null)] }),
    remote: replica('s', { x: [ver({ b: 1 }, x)] }),
  },
  {
    name: 'a copy newer than my deletion brings the task back',
    replica: replica('a', { x: [ver({ a: 2 }, null)] }),
    remote: replica('s', { x: [ver({ a: 2, b: 1 }, xb)] }),
  },
  {
    name: 'deleted here and changed there is a conflict',
    replica: replica('a', { x: [ver({ a: 2 }, null)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xb)] }),
  },
  {
    name: 'changed here and deleted there is a conflict',
    replica: replica('a', { x: [ver({ a: 2 }, xa)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, null)] }),
  },
  {
    name: 'deleted in both places is joined',
    replica: replica('a', { x: [ver({ a: 2 }, null)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, null)] }),
  },
  {
    name: 'a conflict parked at the server reaches a device that holds one side',
    replica: replica('a', { x: [ver({ a: 2 }, xa)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xb), ver({ a: 2 }, xa)] }),
  },
  {
    name: 'a conflict parked at the server reaches a device that holds neither side',
    replica: replica('a', { x: [ver({ a: 1 }, x)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xb), ver({ a: 1, c: 1 }, xc)] }),
  },
  {
    name: 'a pick made elsewhere settles the conflict here',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    remote: replica('s', { x: [ver({ a: 2, b: 2 }, xb)] }),
  },
  {
    name: 'two different picks are a conflict again',
    replica: replica('a', { x: [ver({ a: 3, b: 1 }, xa)] }),
    remote: replica('s', { x: [ver({ a: 2, b: 2 }, xb)] }),
  },
  {
    name: 'the same pick made in two places is joined',
    replica: replica('a', { x: [ver({ a: 3, b: 1 }, xb)] }),
    remote: replica('s', { x: [ver({ a: 2, b: 2 }, xb)] }),
  },
  {
    name: 'the same state a second time changes nothing',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xb)] }),
  },
  {
    name: 'changes to different tasks never conflict',
    replica: replica('a', { x: [ver({ a: 2 }, xa)], y: [ver({ b: 1 }, task('y'))] }),
    remote: replica('s', { x: [ver({ a: 1 }, x)], y: [ver({ b: 2 }, task('y', { completedAt: T1 }))] }),
  },
  {
    name: 'a third change joins a conflict of two',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    remote: replica('s', { x: [ver({ a: 1, c: 1 }, xc)] }),
  },
  {
    name: 'a copy one side of a conflict has already seen changes nothing',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 2 }, xb)] }),
    remote: replica('s', { x: [ver({ a: 1, b: 1 }, xc)] }),
  },
  {
    name: 'one version number with two contents is kept as a conflict',
    replica: replica('a', { x: [ver({ a: 2 }, xa)] }),
    remote: replica('s', { x: [ver({ a: 2 }, xb)] }),
  },
  {
    name: 'a newer copy takes the place of the side of a conflict it follows',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    remote: replica('s', { x: [ver({ a: 3 }, xc)] }),
  },
  {
    name: 'a task arrives next to my own',
    replica: replica('a', { m: [ver({ a: 1 }, task('m'))] }),
    remote: replica('s', { n: [ver({ b: 1 }, task('n', { createdAt: T1 }))], o: [ver({ b: 3 }, null)] }),
  },
];

export const trackCases: Array<{ name: string; replica: Replica; tasks: Task[] }> = [
  { name: 'a task the replica has not heard of is new', replica: replica('a'), tasks: [x, task('y')] },
  { name: 'a task that reads differently was edited', replica: replica('a', { x: [ver({ a: 1, b: 4 }, x)] }), tasks: [xa] },
  { name: 'a task that is gone was deleted', replica: replica('a', { x: [ver({ b: 1 }, x)] }), tasks: [] },
  { name: 'nothing changed, nothing counted', replica: replica('a', { x: [ver({ a: 3 }, xa)], y: [ver({ b: 1 }, null)] }), tasks: [xa] },
  { name: 'a deleted task that is back (an import) is a change', replica: replica('a', { x: [ver({ a: 2 }, null)] }), tasks: [x] },
  {
    name: 'an edit while in conflict counts on my side only',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    tasks: [xc],
  },
  {
    name: 'editing my side to say what the other says ends the conflict',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    tasks: [xb],
  },
  {
    name: 'deleting while in conflict keeps the other side',
    replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    tasks: [],
  },
  { name: 'a list naming one id twice counts the later row', replica: replica('a'), tasks: [x, xa] },
  {
    name: 'only the fields of a task are kept',
    replica: replica('a'),
    tasks: [{ ...x, note: 'not a field' } as Task],
  },
];

/**
 * One conflict, held by two devices, settled on each before they are next in
 * touch. A pick counts as a change by the device that made it (the versions
 * it saw, merged, then its own count bumped) — so two picks never come out at
 * one version number: different picks are concurrent and asked about again,
 * and the same pick twice is joined. (Merging without the bump would leave
 * both devices at an identical version with different tasks, each certain it
 * is up to date, for good.)
 */
export const pickCases: Array<{ name: string; a: Replica; b: Replica; id: string; keepA: Task | null; keepB: Task | null }> = [
  {
    name: 'different picks are asked about again',
    a: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    b: replica('b', { x: [ver({ a: 1, b: 1 }, xb), ver({ a: 2 }, xa)] }),
    id: 'x',
    keepA: xa,
    keepB: xb,
  },
  {
    name: 'the same pick on both converges',
    a: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }),
    b: replica('b', { x: [ver({ a: 1, b: 1 }, xb), ver({ a: 2 }, xa)] }),
    id: 'x',
    keepA: xb,
    keepB: xb,
  },
  {
    name: 'keeping the task on one and its deletion on the other is asked about again',
    a: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, null)] }),
    b: replica('b', { x: [ver({ a: 1, b: 1 }, null), ver({ a: 2 }, xa)] }),
    id: 'x',
    keepA: xa,
    keepB: null,
  },
  {
    name: 'keeping the deletion on both converges',
    a: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, null)] }),
    b: replica('b', { x: [ver({ a: 1, b: 1 }, null), ver({ a: 2 }, xa)] }),
    id: 'x',
    keepA: null,
    keepB: null,
  },
];

export const resolveCases: Array<{ name: string; replica: Replica; id: string; keep: Task | null }> = [
  { name: 'keeping mine changes nothing on screen', replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }), id: 'x', keep: xa },
  { name: 'keeping the other puts it on screen', replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }), id: 'x', keep: xb },
  { name: 'keeping the deletion removes mine', replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, null)] }), id: 'x', keep: null },
  { name: 'keeping the task over my deletion brings it back', replica: replica('a', { x: [ver({ a: 2 }, null), ver({ a: 1, b: 1 }, xb)] }), id: 'x', keep: xb },
  { name: 'keeping my deletion', replica: replica('a', { x: [ver({ a: 2 }, null), ver({ a: 1, b: 1 }, xb)] }), id: 'x', keep: null },
  { name: 'one of three', replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb), ver({ a: 1, c: 1 }, xc)] }), id: 'x', keep: xc },
  { name: 'a version that is no longer held changes nothing', replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }), id: 'x', keep: xc },
  { name: 'no such task changes nothing', replica: replica('a', { x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)] }), id: 'nope', keep: xa },
  { name: 'a task that is not in conflict changes nothing', replica: replica('a', { x: [ver({ a: 2 }, xa)] }), id: 'x', keep: xa },
];

const early = task('early', { createdAt: '2026-11-30T09:00:00.000Z' });
const mid = task('mid', { createdAt: T1 });
const late = task('late', { createdAt: T2 });

export const applyCases: Array<{ name: string; tasks: Task[]; changes: Change[] }> = [
  { name: 'no changes', tasks: [x], changes: [] },
  { name: 'an update where the task is as the sync saw it', tasks: [early, x, late], changes: [{ id: 'x', from: x, to: xb }] },
  { name: 'an update is skipped where the task has moved on', tasks: [xa], changes: [{ id: 'x', from: x, to: xb }] },
  { name: 'a removal', tasks: [early, x, late], changes: [{ id: 'x', from: x, to: null }] },
  { name: 'a removal is skipped where the task has moved on', tasks: [xa], changes: [{ id: 'x', from: x, to: null }] },
  { name: 'an update of a task that has gone is skipped', tasks: [early], changes: [{ id: 'x', from: x, to: xb }] },
  { name: 'an arrival goes in by its creation time', tasks: [early, late], changes: [{ id: 'mid', from: null, to: mid }] },
  { name: 'an arrival newer than everything goes last', tasks: [early, mid], changes: [{ id: 'late', from: null, to: late }] },
  {
    name: 'arrivals created at the same moment go in by id',
    tasks: [late],
    changes: [
      { id: 'z', from: null, to: task('z') },
      { id: 'b', from: null, to: task('b') },
      { id: 'early', from: null, to: early },
    ],
  },
  { name: 'an arrival is skipped where the id is already held', tasks: [xa], changes: [{ id: 'x', from: null, to: xb }] },
  {
    name: 'several at once',
    tasks: [early, x, late],
    changes: [
      { id: 'early', from: early, to: null },
      { id: 'mid', from: null, to: mid },
      { id: 'x', from: x, to: xc },
    ],
  },
];

export const conflictCases: Array<{ name: string; replica: Replica }> = [
  { name: 'none', replica: replica('a', { x: [ver({ a: 1 }, x)], y: [ver({ a: 2 }, null)] }) },
  {
    name: 'mine first, named by the copy that still has a title',
    replica: replica('a', {
      w: [ver({ a: 1 }, task('w'))],
      x: [ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xb)],
      y: [ver({ a: 2 }, null), ver({ a: 1, b: 1 }, task('y', { title: 'Still there' }))],
    }),
  },
];

const good = encode(replica('a', { x: [ver({ a: 2 }, xa)], y: [ver({ b: 1 }, null)] }));

export const decodeCases: Array<{ name: string; input: unknown }> = [
  { name: 'a replica as encode writes it', input: good },
  { name: 'not an object', input: [good] },
  { name: 'null', input: null },
  { name: 'no format', input: { instance: 'a', records: [] } },
  { name: 'a later format is refused as such', input: { ...good, format: 2 } },
  { name: 'no instance', input: { format: 1, records: [] } },
  { name: 'an instance id that is not one', input: { format: 1, instance: 'a b,c:1', records: [] } },
  { name: 'records that are not a list', input: { format: 1, instance: 'a', records: {} } },
  {
    name: 'rows that are not records are dropped',
    input: {
      format: 1,
      instance: 'a',
      records: [null, 3, { id: 7, versions: [] }, { id: 'x' }, { id: 'e', versions: [] }, { id: 'x', versions: [ver({ a: 1 }, x)] }],
    },
  },
  {
    name: 'versions that are not versions are dropped',
    input: {
      format: 1,
      instance: 'a',
      records: [
        {
          id: 'x',
          versions: [
            null,
            { vv: { a: 1 } },
            { vv: [1], task: null },
            { vv: {}, task: x },
            { vv: { a: 2 }, task: task('other') },
            { vv: { a: 2 }, task: { ...x, quadrant: 'nope' } },
            { vv: { a: 3 }, task: xa },
          ],
        },
      ],
    },
  },
  {
    name: 'counts that are not counts are dropped, and the rest sorted',
    input: {
      format: 1,
      instance: 'a',
      records: [{ id: 'x', versions: [{ vv: { z: 2, a: 1, bad: 0, neg: -1, half: 1.5, text: '3', 'no good': 4 }, task: null }] }],
    },
  },
  {
    name: 'versions a record should not hold together are settled',
    input: {
      format: 1,
      instance: 'a',
      records: [{ id: 'x', versions: [ver({ a: 1 }, x), ver({ a: 2 }, xa), ver({ a: 1, b: 1 }, xa), ver({ c: 1 }, xc)] }],
    },
  },
  {
    name: 'a record given twice is one record, and records come out sorted',
    input: {
      format: 1,
      instance: 'a',
      records: [
        { id: 'y', versions: [ver({ a: 1 }, task('y'))] },
        { id: 'x', versions: [ver({ a: 1 }, x)] },
        { id: 'y', versions: [ver({ a: 2 }, null)] },
      ],
    },
  },
  {
    name: 'only the fields of a task are kept',
    input: { format: 1, instance: 'a', records: [{ id: 'x', versions: [{ vv: { a: 1 }, task: { ...x, extra: true }, more: 1 }] }] },
  },
];

const done = task('d', { title: 'Call the bank', quadrant: 'schedule', completedAt: T1 });

/** Arguments of each wording function (src/sync/words.ts), by its name. */
export const wordCases = {
  noticeText: [
    [1, 'device'],
    [2, 'device'],
    [11, 'phone'],
  ],
  conflictWhat: [
    [[xa, xb], 'device'],
    [[xa, null], 'device'],
    [[null, xb], 'phone'],
    [[xa, xb, null], 'phone'],
    [[xa, null, null], 'device'],
  ],
  versionLabel: [
    [0, 'device'],
    [1, 'device'],
    [0, 'phone'],
    [2, 'phone'],
  ],
  versionTitle: [[xa], [null]],
  versionDetail: [[x], [done], [task('l', { quadrant: 'later' })], [task('g', { quadrant: 'delegate' })], [null]],
  keepLabel: [[xa], [null]],
  whereText: [
    [null, 'device'],
    ['pi.local:8688', 'device'],
    [null, 'phone'],
    ['todo.example.com', 'phone'],
  ],
  offerText: [['device'], ['phone']],
  statusText: [
    [null, true],
    [null, false],
    [0, false],
    [59_999, false],
    [60_000, false],
    [3_599_999, false],
    [3_600_000, false],
    [47 * 3_600_000, false],
    [48 * 3_600_000, false],
    [5_000, true],
  ],
  failureWhy: [
    ['unreachable', 'pi.local:8688'],
    ['unsupported', 'This server'],
    ['format', 'pi.local:8688'],
    ['refused', 'todo.example.com'],
    ['failed', 'pi.local:8688'],
  ],
  failureText: [
    ['unreachable', 'pi.local:8688', 'device'],
    ['unsupported', 'pi.local:8688', 'device'],
    ['format', 'pi.local:8688', 'phone'],
    ['refused', 'todo.example.com', 'device'],
    ['failed', 'pi.local:8688', 'phone'],
  ],
} as const;
