import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { applyChanges, emptyReplica, merge, track, type Replica, type Task } from '../scripts/sync-core.mjs';
import { App } from './app.js';
import { STORAGE_KEY } from './store.js';
import { FakeServer } from './sync/fakes.js';
import { REPLICA_KEY, SETTINGS_KEY } from './sync/storage.js';

// The whole of sync as a person meets it in the web app, against a server
// that answers as scripts/serve.mjs does (the same merge) on this page's own
// origin. The other device is driven directly through the same merge.

let server: FakeServer;

class OtherDevice {
  replica: Replica = emptyReplica('other');
  tasks: Task[] = [];

  sync() {
    const mine = track(this.replica, this.tasks);
    server.replica = merge(server.replica, mine).replica;
    const out = merge(mine, server.replica);
    this.replica = out.replica;
    this.tasks = applyChanges(this.tasks, out.changes);
  }
}

function matrixCard(name: string) {
  return screen.getByRole('button', { name: new RegExp(`^${name}:`) });
}

async function turnOn(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('button', { name: 'Backup and more' }));
  await user.click(await screen.findByRole('button', { name: 'Sync with this server' }));
  await screen.findByRole('button', { name: 'Turn off sync' });
  await user.click(screen.getByRole('button', { name: 'Done' }));
}

async function syncNow(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('button', { name: 'Backup and more' }));
  await user.click(screen.getByRole('button', { name: 'Sync now' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Sync now' })).toBeEnabled());
  await user.click(screen.getByRole('button', { name: 'Done' }));
}

beforeEach(() => {
  window.localStorage.clear();
  server = new FakeServer(window.location.origin);
  vi.stubGlobal('fetch', vi.fn(server.fetch));
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('App: sync', () => {
  it('is off until turned on: nothing is sent and nothing but the tasks is stored', async () => {
    const user = userEvent.setup();
    render(<App />);
    await user.click(matrixCard('Do'));
    await user.type(screen.getByRole('textbox', { name: 'New task in Do' }), 'Pay rent{Enter}');
    expect(server.exchanges).toBe(0);
    expect(Object.keys(window.localStorage)).toEqual([STORAGE_KEY]);
    await user.click(screen.getByRole('button', { name: 'Back to matrix' }));
    await user.click(screen.getByRole('button', { name: 'Backup and more' }));
    expect(screen.getByRole('dialog')).toHaveTextContent('Your tasks are kept only on this device.');
    // Asking whether the server syncs sends no tasks.
    await screen.findByRole('button', { name: 'Sync with this server' });
    expect(server.exchanges).toBe(0);
  });

  it('where the server does not sync, the one-tap offer is not made', async () => {
    server.down = true;
    const user = userEvent.setup();
    render(<App />);
    await user.click(screen.getByRole('button', { name: 'Backup and more' }));
    await waitFor(() => expect(fetch).toHaveBeenCalled());
    expect(screen.queryByRole('button', { name: 'Sync with this server' })).not.toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: 'Sync server address' })).toBeInTheDocument();
  });

  it('one tap turns it on, as a merge with what the server holds', async () => {
    const other = new OtherDevice();
    other.tasks = [{ id: 'o1', title: 'From the other device', quadrant: 'schedule', createdAt: '2026-12-01T09:00:00.000Z', completedAt: null }];
    other.sync();

    const user = userEvent.setup();
    render(<App />);
    await user.click(matrixCard('Do'));
    await user.type(screen.getByRole('textbox', { name: 'New task in Do' }), 'Mine{Enter}');
    await user.click(screen.getByRole('button', { name: 'Back to matrix' }));
    await turnOn(user);

    expect(matrixCard('Do')).toHaveTextContent('Mine');
    expect(matrixCard('Schedule')).toHaveTextContent('From the other device');
    expect(JSON.parse(window.localStorage.getItem(SETTINGS_KEY)!)).toEqual({ enabled: true, server: '' });
    expect(JSON.parse(window.localStorage.getItem(REPLICA_KEY)!).instance).toMatch(/^web-/);
    // The task list is stored exactly as an older build reads it.
    expect(Object.keys(JSON.parse(window.localStorage.getItem(STORAGE_KEY)!))).toEqual(['tasks']);
    other.sync();
    expect(other.tasks.map((t) => t.title).sort()).toEqual(['From the other device', 'Mine']);

    await user.click(screen.getByRole('button', { name: 'Backup and more' }));
    expect(screen.getByRole('dialog')).toHaveTextContent(`Your tasks are kept on this device and synced with ${window.location.host}.`);
  });

  it('a task changed here and on another device is asked about on the matrix, and the pick is kept', async () => {
    const other = new OtherDevice();
    const user = userEvent.setup();
    render(<App />);
    await user.click(matrixCard('Do'));
    await user.type(screen.getByRole('textbox', { name: 'New task in Do' }), 'Pay rent{Enter}');
    await user.click(screen.getByRole('button', { name: 'Back to matrix' }));
    await turnOn(user);
    other.sync();
    expect(other.tasks.map((t) => t.title)).toEqual(['Pay rent']);

    // Apart: the server cannot be reached from here while both change it.
    server.down = true;
    await user.click(matrixCard('Do'));
    await user.click(screen.getByRole('button', { name: 'Edit Pay rent' }));
    const title = within(screen.getByRole('dialog')).getByRole('textbox', { name: 'Task title' });
    await user.clear(title);
    await user.type(title, 'Pay rent today{Enter}');
    await user.click(screen.getByRole('button', { name: 'Back to matrix' }));
    server.down = false;
    other.tasks = other.tasks.map((t) => ({ ...t, title: 'Pay rent Friday', quadrant: 'schedule' as const }));
    other.sync();
    expect(screen.queryByText(/Choose which to keep/)).not.toBeInTheDocument();

    await syncNow(user);
    // Nothing was overwritten; the matrix says a choice is waiting.
    expect(matrixCard('Do')).toHaveTextContent('Pay rent today');
    await user.click(await screen.findByRole('button', { name: /^A task was changed on this device and on another/ }));
    const sheet = screen.getByRole('dialog', { name: 'Which one is right?' });
    expect(sheet).toHaveTextContent('Pay rent todayDo · not done');
    expect(sheet).toHaveTextContent('Pay rent FridaySchedule · not done');

    await user.click(within(sheet).getByRole('button', { name: 'Keep this one: On another, Pay rent Friday' }));
    expect(within(screen.getByRole('dialog')).getByRole('status')).toHaveTextContent('Nothing is waiting to be chosen.');
    await user.click(screen.getByRole('button', { name: 'Done' }));
    expect(screen.queryByText(/Choose which to keep/)).not.toBeInTheDocument();
    expect(matrixCard('Schedule')).toHaveTextContent('Pay rent Friday');
    expect(matrixCard('Do')).toHaveTextContent('Nothing here');

    // The pick went out by itself and settles the question on the other device.
    await waitFor(() => expect(server.replica.records[0]?.versions).toHaveLength(1));
    other.sync();
    expect(other.tasks.map((t) => t.title)).toEqual(['Pay rent Friday']);
    expect(other.replica.records[0]?.versions).toHaveLength(1);
  });

  it('shows what another tab of this browser just saved', async () => {
    render(<App />);
    const tasks = [{ id: 't', title: 'From the other tab', quadrant: 'later', createdAt: '2026-12-01T09:00:00.000Z', completedAt: null }];
    const value = JSON.stringify({ tasks });
    window.localStorage.setItem(STORAGE_KEY, value);
    act(() => {
      window.dispatchEvent(new StorageEvent('storage', { key: STORAGE_KEY, newValue: value, storageArea: window.localStorage }));
    });
    expect(matrixCard('Later')).toHaveTextContent('From the other tab');
  });
});
