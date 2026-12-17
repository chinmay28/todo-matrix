import type { QuadrantId } from './types.js';

/**
 * The Android app, when the page is running inside it.
 *
 * The app's bridge script (apps/android/app/src/main/assets/
 * todomatrix-bridge.js) defines `window.todomatrixApp` before any of the
 * page's own scripts run; in a browser it is simply absent. Everything the
 * page does with it is feature-detected through here, so a plain browser
 * behaves exactly as it did before the app existed.
 */
export interface NativeApp {
  platform: 'android';
  /** The APK's version name. */
  version: string;
  /** Open the app's native About screen. */
  about(): void;
  /** The open-task count of each quadrant, for the home-screen widget. */
  counts(counts: Record<QuadrantId, number>): void;
  /**
   * Open the app's own Settings (where the tasks are, the switch between
   * this phone and a server, the servers). Absent in app versions from
   * before it; see appSettings().
   */
  settings?(): void;
  /**
   * Tell the app this page offers App settings in its menu, so it draws no
   * Settings button of its own over the page. Sent with settings().
   */
  settingsShown?(): void;
}

export function nativeApp(): NativeApp | null {
  const app = (window as Window & { todomatrixApp?: Partial<NativeApp> }).todomatrixApp;
  if (!app || app.platform !== 'android') return null;
  if (typeof app.about !== 'function' || typeof app.counts !== 'function') return null;
  return app as NativeApp;
}

/**
 * The app's Settings, when the page is inside an app that has them: the
 * menu's "App settings" entry, and the page's word to the app that the
 * entry is there (`settingsShown`, which stops the app drawing its own
 * button over the page). Null in a browser and in older apps.
 */
export function appSettings(): { open(): void; announce(): void } | null {
  const app = nativeApp();
  if (!app || typeof app.settings !== 'function' || typeof app.settingsShown !== 'function') return null;
  return { open: () => app.settings!(), announce: () => app.settingsShown!() };
}
