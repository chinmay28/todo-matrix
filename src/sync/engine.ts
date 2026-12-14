import {
  applyChanges,
  conflicts,
  merge,
  resolve,
  track,
  type Change,
  type Conflict,
  type Replica,
} from '../../scripts/sync-core.mjs';
import { load, save } from '../store.js';
import type { Task } from '../types.js';
import { exchange, parseServer, probe, type FetchLike, type Server } from './client.js';
import { loadReplica, loadSettings, saveReplica, saveSettings, storedReplica, type StorageLike } from './storage.js';
import type { SyncFailure } from './words.js';

/**
 * When this instance exchanges with its server, and what it does with the
 * answer. The deciding is scripts/sync-core.mjs and the request is
 * ./client.ts; this is the part in between, and it is thin:
 *
 *   - **Opt-in.** Nothing leaves the device until sync is turned on here,
 *     and turning it on takes one exchange that worked.
 *   - **Local-first.** The task list is the app's own (`todo-matrix/v1`),
 *     read and written exactly as without sync. A failed exchange changes
 *     nothing and is simply tried again: every INTERVAL, shortly after a
 *     change (DEBOUNCE), and when `wake` says the device is back online or
 *     on screen.
 *   - **Every change is counted**, however it was made: before anything is
 *     sent, `track` compares the stored list with the replica.
 *   - **Tasks are written before the replica.** A tab closed between the two
 *     leaves a list that is ahead of its bookkeeping, which the next `track`
 *     reads as a local change saying what the server already says — joined,
 *     never asked about. The other order could undo what just arrived.
 *
 * It reads the tasks from storage, not from the page's memory, so two tabs
 * of one browser see one list and one replica.
 */

export const INTERVAL_MS = 30_000;
export const DEBOUNCE_MS = 1_500;

export interface SyncStatus {
  enabled: boolean;
  /** The address as typed; empty for this page's own server. */
  server: string;
  /** What the screen calls the server; null while sync is off. */
  label: string | null;
  syncing: boolean;
  /** When the last exchange worked (ms since the epoch); null when none has since the page opened. */
  lastSyncAt: number | null;
  /** Why the last exchange failed; null once one has worked. */
  failure: SyncFailure | null;
  /** Tasks changed in two places while apart, waiting for a pick. */
  conflicts: Conflict[];
  /** Whether this page's own server syncs: null until `checkOwn` has asked. */
  ownAvailable: boolean | null;
}

export interface EngineDeps {
  storage: StorageLike;
  /** The page's origin: the server sync uses when no address is given. */
  origin: string;
  /** Hands a sync's changes to the page's own state (the store's `sync` action). */
  apply(changes: Change[]): void;
  fetch: FetchLike;
  now?: () => number;
}

export class SyncEngine {
  private status: SyncStatus;
  private readonly listeners = new Set<() => void>();
  private interval: ReturnType<typeof setInterval> | null = null;
  private debounce: ReturnType<typeof setTimeout> | null = null;
  private running: Promise<SyncFailure | null> | null = null;
  private again = false;
  private started = false;

  constructor(private readonly deps: EngineDeps) {
    this.status = this.read({ syncing: false, lastSyncAt: null, failure: null, ownAvailable: null });
  }

  // -- what the screen reads ------------------------------------------------

  getStatus = (): SyncStatus => this.status;

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  private set(patch: Partial<SyncStatus>): void {
    this.status = { ...this.status, ...patch };
    for (const l of this.listeners) l();
  }

  private read(rest: Pick<SyncStatus, 'syncing' | 'lastSyncAt' | 'failure' | 'ownAvailable'>): SyncStatus {
    const settings = loadSettings(this.deps.storage);
    const stored = storedReplica(this.deps.storage);
    return {
      ...rest,
      enabled: settings.enabled,
      server: settings.server,
      label: settings.enabled ? (this.server(settings.server)?.label ?? settings.server) : null,
      conflicts: stored ? conflicts(track(stored, this.tasks())) : [],
    };
  }

  private server(address: string): Server | null {
    return parseServer(address, this.deps.origin);
  }

  private tasks(): Task[] {
    return load(this.deps.storage).tasks;
  }

  // -- when -----------------------------------------------------------------

  /** Begins the schedule (if sync is on) with an exchange straight away. */
  start(): void {
    if (this.started) return;
    this.started = true;
    this.schedule();
    if (this.status.enabled) void this.syncNow();
  }

  stop(): void {
    this.started = false;
    this.schedule();
    if (this.debounce !== null) clearTimeout(this.debounce);
    this.debounce = null;
  }

  private schedule(): void {
    const want = this.started && this.status.enabled;
    if (want && this.interval === null) {
      this.interval = setInterval(() => void this.syncNow(), INTERVAL_MS);
    } else if (!want && this.interval !== null) {
      clearInterval(this.interval);
      this.interval = null;
    }
  }

  /**
   * The task list was saved. Counts what changed at once — so a waiting
   * conflict shows the task as it now reads — and sends it shortly.
   */
  changed(): void {
    const stored = storedReplica(this.deps.storage);
    if (!stored || (!this.status.enabled && this.status.conflicts.length === 0)) return;
    const mine = track(stored, this.tasks());
    if (mine === stored) return;
    saveReplica(this.deps.storage, mine);
    this.set({ conflicts: conflicts(mine) });
    if (!this.status.enabled || !this.started) return;
    if (this.debounce !== null) clearTimeout(this.debounce);
    this.debounce = setTimeout(() => {
      this.debounce = null;
      void this.syncNow();
    }, DEBOUNCE_MS);
  }

  /** The device is back online, or the app is on screen again. */
  wake(): void {
    if (this.started && this.status.enabled) void this.syncNow();
  }

  /** Another tab of this browser changed the settings or the replica. */
  reload(): void {
    this.set(this.read(this.status));
    this.schedule();
  }

  // -- the exchange ---------------------------------------------------------

  /** One exchange now. Resolves to why it failed, or null. Calls made meanwhile share one more run after it. */
  syncNow(): Promise<SyncFailure | null> {
    if (!this.status.enabled) return Promise.resolve(null);
    if (this.running) {
      this.again = true;
      return this.running;
    }
    const server = this.server(this.status.server);
    if (!server) {
      this.set({ failure: 'unreachable' });
      return Promise.resolve('unreachable');
    }
    this.set({ syncing: true });
    this.running = this.exchangeWith(server).then((failure) => {
      this.running = null;
      this.set({ syncing: false, failure, ...(failure === null ? { lastSyncAt: (this.deps.now ?? Date.now)() } : {}) });
      if (this.again) {
        this.again = false;
        if (this.status.enabled) void this.syncNow();
      }
      return failure;
    });
    return this.running;
  }

  private async exchangeWith(server: Server): Promise<SyncFailure | null> {
    // Counted and saved before it is sent: a version number the server has
    // seen must never be given to a different change later.
    const mine = track(loadReplica(this.deps.storage), this.tasks());
    saveReplica(this.deps.storage, mine);
    const out = await exchange(server, mine, this.deps.fetch, this.deps.origin);
    if (!out.ok) return out.failure;
    this.fold(out.replica);
    return null;
  }

  /** Folds the server's answer in; the list may have changed while the request was out. */
  private fold(remote: Replica): void {
    const tasks = this.tasks();
    this.commit(tasks, merge(track(loadReplica(this.deps.storage), tasks), remote));
  }

  private commit(tasks: Task[], out: { replica: Replica; changes: Change[] }): void {
    if (out.changes.length > 0) save(this.deps.storage, { tasks: applyChanges(tasks, out.changes) });
    saveReplica(this.deps.storage, out.replica);
    if (out.changes.length > 0) this.deps.apply(out.changes);
    this.set({ conflicts: conflicts(out.replica) });
  }

  // -- what the person decides ----------------------------------------------

  /**
   * Turns sync on with the server at `address` (empty: this page's own) — if
   * one exchange with it works. Otherwise nothing changes and the reason is
   * returned.
   */
  async enable(address: string): Promise<SyncFailure | null> {
    const server = this.server(address);
    if (!server) return 'unreachable';
    this.set({ syncing: true });
    const failure = await this.exchangeWith(server);
    if (failure !== null) {
      this.set({ syncing: false });
      return failure;
    }
    saveSettings(this.deps.storage, { enabled: true, server: address.trim() });
    this.set({ ...this.read(this.status), syncing: false, failure: null, lastSyncAt: (this.deps.now ?? Date.now)() });
    this.schedule();
    return null;
  }

  /** Turns sync off. Everything stays where it is, here and on the server. */
  disable(): void {
    saveSettings(this.deps.storage, { enabled: false, server: this.status.server });
    this.set({ ...this.read(this.status), failure: null });
    this.schedule();
  }

  /** Settles a conflict by keeping `version` (null: the deletion), and sends the pick. */
  keep(id: string, version: Task | null): void {
    const tasks = this.tasks();
    this.commit(tasks, resolve(track(loadReplica(this.deps.storage), tasks), id, version));
    this.wake();
  }

  /** Asks whether this page's own server syncs, for the one-tap offer. */
  async checkOwn(): Promise<void> {
    const own = this.server('');
    const ownAvailable = own ? await probe(own, this.deps.fetch) : false;
    this.set({ ownAvailable });
  }
}
