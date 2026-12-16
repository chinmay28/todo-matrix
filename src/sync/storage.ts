import { decode, emptyReplica, encode, newInstance, type Replica } from '../../scripts/sync-core.mjs';

/**
 * What syncing keeps in the browser, under keys of its own — beside, never
 * inside, the task list's `todo-matrix/v1`, so the tasks read exactly as
 * they always did (by this build with sync off, and by an older build).
 *
 *   todo-matrix/sync/v1            this instance's replica: its id, and each
 *                                  task's versions (scripts/sync-core.mjs)
 *   todo-matrix/sync-settings/v1   { "enabled": bool, "server": "…" }
 *
 * Loading is defensive, as the task list's is. A replica that does not read
 * is replaced by a new one with a new instance id: the tasks themselves are
 * untouched, and the next exchange is then a first one — a merge.
 */
export const REPLICA_KEY = 'todo-matrix/sync/v1';
export const SETTINGS_KEY = 'todo-matrix/sync-settings/v1';

export type StorageLike = Pick<Storage, 'getItem' | 'setItem'>;

export interface SyncSettings {
  /** Off until the person turns it on, on this device. */
  enabled: boolean;
  /** The server's address as typed; empty for the server this page came from. */
  server: string;
}

export const syncOff: SyncSettings = { enabled: false, server: '' };

function read(storage: StorageLike, key: string): unknown {
  try {
    const raw = storage.getItem(key);
    return raw === null ? undefined : JSON.parse(raw);
  } catch {
    return undefined;
  }
}

function write(storage: StorageLike, key: string, value: unknown): void {
  try {
    storage.setItem(key, JSON.stringify(value));
  } catch {
    // Quota exceeded or storage unavailable — nothing is lost but the
    // bookkeeping, which the next exchange rebuilds as a merge.
  }
}

export function loadSettings(storage: StorageLike): SyncSettings {
  const o = read(storage, SETTINGS_KEY);
  if (typeof o !== 'object' || o === null) return syncOff;
  const { enabled, server } = o as Record<string, unknown>;
  return { enabled: enabled === true, server: typeof server === 'string' ? server : '' };
}

export function saveSettings(storage: StorageLike, settings: SyncSettings): void {
  write(storage, SETTINGS_KEY, { enabled: settings.enabled, server: settings.server });
}

/** The stored replica, or null when there is none (yet) or it does not read. */
export function storedReplica(storage: StorageLike): Replica | null {
  const out = decode(read(storage, REPLICA_KEY));
  return out.ok ? out.replica : null;
}

/** The stored replica, or a new one for a new instance. */
export function loadReplica(storage: StorageLike): Replica {
  return storedReplica(storage) ?? emptyReplica(newInstance('web'));
}

export function saveReplica(storage: StorageLike, replica: Replica): void {
  write(storage, REPLICA_KEY, encode(replica));
}
