// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { MemoryStorage } from './fakes.js';
import { replica, task, ver } from './cases.js';
import { loadReplica, loadSettings, REPLICA_KEY, saveReplica, saveSettings, SETTINGS_KEY, storedReplica, syncOff } from './storage.js';
import { STORAGE_KEY } from '../store.js';

describe('sync storage', () => {
  it('is off, with nothing stored, until turned on', () => {
    const storage = new MemoryStorage();
    expect(loadSettings(storage)).toEqual(syncOff);
    expect(storedReplica(storage)).toBeNull();
    expect(storage.values.size).toBe(0);
  });

  it('keeps its own keys, apart from the task list\'s', () => {
    expect(new Set([STORAGE_KEY, REPLICA_KEY, SETTINGS_KEY]).size).toBe(3);
    expect(STORAGE_KEY).toBe('todo-matrix/v1');
  });

  it('round-trips settings and the replica', () => {
    const storage = new MemoryStorage();
    saveSettings(storage, { enabled: true, server: 'pi.local' });
    expect(loadSettings(storage)).toEqual({ enabled: true, server: 'pi.local' });
    const r = replica('web-a', { x: [ver({ 'web-a': 2 }, task('x')), ver({ b: 1 }, null)] });
    saveReplica(storage, r);
    expect(storedReplica(storage)).toEqual(r);
    expect(loadReplica(storage)).toEqual(r);
  });

  it('reads damaged values as nothing, never throwing', () => {
    for (const bad of ['', 'not json', 'null', '[]', '{"enabled":"yes","server":7}', '{"format":9}']) {
      const storage = new MemoryStorage();
      storage.setItem(SETTINGS_KEY, bad);
      storage.setItem(REPLICA_KEY, bad);
      expect(loadSettings(storage), bad).toEqual(syncOff);
      expect(storedReplica(storage), bad).toBeNull();
    }
    const throwing = {
      getItem: () => {
        throw new Error('denied');
      },
      setItem: () => {
        throw new Error('full');
      },
    };
    expect(loadSettings(throwing)).toEqual(syncOff);
    expect(storedReplica(throwing)).toBeNull();
    expect(() => saveSettings(throwing, syncOff)).not.toThrow();
  });

  it('a device with no replica yet is a new instance each time until one is saved', () => {
    const storage = new MemoryStorage();
    const first = loadReplica(storage);
    expect(first.instance).toMatch(/^web-/);
    expect(first.records).toEqual([]);
    expect(loadReplica(storage).instance).not.toBe(first.instance);
    saveReplica(storage, first);
    expect(loadReplica(storage).instance).toBe(first.instance);
  });
});
