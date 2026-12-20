export {};

export type UpdateCheck =
  | { status: 'current'; currentVersion: string }
  | {
      status: 'available';
      currentVersion: string;
      version: string;
      releaseDate: string | null;
      notes: string;
      sizeBytes: number | null;
    }
  | { status: 'unavailable' | 'error'; message: string };

export type UpdateStep = { status: 'downloaded' | 'installing' } | { status: 'unavailable' | 'error'; message: string };

declare global {
  interface Window {
    richplanner: {
      getBackendInfo(): Promise<{ baseUrl: string; token: string }>;
      /** Opens a native file dialog; resolves to the chosen path, or null when cancelled. */
      pickFile(kind: 'report' | 'image' | 'csv' | 'expenses' | 'backup'): Promise<string | null>;
      /** Opens a native save dialog for a backup file; resolves to the chosen path, or null when cancelled. */
      saveBackupPath(): Promise<string | null>;
      /** Restarts the backend (which applies a staged restore) and reloads the window. */
      restartBackend(): Promise<boolean>;
      /** Version of the installed program. */
      getAppVersion(): Promise<string>;
      /** Looks for a newer release. The only moment the program goes online, and only to GitHub. */
      checkForUpdate(): Promise<UpdateCheck>;
      /** Downloads the release found by checkForUpdate. */
      downloadUpdate(): Promise<UpdateStep>;
      /** Saves a safety copy of the data, then closes the program and installs the downloaded update. */
      installUpdate(): Promise<UpdateStep>;
      /** Download progress in percent. Returns a function that stops listening. */
      onUpdateProgress(listener: (percent: number) => void): () => void;
    };
  }
}
