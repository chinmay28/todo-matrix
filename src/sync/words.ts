import type { Task } from '../types.js';
import { quadrantMeta } from '../types.js';

/**
 * What syncing says on screen. Kept apart from the components so the
 * Android app's phone mode can say exactly the same (core/SyncWords.kt): the
 * cases under "words" in apps/android/core/src/test/resources/sync-cases.json
 * are run by both test suites. `device` is what this instance calls itself —
 * "device" in a browser, "phone" in the Android app.
 */

/** Why an exchange did not happen. */
export type SyncFailure = 'unreachable' | 'unsupported' | 'format' | 'refused' | 'failed';

/** The notice on the matrix while a conflict waits. */
export function noticeText(count: number, device: string): string {
  return count === 1
    ? `A task was changed on this ${device} and on another while they were apart. Choose which to keep ›`
    : `${count} tasks were changed on this ${device} and on another while they were apart. Choose which to keep ›`;
}

/** What happened to one task, over its versions (`null`: deleted; the first is this instance's). */
export function conflictWhat(versions: ReadonlyArray<Task | null>, device: string): string {
  const here = versions[0] === null ? 'Deleted' : 'Changed';
  const there = versions.slice(1).every((v) => v === null) ? 'deleted' : 'changed';
  return `${here} on this ${device}, and ${there} on another before the two were next in touch. Nothing has been overwritten.`;
}

/** Above each version: whose it is. */
export function versionLabel(index: number, device: string): string {
  return index === 0 ? `On this ${device}` : 'On another';
}

/** A version's first line: its title, or that it is a deletion. */
export function versionTitle(task: Task | null): string {
  return task === null ? 'Deleted' : task.title;
}

/** A version's second line: "Schedule · not done". Nothing for a deletion. */
export function versionDetail(task: Task | null): string {
  if (task === null) return '';
  return `${quadrantMeta(task.quadrant).name} · ${task.completedAt === null ? 'not done' : 'done'}`;
}

/** The button under a version. */
export function keepLabel(task: Task | null): string {
  return task === null ? 'Keep it deleted' : 'Keep this one';
}

/** The backup note's first sentence: where the tasks are. */
export function whereText(server: string | null, device: string): string {
  return server === null
    ? `Your tasks are kept only on this ${device}.`
    : `Your tasks are kept on this ${device} and synced with ${server}.`;
}

/** What turning sync on will do, said before it is turned on. */
export function offerText(device: string): string {
  return (
    `Keep this ${device} and your others holding the same tasks, through a To Do Matrix server you host. ` +
    `Each keeps working by itself when it cannot reach the server, and catches up when it can.`
  );
}

/** How the last exchange went. `agoMs` is how long ago it worked; null when it has not yet. */
export function statusText(agoMs: number | null, syncing: boolean): string {
  if (syncing) return 'Syncing…';
  if (agoMs === null) return 'Not synced yet.';
  const minutes = Math.floor(agoMs / 60_000);
  if (minutes < 1) return 'Synced just now.';
  if (minutes < 60) return `Synced ${minutes} min ago.`;
  const hours = Math.floor(minutes / 60);
  if (hours < 48) return `Synced ${hours} h ago.`;
  return `Synced ${Math.floor(hours / 24)} days ago.`;
}

/** Why an exchange failed. */
export function failureWhy(failure: SyncFailure, server: string): string {
  switch (failure) {
    case 'unreachable':
      return `${server} cannot be reached.`;
    case 'unsupported':
      return `${server} does not sync: it is not a To Do Matrix server, or is an older one.`;
    case 'format':
      return `${server} runs a different version of To Do Matrix and cannot sync with this one; update both.`;
    case 'refused':
      return `${server} does not take sync from this address (its TODOMATRIX_SYNC_ORIGINS decides).`;
    case 'failed':
      return `${server} could not sync just now.`;
  }
}

/** Why the last exchange failed, and that nothing is lost by it. */
export function failureText(failure: SyncFailure, server: string, device: string): string {
  return `${failureWhy(failure, server)} Your changes are kept on this ${device} and sync when it works again.`;
}
