import { useEffect, useMemo, useSyncExternalStore, type Dispatch } from 'react';
import { parse, STORAGE_KEY, type Action, type State } from '../store.js';
import { SyncEngine, type SyncStatus } from './engine.js';
import { REPLICA_KEY, SETTINGS_KEY } from './storage.js';

/**
 * The page's SyncEngine: started with the app, told of every save, woken
 * when the device comes back online or the app back on screen, and kept in
 * step with the other tabs of this browser (which share one task list and
 * one replica). Call it after the effect that saves `state`, so the engine
 * reads the list as just saved.
 */
export function useSync(state: State, dispatch: Dispatch<Action>): { engine: SyncEngine; status: SyncStatus } {
  const engine = useMemo(
    () =>
      new SyncEngine({
        storage: window.localStorage,
        origin: window.location.origin,
        apply: (changes) => dispatch({ type: 'sync', changes }),
        fetch: (input, init) => window.fetch(input, init),
      }),
    [dispatch],
  );

  useEffect(() => {
    engine.start();
    const wake = () => engine.wake();
    const shown = () => {
      if (document.visibilityState === 'visible') engine.wake();
    };
    const stored = (e: StorageEvent) => {
      if (e.storageArea !== window.localStorage) return;
      // Another tab saved the list: this one shows it, rather than writing
      // its own older copy back over it at the next change.
      if (e.key === STORAGE_KEY) dispatch({ type: 'replace', tasks: parse(e.newValue).tasks });
      if (e.key === REPLICA_KEY || e.key === SETTINGS_KEY) engine.reload();
    };
    window.addEventListener('online', wake);
    document.addEventListener('visibilitychange', shown);
    window.addEventListener('storage', stored);
    return () => {
      engine.stop();
      window.removeEventListener('online', wake);
      document.removeEventListener('visibilitychange', shown);
      window.removeEventListener('storage', stored);
    };
  }, [engine, dispatch]);

  useEffect(() => {
    engine.changed();
  }, [engine, state]);

  return { engine, status: useSyncExternalStore(engine.subscribe, engine.getStatus) };
}
