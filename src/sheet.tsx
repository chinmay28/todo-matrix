import type { ReactNode } from 'react';

/**
 * A bottom sheet: a plain fixed overlay — no portal or focus-trap library;
 * the backdrop click and Close buttons are enough at this size.
 */
export function Sheet({ onClose, label, children }: {
  onClose: () => void;
  label: string;
  children: ReactNode;
}) {
  return (
    <div className="sheet">
      <button
        type="button"
        className="sheet__backdrop"
        aria-label="Close"
        onClick={onClose}
      />
      <div className="sheet__panel" role="dialog" aria-modal="true" aria-label={label}>
        {children}
      </div>
    </div>
  );
}
