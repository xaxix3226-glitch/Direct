import type {
  AssetType,
  DirectorProject,
  LibraryAssetRecord,
  StoredProjectRecord,
} from '../types/project';
import { parseAssPlan } from '../utils/assParser';

const DB_NAME = 'director_app_storage';
const DB_VERSION = 2;
const PROJECTS_STORE = 'projects';
const LIBRARY_STORE = 'asset_library';

function openDatabase(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, DB_VERSION);

    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(PROJECTS_STORE)) {
        db.createObjectStore(PROJECTS_STORE, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(LIBRARY_STORE)) {
        db.createObjectStore(LIBRARY_STORE, { keyPath: 'id' });
      }
    };

    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Unable to open local storage.'));
  });
}

function toSummary(record: StoredProjectRecord): DirectorProject {
  return {
    id: record.id,
    title: record.title,
    createdAtMillis: record.createdAtMillis,
    videoFileName: record.videoFileName,
    videoMimeType: record.videoMimeType,
    videoSizeBytes: record.videoSizeBytes,
    videoDurationSeconds: record.videoDurationSeconds ?? 0,
    videoWidth: record.videoWidth ?? 0,
    videoHeight: record.videoHeight ?? 0,
    planFileName: record.planFileName,
    planSizeBytes: record.planSizeBytes,
    planEventCount: record.planEventCount,
    planAssets: record.planAssets ?? [],
    cropKeyframes: record.cropKeyframes ?? [],
    styleOverrides: record.styleOverrides ?? [],
    zoomEffects: record.zoomEffects ?? [],
    flashEffects: record.flashEffects ?? [],
    sfxEvents: record.sfxEvents ?? [],
    assetTrims: record.assetTrims ?? {},
    hasExportedVideo: Boolean(record.exportedVideoBlob),
    exportedFileName: record.exportedFileName,
    scheduledAtMillis: record.scheduledAtMillis ?? null,
    reviewState: record.reviewState ?? (record.exportedVideoBlob ? 'ready_to_review' : 'draft'),
  };
}

export async function probeVideoFile(
  fileOrBlob: Blob
): Promise<{ durationSeconds: number; width: number; height: number }> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(fileOrBlob);
    const video = document.createElement('video');
    video.preload = 'metadata';
    video.muted = true;

    const cleanup = () => {
      URL.revokeObjectURL(url);
      video.removeAttribute('src');
      video.load();
    };

    video.onloadedmetadata = () => {
      const result = {
        durationSeconds: Number.isFinite(video.duration) ? video.duration : 0,
        width: video.videoWidth || 0,
        height: video.videoHeight || 0,
      };
      cleanup();
      resolve(result);
    };

    video.onerror = () => {
      cleanup();
      reject(new Error('Could not read video metadata.'));
    };

    video.src = url;
  });
}

export async function listProjects(): Promise<DirectorProject[]> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readonly');
    const store = tx.objectStore(PROJECTS_STORE);
    const request = store.getAll();

    request.onsuccess = () => {
      const records = (request.result as StoredProjectRecord[] | undefined) ?? [];
      resolve(records.map(toSummary).sort((a, b) => b.createdAtMillis - a.createdAtMillis));
    };
    request.onerror = () => reject(request.error ?? new Error('Failed to load projects.'));
    tx.oncomplete = () => db.close();
  });
}

export async function getProjectRecord(id: string): Promise<StoredProjectRecord | null> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readonly');
    const store = tx.objectStore(PROJECTS_STORE);
    const request = store.get(id);

    request.onsuccess = () => {
      resolve((request.result as StoredProjectRecord | undefined) ?? null);
    };
    request.onerror = () => reject(request.error ?? new Error('Failed to load project.'));
    tx.oncomplete = () => db.close();
  });
}

export async function saveProjectRecord(params: {
  existingProjectId?: string | null;
  title?: string;
  videoFile: File;
  planFile: File;
  assetTrims: Record<string, number>;
}): Promise<StoredProjectRecord> {
  const { existingProjectId, title, videoFile, planFile, assetTrims } = params;

  if (!planFile.name.toLowerCase().endsWith('.ass')) {
    throw new Error('Plan file must have a .ass extension.');
  }

  const [videoBuffer, planText, videoProbe] = await Promise.all([
    videoFile.arrayBuffer(),
    planFile.text(),
    probeVideoFile(videoFile),
  ]);

  const parsed = parseAssPlan(planText);
  const videoBlob = new Blob([videoBuffer], { type: videoFile.type || 'video/mp4' });
  const planBlob = new Blob([planText], { type: 'text/plain;charset=utf-8' });
  const existing = existingProjectId ? await getProjectRecord(existingProjectId) : null;

  const derivedTitle =
    title?.trim() ||
    existing?.title ||
    videoFile.name.replace(/\.[^/.]+$/, '').trim() ||
    'Untitled Project';

  const record: StoredProjectRecord = {
    id: existing?.id ?? crypto.randomUUID(),
    title: derivedTitle,
    createdAtMillis: existing?.createdAtMillis ?? Date.now(),
    videoFileName: videoFile.name,
    videoMimeType: videoFile.type || 'video/mp4',
    videoSizeBytes: videoBlob.size,
    videoDurationSeconds: videoProbe.durationSeconds,
    videoWidth: videoProbe.width,
    videoHeight: videoProbe.height,
    planFileName: planFile.name,
    planSizeBytes: planBlob.size,
    planEventCount: parsed.dialogueCount,
    planAssets: parsed.assets,
    cropKeyframes: parsed.cropKeyframes,
    styleOverrides: parsed.styleOverrides,
    zoomEffects: parsed.zoomEffects,
    flashEffects: parsed.flashEffects,
    sfxEvents: parsed.sfxEvents,
    assetTrims: { ...assetTrims },
    hasExportedVideo: Boolean(existing?.exportedVideoBlob),
    exportedFileName: existing?.exportedFileName,
    scheduledAtMillis: existing?.scheduledAtMillis ?? null,
    reviewState: existing?.reviewState ?? 'draft',
    videoBlob,
    planBlob,
    planText,
    exportedVideoBlob: existing?.exportedVideoBlob ?? null,
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const request = store.put(record);
    request.onsuccess = () => resolve(record);
    request.onerror = () => reject(request.error ?? new Error('Failed to save project.'));
    tx.oncomplete = () => db.close();
  });
}

export async function saveEditedPlanText(
  projectId: string,
  updatedPlanText: string
): Promise<StoredProjectRecord | null> {
  const existing = await getProjectRecord(projectId);
  if (!existing) return null;

  const parsed = parseAssPlan(updatedPlanText);
  const planBlob = new Blob([updatedPlanText], { type: 'text/plain;charset=utf-8' });

  const updated: StoredProjectRecord = {
    ...existing,
    planText: updatedPlanText,
    planBlob,
    planSizeBytes: planBlob.size,
    planEventCount: parsed.dialogueCount,
    planAssets: parsed.assets,
    cropKeyframes: parsed.cropKeyframes,
    styleOverrides: parsed.styleOverrides,
    zoomEffects: parsed.zoomEffects,
    flashEffects: parsed.flashEffects,
    sfxEvents: parsed.sfxEvents,
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const req = store.put(updated);
    req.onsuccess = () => resolve(updated);
    req.onerror = () => reject(req.error ?? new Error('Failed to save plan changes.'));
    tx.oncomplete = () => db.close();
  });
}

export async function updateProjectExportBlob(
  projectId: string,
  exportedBlob: Blob,
  exportedFileName: string
): Promise<StoredProjectRecord | null> {
  const existing = await getProjectRecord(projectId);
  if (!existing) return null;

  const updated: StoredProjectRecord = {
    ...existing,
    hasExportedVideo: true,
    exportedFileName,
    exportedVideoBlob: exportedBlob,
    scheduledAtMillis: null,
    reviewState: 'ready_to_review',
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const req = store.put(updated);
    req.onsuccess = () => resolve(updated);
    req.onerror = () => reject(req.error ?? new Error('Failed to save rendered export.'));
    tx.oncomplete = () => db.close();
  });
}

export async function markProjectExported(projectId: string): Promise<StoredProjectRecord | null> {
  const existing = await getProjectRecord(projectId);
  if (!existing) return null;

  const updated: StoredProjectRecord = {
    ...existing,
    reviewState: 'exported',
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const req = store.put(updated);
    req.onsuccess = () => resolve(updated);
    req.onerror = () => reject(req.error ?? new Error('Failed to mark exported.'));
    tx.oncomplete = () => db.close();
  });
}

export async function updateProjectSchedule(
  projectId: string,
  scheduledAtMillis: number | null
): Promise<StoredProjectRecord | null> {
  const existing = await getProjectRecord(projectId);
  if (!existing) return null;

  const updated: StoredProjectRecord = {
    ...existing,
    scheduledAtMillis,
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const req = store.put(updated);
    req.onsuccess = () => resolve(updated);
    req.onerror = () => reject(req.error ?? new Error('Failed to save schedule.'));
    tx.oncomplete = () => db.close();
  });
}

export async function deleteProject(id: string): Promise<void> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const request = store.delete(id);
    request.onsuccess = () => resolve();
    request.onerror = () => reject(request.error ?? new Error('Failed to delete project.'));
    tx.oncomplete = () => db.close();
  });
}

export async function loadLibraryMap(): Promise<Record<string, LibraryAssetRecord>> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(LIBRARY_STORE, 'readonly');
    const store = tx.objectStore(LIBRARY_STORE);
    const request = store.getAll();

    request.onsuccess = () => {
      const rows = (request.result as LibraryAssetRecord[] | undefined) ?? [];
      const map: Record<string, LibraryAssetRecord> = {};
      for (const row of rows) {
        map[row.id] = row;
      }
      resolve(map);
    };
    request.onerror = () => reject(request.error ?? new Error('Failed to load asset library.'));
    tx.oncomplete = () => db.close();
  });
}

export async function saveLibraryAsset(params: {
  id: string;
  type: AssetType;
  file: File;
  durationSeconds?: number;
}): Promise<LibraryAssetRecord> {
  const { id, type, file } = params;
  const buffer = await file.arrayBuffer();
  const fallbackMime =
    type === 'video' ? 'video/mp4' : type === 'audio' ? 'audio/mpeg' : 'image/png';
  const blob = new Blob([buffer], {
    type: file.type || fallbackMime,
  });

  let durationSeconds = params.durationSeconds ?? 0;
  if (type === 'video' && durationSeconds <= 0) {
    const probe = await probeVideoFile(blob);
    durationSeconds = probe.durationSeconds;
  }

  const record: LibraryAssetRecord = {
    id,
    type,
    originalFileName: file.name,
    mimeType: blob.type,
    sizeBytes: blob.size,
    durationSeconds,
    blob,
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(LIBRARY_STORE, 'readwrite');
    const store = tx.objectStore(LIBRARY_STORE);
    const req = store.put(record);
    req.onsuccess = () => resolve(record);
    req.onerror = () => reject(req.error ?? new Error('Failed to store library asset.'));
    tx.oncomplete = () => db.close();
  });
}

export async function updateProjectAssetTrim(
  projectId: string,
  assetId: string,
  trimStartSec: number
): Promise<StoredProjectRecord | null> {
  const existing = await getProjectRecord(projectId);
  if (!existing) return null;

  const updated: StoredProjectRecord = {
    ...existing,
    assetTrims: {
      ...(existing.assetTrims ?? {}),
      [assetId]: Math.max(0, trimStartSec),
    },
  };

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const req = store.put(updated);
    req.onsuccess = () => resolve(updated);
    req.onerror = () => reject(req.error ?? new Error('Failed to update asset trim.'));
    tx.oncomplete = () => db.close();
  });
}

const BACKUP_PREFIX = '__backup__::';

export async function backupLibraryAsset(assetId: string): Promise<void> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(LIBRARY_STORE, 'readwrite');
    const store = tx.objectStore(LIBRARY_STORE);
    const backupKey = `${BACKUP_PREFIX}${assetId}`;
    const checkReq = store.get(backupKey);
    checkReq.onsuccess = () => {
      if (checkReq.result) return;
      const getReq = store.get(assetId);
      getReq.onsuccess = () => {
        const orig = getReq.result as LibraryAssetRecord | undefined;
        if (orig) {
          store.put({ ...orig, id: backupKey });
        }
      };
    };
    tx.oncomplete = () => {
      db.close();
      resolve();
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to back up original asset.'));
    };
  });
}

export async function hasLibraryAssetBackup(assetId: string): Promise<boolean> {
  const db = await openDatabase();
  return new Promise((resolve) => {
    const tx = db.transaction(LIBRARY_STORE, 'readonly');
    const store = tx.objectStore(LIBRARY_STORE);
    const req = store.get(`${BACKUP_PREFIX}${assetId}`);
    req.onsuccess = () => resolve(Boolean(req.result));
    req.onerror = () => resolve(false);
    tx.oncomplete = () => db.close();
  });
}

export async function restoreLibraryAsset(assetId: string): Promise<LibraryAssetRecord | null> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    let restored: LibraryAssetRecord | null = null;
    const tx = db.transaction(LIBRARY_STORE, 'readwrite');
    const store = tx.objectStore(LIBRARY_STORE);
    const backupKey = `${BACKUP_PREFIX}${assetId}`;
    const getReq = store.get(backupKey);
    getReq.onsuccess = () => {
      const backup = getReq.result as LibraryAssetRecord | undefined;
      if (backup) {
        restored = { ...backup, id: assetId };
        store.put(restored);
        store.delete(backupKey);
      }
    };
    tx.oncomplete = () => {
      db.close();
      resolve(restored);
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to restore original asset.'));
    };
  });
}

export async function renameLibraryAsset(
  oldId: string,
  newId: string
): Promise<LibraryAssetRecord | null> {
  const cleanNew = newId.trim();
  if (!cleanNew || oldId === cleanNew) return null;
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    let renamed: LibraryAssetRecord | null = null;
    const tx = db.transaction(LIBRARY_STORE, 'readwrite');
    const store = tx.objectStore(LIBRARY_STORE);
    const getReq = store.get(oldId);
    getReq.onsuccess = () => {
      const existing = getReq.result as LibraryAssetRecord | undefined;
      if (!existing) return;
      renamed = { ...existing, id: cleanNew };
      store.put(renamed);
      store.delete(oldId);
    };
    tx.oncomplete = () => {
      db.close();
      resolve(renamed);
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to rename library asset.'));
    };
  });
}

export async function deleteLibraryAsset(assetId: string): Promise<void> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(LIBRARY_STORE, 'readwrite');
    const store = tx.objectStore(LIBRARY_STORE);
    store.delete(assetId);
    store.delete(`${BACKUP_PREFIX}${assetId}`);
    tx.oncomplete = () => {
      db.close();
      resolve();
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to delete library asset.'));
    };
  });
}

export async function getStorageUsageBytes(): Promise<{
  totalBytes: number;
  projectsBytes: number;
  exportsBytes: number;
  libraryBytes: number;
  libraryCount: number;
}> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    let projectsBytes = 0;
    let exportsBytes = 0;
    let libraryBytes = 0;
    let libraryCount = 0;
    const tx = db.transaction([PROJECTS_STORE, LIBRARY_STORE], 'readonly');
    const pReq = tx.objectStore(PROJECTS_STORE).getAll();
    const lReq = tx.objectStore(LIBRARY_STORE).getAll();
    pReq.onsuccess = () => {
      const rows = (pReq.result as StoredProjectRecord[] | undefined) ?? [];
      for (const r of rows) {
        projectsBytes += (r.videoBlob?.size ?? 0) + (r.planBlob?.size ?? 0);
        exportsBytes += r.exportedVideoBlob?.size ?? 0;
      }
    };
    lReq.onsuccess = () => {
      const rows = (lReq.result as LibraryAssetRecord[] | undefined) ?? [];
      for (const r of rows) {
        if (r.id.startsWith(BACKUP_PREFIX)) continue;
        libraryBytes += r.blob?.size ?? r.sizeBytes ?? 0;
        libraryCount++;
      }
    };
    tx.oncomplete = () => {
      db.close();
      resolve({
        totalBytes: projectsBytes + exportsBytes + libraryBytes,
        projectsBytes,
        exportsBytes,
        libraryBytes,
        libraryCount,
      });
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to calculate storage usage.'));
    };
  });
}

export async function cleanupRenderedExports(): Promise<number> {
  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    let freed = 0;
    const tx = db.transaction(PROJECTS_STORE, 'readwrite');
    const store = tx.objectStore(PROJECTS_STORE);
    const req = store.getAll();
    req.onsuccess = () => {
      const rows = (req.result as StoredProjectRecord[] | undefined) ?? [];
      for (const r of rows) {
        if (r.exportedVideoBlob) {
          freed += r.exportedVideoBlob.size;
          store.put({
            ...r,
            exportedVideoBlob: null,
            hasExportedVideo: false,
            reviewState: r.reviewState === 'exported' ? 'exported' : 'draft',
          });
        }
      }
    };
    tx.oncomplete = () => {
      db.close();
      resolve(freed);
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to clean up exports.'));
    };
  });
}

function blobToBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const result = typeof reader.result === 'string' ? reader.result : '';
      const commaIdx = result.indexOf(',');
      resolve(commaIdx >= 0 ? result.slice(commaIdx + 1) : result);
    };
    reader.onerror = () => reject(reader.error ?? new Error('Failed to encode asset.'));
    reader.readAsDataURL(blob);
  });
}

function base64ToBlob(base64: string, mimeType: string): Blob {
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return new Blob([bytes], { type: mimeType });
}

export async function exportLibraryBackupJson(): Promise<{ fileName: string; count: number; blob: Blob }> {
  const map = await loadLibraryMap();
  const entries = Object.values(map).filter((item) => !item.id.startsWith(BACKUP_PREFIX));
  const payload = await Promise.all(
    entries.map(async (item) => ({
      id: item.id,
      type: item.type,
      originalFileName: item.originalFileName,
      mimeType: item.mimeType,
      sizeBytes: item.sizeBytes,
      durationSeconds: item.durationSeconds,
      base64: await blobToBase64(item.blob),
    }))
  );
  const json = JSON.stringify({ version: 1, exportedAt: Date.now(), assets: payload }, null, 2);
  const blob = new Blob([json], { type: 'application/json' });
  return { fileName: `director-library-backup-${new Date().toISOString().slice(0, 10)}.json`, count: payload.length, blob };
}

export async function importLibraryBackupJson(file: File): Promise<number> {
  const text = await file.text();
  const parsed = JSON.parse(text) as {
    assets?: Array<{
      id: string;
      type: AssetType;
      originalFileName: string;
      mimeType: string;
      sizeBytes: number;
      durationSeconds: number;
      base64: string;
    }>;
  };
  const items = Array.isArray(parsed.assets) ? parsed.assets : [];
  if (items.length === 0) return 0;

  const db = await openDatabase();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(LIBRARY_STORE, 'readwrite');
    const store = tx.objectStore(LIBRARY_STORE);
    for (const item of items) {
      if (!item.id || !item.base64) continue;
      const blob = base64ToBlob(item.base64, item.mimeType || 'application/octet-stream');
      const record: LibraryAssetRecord = {
        id: item.id,
        type: item.type,
        originalFileName: item.originalFileName,
        mimeType: item.mimeType || blob.type,
        sizeBytes: blob.size,
        durationSeconds: item.durationSeconds || 0,
        blob,
      };
      store.put(record);
    }
    tx.oncomplete = () => {
      db.close();
      resolve(items.length);
    };
    tx.onerror = () => {
      db.close();
      reject(tx.error ?? new Error('Failed to restore library backup.'));
    };
  });
}

export function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(1)} MB`;
  const gb = mb / 1024;
  return `${gb.toFixed(2)} GB`;
}

export function formatDate(millis: number): string {
  return new Intl.DateTimeFormat('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
  }).format(new Date(millis));
}

export function formatTimecode(seconds: number): string {
  const totalMs = Math.round(Math.max(0, seconds) * 1000);
  const tenths = Math.floor((totalMs % 1000) / 100);
  const totalSec = Math.floor(totalMs / 1000);
  const s = totalSec % 60;
  const totalMin = Math.floor(totalSec / 60);
  const m = totalMin % 60;
  const h = Math.floor(totalMin / 60);
  const pad = (n: number) => String(n).padStart(2, '0');
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}.${tenths}` : `${pad(m)}:${pad(s)}.${tenths}`;
}
