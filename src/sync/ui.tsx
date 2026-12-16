import { useEffect, useState, type FormEvent } from 'react';
import type { Conflict } from '../../scripts/sync-core.mjs';
import { Sheet } from '../sheet.js';
import type { Task } from '../types.js';
import type { SyncStatus } from './engine.js';
import {
  conflictWhat,
  failureText,
  failureWhy,
  keepLabel,
  noticeText,
  offerText,
  statusText,
  versionDetail,
  versionLabel,
  versionTitle,
  type SyncFailure,
} from './words.js';

const DEVICE = 'device';

/**
 * Sits above the matrix while a conflict is waiting, because the question is
 * asked of whoever opens To Do Matrix next, on whichever device — not of
 * whoever happens to look in the menu. Shows nothing otherwise.
 */
export function SyncNotice({ conflicts, onOpen }: { conflicts: readonly Conflict[]; onOpen: () => void }) {
  if (conflicts.length === 0) return null;
  return (
    <button type="button" className="syncnotice" onClick={onOpen}>
      {noticeText(conflicts.length, DEVICE)}
    </button>
  );
}

/**
 * The question a conflict asks: this task was changed in two places while
 * they were apart — which one is right? Each version is shown as it reads,
 * with its own button; nothing is chosen for the person.
 */
export function ConflictSheet({
  conflicts,
  onKeep,
  onClose,
}: {
  conflicts: readonly Conflict[];
  onKeep: (id: string, version: Task | null) => void;
  onClose: () => void;
}) {
  return (
    <Sheet onClose={onClose} label="Which one is right?">
      <div className="conflicts">
        <p className="tasksheet__label">Which one is right?</p>
        {conflicts.length === 0 && (
          <p className="menusheet__note" role="status">
            Nothing is waiting to be chosen.
          </p>
        )}
        {conflicts.map((c) => (
          <section key={c.id} className="conflict" aria-label={c.title}>
            <p className="menusheet__note">{conflictWhat(c.versions, DEVICE)}</p>
            <div className="conflict__versions">
              {c.versions.map((v, i) => (
                <div key={i} className={`conflict__version${v === null ? ' conflict__version--deleted' : ''}`}>
                  <span className="conflict__where">{versionLabel(i, DEVICE)}</span>
                  <span className="conflict__title">{versionTitle(v)}</span>
                  <span className={`conflict__detail${v ? ` q-${v.quadrant}` : ''}`}>{versionDetail(v)}</span>
                  <button
                    type="button"
                    className="btn"
                    aria-label={`${keepLabel(v)}: ${versionLabel(i, DEVICE)}, ${versionTitle(v)}`}
                    onClick={() => onKeep(c.id, v)}
                  >
                    {keepLabel(v)}
                  </button>
                </div>
              ))}
            </div>
          </section>
        ))}
        <div className="sheet__actions">
          <button type="button" className="btn btn--primary" onClick={onClose}>
            {conflicts.length === 0 ? 'Done' : 'Later'}
          </button>
        </div>
      </div>
    </Sheet>
  );
}

/**
 * The menu's Sync section: where this device is pointed at a server, and
 * where it says how that is going. Off until turned on here.
 */
export function SyncSection({
  status,
  now,
  onCheckOwn,
  onEnable,
  onDisable,
  onSyncNow,
  onConflicts,
}: {
  status: SyncStatus;
  now: number;
  onCheckOwn: () => void;
  onEnable: (address: string) => Promise<SyncFailure | null>;
  onDisable: () => void;
  onSyncNow: () => void;
  onConflicts: () => void;
}) {
  const [address, setAddress] = useState(status.server);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!status.enabled) onCheckOwn();
    // Asked once each time the section is shown with sync off; onCheckOwn is
    // a new function on every render and must not ask again.
  }, [status.enabled]); // eslint-disable-line react-hooks/exhaustive-deps

  const enable = async (to: string) => {
    setBusy(true);
    setError(null);
    const failure = await onEnable(to);
    setBusy(false);
    if (failure) setError(failureWhy(failure, to.trim() || 'This server'));
  };

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (address.trim()) void enable(address);
  };

  return (
    <>
      <p className="tasksheet__label">Sync</p>
      {status.enabled ? (
        <>
          <p className="menusheet__note" role="status">
            {statusText(status.lastSyncAt === null ? null : Math.max(0, now - status.lastSyncAt), status.syncing)}{' '}
            Each device keeps working by itself when it cannot reach {status.label}, and catches up when it can.
          </p>
          {status.failure && !status.syncing && (
            <p className="menusheet__message syncwarn" role="alert">
              {failureText(status.failure, status.label ?? '', DEVICE)}
            </p>
          )}
          <div className="menusheet__row">
            <button type="button" className="btn" onClick={onSyncNow} disabled={status.syncing}>
              Sync now
            </button>
            <button type="button" className="btn" onClick={onDisable}>
              Turn off sync
            </button>
            {status.conflicts.length > 0 && (
              <button type="button" className="btn" onClick={onConflicts}>
                Choose which to keep ({status.conflicts.length})
              </button>
            )}
          </div>
        </>
      ) : (
        <>
          <p className="menusheet__note">{offerText(DEVICE)}</p>
          {status.ownAvailable && (
            <div className="menusheet__row">
              <button type="button" className="btn" onClick={() => void enable('')} disabled={busy}>
                {busy ? 'Syncing…' : 'Sync with this server'}
              </button>
            </div>
          )}
          <form className="syncform" onSubmit={submit}>
            <input
              className="addsheet__input"
              value={address}
              onChange={(e) => setAddress(e.target.value)}
              placeholder={status.ownAvailable ? 'Or another server: pi.local:8688' : 'Server address: pi.local:8688'}
              aria-label="Sync server address"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              inputMode="url"
              enterKeyHint="go"
            />
            <button type="submit" className="btn" disabled={busy || !address.trim()}>
              Sync with it
            </button>
          </form>
          {error && (
            <p className="menusheet__message syncwarn" role="alert">
              {error}
            </p>
          )}
          {status.conflicts.length > 0 && (
            <div className="menusheet__row">
              <button type="button" className="btn" onClick={onConflicts}>
                Choose which to keep ({status.conflicts.length})
              </button>
            </div>
          )}
        </>
      )}
    </>
  );
}
