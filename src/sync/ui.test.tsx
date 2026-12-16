import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { Conflict } from '../../scripts/sync-core.mjs';
import { task } from './cases.js';
import type { SyncStatus } from './engine.js';
import { ConflictSheet, SyncNotice, SyncSection } from './ui.js';

const mine = task('x', { title: 'Pay rent today' });
const theirs = task('x', { title: 'Pay rent Friday', quadrant: 'schedule', completedAt: '2026-12-02T10:00:00.000Z' });
const edited: Conflict = { id: 'x', title: 'Pay rent today', versions: [mine, theirs] };
const deletedThere: Conflict = { id: 'y', title: 'Call the bank', versions: [task('y', { title: 'Call the bank' }), null] };
const deletedHere: Conflict = { id: 'z', title: 'Water plants', versions: [null, task('z', { title: 'Water plants' })] };

describe('SyncNotice', () => {
  it('shows nothing while nothing waits', () => {
    const { container } = render(<SyncNotice conflicts={[]} onOpen={() => {}} />);
    expect(container).toBeEmptyDOMElement();
  });

  it('says how many tasks wait, and opens the question', async () => {
    const onOpen = vi.fn();
    const { rerender } = render(<SyncNotice conflicts={[edited]} onOpen={onOpen} />);
    const one = screen.getByRole('button', { name: /^A task was changed on this device and on another while they were apart\. Choose which to keep/ });
    await userEvent.click(one);
    expect(onOpen).toHaveBeenCalledTimes(1);
    rerender(<SyncNotice conflicts={[edited, deletedThere]} onOpen={onOpen} />);
    expect(screen.getByRole('button')).toHaveTextContent(/^2 tasks were changed/);
  });
});

describe('ConflictSheet', () => {
  it('shows the versions side by side: title, quadrant, done — or deleted', () => {
    render(<ConflictSheet conflicts={[edited, deletedThere, deletedHere]} onKeep={() => {}} onClose={() => {}} />);
    const dialog = screen.getByRole('dialog', { name: 'Which one is right?' });

    const first = within(dialog).getByRole('region', { name: 'Pay rent today' });
    expect(first).toHaveTextContent('Changed on this device, and changed on another before the two were next in touch. Nothing has been overwritten.');
    expect(first).toHaveTextContent('On this devicePay rent todayDo · not done');
    expect(first).toHaveTextContent('On anotherPay rent FridaySchedule · done');

    const second = within(dialog).getByRole('region', { name: 'Call the bank' });
    expect(second).toHaveTextContent('Changed on this device, and deleted on another');
    expect(second).toHaveTextContent('On anotherDeleted');
    expect(within(second).getByRole('button', { name: /^Keep it deleted/ })).toBeInTheDocument();

    const third = within(dialog).getByRole('region', { name: 'Water plants' });
    expect(third).toHaveTextContent('Deleted on this device, and changed on another');
    expect(third).toHaveTextContent('On this deviceDeleted');
  });

  it('keeps exactly the version whose button was pressed', async () => {
    const onKeep = vi.fn();
    render(<ConflictSheet conflicts={[edited, deletedThere]} onKeep={onKeep} onClose={() => {}} />);
    await userEvent.click(screen.getByRole('button', { name: 'Keep this one: On another, Pay rent Friday' }));
    expect(onKeep).toHaveBeenLastCalledWith('x', theirs);
    await userEvent.click(screen.getByRole('button', { name: 'Keep this one: On this device, Pay rent today' }));
    expect(onKeep).toHaveBeenLastCalledWith('x', mine);
    await userEvent.click(screen.getByRole('button', { name: 'Keep it deleted: On another, Deleted' }));
    expect(onKeep).toHaveBeenLastCalledWith('y', null);
  });

  it('can be left for later, and says so when nothing is left', async () => {
    const onClose = vi.fn();
    const { rerender } = render(<ConflictSheet conflicts={[edited]} onKeep={() => {}} onClose={onClose} />);
    await userEvent.click(screen.getByRole('button', { name: 'Later' }));
    expect(onClose).toHaveBeenCalledTimes(1);
    rerender(<ConflictSheet conflicts={[]} onKeep={() => {}} onClose={onClose} />);
    expect(screen.getByRole('status')).toHaveTextContent('Nothing is waiting to be chosen.');
    expect(screen.getByRole('button', { name: 'Done' })).toBeInTheDocument();
  });
});

const off: SyncStatus = {
  enabled: false,
  server: '',
  label: null,
  syncing: false,
  lastSyncAt: null,
  failure: null,
  conflicts: [],
  ownAvailable: null,
};

function section(status: SyncStatus, handlers: Partial<Parameters<typeof SyncSection>[0]> = {}) {
  return (
    <SyncSection
      status={status}
      now={1_000_000}
      onCheckOwn={() => {}}
      onEnable={async () => null}
      onDisable={() => {}}
      onSyncNow={() => {}}
      onConflicts={() => {}}
      {...handlers}
    />
  );
}

describe('SyncSection', () => {
  it('off: asks whether this server syncs, and offers one tap only when it does', async () => {
    const onCheckOwn = vi.fn();
    const onEnable = vi.fn(async () => null);
    const { rerender } = render(section(off, { onCheckOwn, onEnable }));
    expect(onCheckOwn).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole('button', { name: 'Sync with this server' })).not.toBeInTheDocument();
    expect(screen.getByText(/Each keeps working by itself when it cannot reach the server/)).toBeInTheDocument();
    rerender(section({ ...off, ownAvailable: false }, { onCheckOwn, onEnable }));
    expect(screen.queryByRole('button', { name: 'Sync with this server' })).not.toBeInTheDocument();
    rerender(section({ ...off, ownAvailable: true }, { onCheckOwn, onEnable }));
    await userEvent.click(screen.getByRole('button', { name: 'Sync with this server' }));
    expect(onEnable).toHaveBeenCalledWith('');
    expect(onCheckOwn).toHaveBeenCalledTimes(1);
  });

  it('off: takes another server\'s address, and says why it would not sync', async () => {
    const onEnable = vi.fn(async () => 'unreachable' as const);
    render(section({ ...off, ownAvailable: false }, { onEnable }));
    const submit = screen.getByRole('button', { name: 'Sync with it' });
    expect(submit).toBeDisabled();
    await userEvent.type(screen.getByRole('textbox', { name: 'Sync server address' }), 'pi.local{Enter}');
    expect(onEnable).toHaveBeenCalledWith('pi.local');
    expect(await screen.findByRole('alert')).toHaveTextContent('pi.local cannot be reached.');
  });

  it('on: says how it is going, and offers to sync now or turn it off', async () => {
    const onSyncNow = vi.fn();
    const onDisable = vi.fn();
    const on: SyncStatus = { ...off, enabled: true, label: 'pi.local:8688', lastSyncAt: 1_000_000 - 5 * 60_000 };
    const { rerender } = render(section(on, { onSyncNow, onDisable }));
    expect(screen.getByRole('status')).toHaveTextContent('Synced 5 min ago. Each device keeps working by itself when it cannot reach pi.local:8688');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Sync now' }));
    await userEvent.click(screen.getByRole('button', { name: 'Turn off sync' }));
    expect(onSyncNow).toHaveBeenCalledTimes(1);
    expect(onDisable).toHaveBeenCalledTimes(1);

    rerender(section({ ...on, failure: 'unreachable' }));
    expect(screen.getByRole('alert')).toHaveTextContent(
      'pi.local:8688 cannot be reached. Your changes are kept on this device and sync when it works again.',
    );
    rerender(section({ ...on, syncing: true }));
    expect(screen.getByRole('status')).toHaveTextContent('Syncing…');
    expect(screen.getByRole('button', { name: 'Sync now' })).toBeDisabled();
  });

  it('leads to the waiting conflicts, on or off', async () => {
    const onConflicts = vi.fn();
    const { rerender } = render(section({ ...off, enabled: true, label: 'x', conflicts: [edited, deletedThere] }, { onConflicts }));
    await userEvent.click(screen.getByRole('button', { name: 'Choose which to keep (2)' }));
    rerender(section({ ...off, conflicts: [edited] }, { onConflicts }));
    await userEvent.click(screen.getByRole('button', { name: 'Choose which to keep (1)' }));
    expect(onConflicts).toHaveBeenCalledTimes(2);
  });
});
