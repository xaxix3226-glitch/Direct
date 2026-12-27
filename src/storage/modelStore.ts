import type {
  WhisperModelId,
  WhisperModelSpec,
  WhisperModelStatus,
} from '../types/project';
import { DEFAULT_WHISPER_MODEL_ID, WHISPER_MODELS } from '../data/whisperModels';

const DB_NAME = 'director_models_storage';
const DB_VERSION = 1;
const MODELS_STORE = 'models';
const CHUNKS_STORE = 'partial_chunks';
const SELECTED_MODEL_KEY = 'director_selected_whisper_model';

interface StoredModelMeta {
  id: WhisperModelId;
  fileName: string;
  sizeBytes: number;
  totalBytes: number;
  isComplete: boolean;
  isImported: boolean;
  verifiedCheck: boolean;
}

interface StoredChunk {
  key: string;
  modelId: WhisperModelId;
  index: number;
  data: Blob;
}

function openModelsDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(MODELS_STORE)) {
        db.createObjectStore(MODELS_STORE, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(CHUNKS_STORE)) {
        const store = db.createObjectStore(CHUNKS_STORE, { keyPath: 'key' });
        store.createIndex('modelId', 'modelId', { unique: false });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('Unable to open model storage.'));
  });
}

async function getMeta(id: WhisperModelId): Promise<StoredModelMeta | null> {
  const db = await openModelsDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(MODELS_STORE, 'readonly');
    const req = tx.objectStore(MODELS_STORE).get(id);
    req.onsuccess = () => resolve((req.result as StoredModelMeta | undefined) ?? null);
    req.onerror = () => reject(req.error ?? new Error('Failed to read model metadata.'));
    tx.oncomplete = () => db.close();
  });
}

async function putMeta(meta: StoredModelMeta): Promise<void> {
  const db = await openModelsDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(MODELS_STORE, 'readwrite');
    const req = tx.objectStore(MODELS_STORE).put(meta);
    req.onsuccess = () => resolve();
    req.onerror = () => reject(req.error ?? new Error('Failed to save model metadata.'));
    tx.oncomplete = () => db.close();
  });
}

async function getModelChunks(modelId: WhisperModelId): Promise<StoredChunk[]> {
  const db = await openModelsDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(CHUNKS_STORE, 'readonly');
    const idx = tx.objectStore(CHUNKS_STORE).index('modelId');
    const req = idx.getAll(modelId);
    req.onsuccess = () => {
      const list = ((req.result as StoredChunk[] | undefined) ?? []).sort(
        (a, b) => a.index - b.index
      );
      resolve(list);
    };
    req.onerror = () => reject(req.error ?? new Error('Failed to read partial chunks.'));
    tx.oncomplete = () => db.close();
  });
}

async function appendChunk(chunk: StoredChunk): Promise<void> {
  const db = await openModelsDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(CHUNKS_STORE, 'readwrite');
    const req = tx.objectStore(CHUNKS_STORE).put(chunk);
    req.onsuccess = () => resolve();
    req.onerror = () => reject(req.error ?? new Error('Failed to store download chunk.'));
    tx.oncomplete = () => db.close();
  });
}

async function clearModelData(modelId: WhisperModelId): Promise<void> {
  const db = await openModelsDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction([MODELS_STORE, CHUNKS_STORE], 'readwrite');
    tx.objectStore(MODELS_STORE).delete(modelId);
    const chunkStore = tx.objectStore(CHUNKS_STORE);
    const cursorReq = chunkStore.index('modelId').openKeyCursor(modelId);
    cursorReq.onsuccess = () => {
      const cursor = cursorReq.result;
      if (cursor) {
        chunkStore.delete(cursor.primaryKey);
        cursor.continue();
      }
    };
    tx.oncomplete = () => {
      db.close();
      resolve();
    };
    tx.onerror = () => reject(tx.error ?? new Error('Failed to clear model data.'));
  });
}

// Verify GGML magic header ('lmgg' = 0x67676d6c little-endian) and minimum byte size.
async function verifyGgmlBlob(blob: Blob, expectedBytes?: number): Promise<boolean> {
  if (blob.size < 1024 * 1024) return false;
  if (expectedBytes && blob.size < expectedBytes * 0.9) return false;
  const header = new Uint8Array(await blob.slice(0, 4).arrayBuffer());
  return (
    header.length === 4 &&
    header[0] === 0x6c &&
    header[1] === 0x6d &&
    header[2] === 0x67 &&
    header[3] === 0x67
  );
}

export function getSelectedWhisperModelId(): WhisperModelId {
  const saved = window.localStorage.getItem(SELECTED_MODEL_KEY);
  if (WHISPER_MODELS.some((m) => m.id === saved)) {
    return saved as WhisperModelId;
  }
  return DEFAULT_WHISPER_MODEL_ID;
}

export function setSelectedWhisperModelId(modelId: WhisperModelId): void {
  window.localStorage.setItem(SELECTED_MODEL_KEY, modelId);
}

export async function loadAllModelStatuses(): Promise<Record<WhisperModelId, WhisperModelStatus>> {
  const map = {} as Record<WhisperModelId, WhisperModelStatus>;
  for (const spec of WHISPER_MODELS) {
    const meta = await getMeta(spec.id).catch(() => null);
    if (meta?.isComplete && meta.verifiedCheck) {
      map[spec.id] = {
        spec,
        state: 'ready',
        downloadedBytes: meta.sizeBytes,
        totalBytes: meta.sizeBytes,
        verifiedCheck: true,
        isImported: meta.isImported,
      };
    } else if (meta && meta.sizeBytes > 0) {
      map[spec.id] = {
        spec,
        state: 'paused',
        downloadedBytes: meta.sizeBytes,
        totalBytes: meta.totalBytes || spec.expectedBytes,
        verifiedCheck: false,
        isImported: false,
      };
    } else {
      map[spec.id] = {
        spec,
        state: 'not_downloaded',
        downloadedBytes: 0,
        totalBytes: spec.expectedBytes,
        verifiedCheck: false,
        isImported: false,
      };
    }
  }
  return map;
}

export async function downloadOrResumeModel(params: {
  spec: WhisperModelSpec;
  signal: AbortSignal;
  onStatus: (status: WhisperModelStatus) => void;
}): Promise<void> {
  const { spec, signal, onStatus } = params;
  const existingChunks = await getModelChunks(spec.id);
  let downloadedBytes = existingChunks.reduce((sum, c) => sum + c.data.size, 0);
  let nextChunkIndex = existingChunks.length;
  const prevMeta = await getMeta(spec.id);
  let totalBytes = prevMeta?.totalBytes || spec.expectedBytes;

  onStatus({
    spec,
    state: 'downloading',
    downloadedBytes,
    totalBytes,
    verifiedCheck: false,
    isImported: false,
  });

  try {
    const headers: Record<string, string> = {};
    if (downloadedBytes > 0) {
      headers.Range = `bytes=${downloadedBytes}-`;
    }

    const response = await fetch(spec.downloadUrl, { headers, signal });
    const isResumed = response.status === 206 && downloadedBytes > 0;
    if (!response.ok && response.status !== 206) {
      throw new Error(`Server returned HTTP ${response.status}`);
    }

    if (!isResumed && downloadedBytes > 0) {
      await clearModelData(spec.id);
      downloadedBytes = 0;
      nextChunkIndex = 0;
    }

    const contentRange = response.headers.get('content-range');
    const contentLength = Number(response.headers.get('content-length') || 0);
    if (contentRange) {
      const totalMatch = contentRange.match(/\/(\d+)$/);
      if (totalMatch) {
        totalBytes = Number(totalMatch[1]) || totalBytes;
      }
    } else if (contentLength > 0) {
      totalBytes = isResumed ? downloadedBytes + contentLength : contentLength;
    }

    await putMeta({
      id: spec.id,
      fileName: spec.fileName,
      sizeBytes: downloadedBytes,
      totalBytes,
      isComplete: false,
      isImported: false,
      verifiedCheck: false,
    });

    const reader = response.body?.getReader();
    if (!reader) {
      throw new Error('Streaming response body unavailable.');
    }

    const BUFFER_FLUSH_BYTES = 1024 * 1024; // Persist 1 MB chunks for reliable Range resume.
    let pendingParts: BlobPart[] = [];
    let pendingBytes = 0;
    let lastProgressTs = 0;

    const flushPending = async () => {
      if (pendingBytes === 0) return;
      const chunkBlob = new Blob(pendingParts);
      pendingParts = [];
      pendingBytes = 0;
      await appendChunk({
        key: `${spec.id}_${String(nextChunkIndex).padStart(6, '0')}`,
        modelId: spec.id,
        index: nextChunkIndex++,
        data: chunkBlob,
      });
      await putMeta({
        id: spec.id,
        fileName: spec.fileName,
        sizeBytes: downloadedBytes,
        totalBytes,
        isComplete: false,
        isImported: false,
        verifiedCheck: false,
      });
    };

    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value && value.byteLength > 0) {
        pendingParts.push(value);
        pendingBytes += value.byteLength;
        downloadedBytes += value.byteLength;

        if (pendingBytes >= BUFFER_FLUSH_BYTES) {
          await flushPending();
        }

        const now = performance.now();
        if (now - lastProgressTs >= 100 || downloadedBytes >= totalBytes) {
          lastProgressTs = now;
          onStatus({
            spec,
            state: 'downloading',
            downloadedBytes,
            totalBytes,
            verifiedCheck: false,
            isImported: false,
          });
        }
      }
    }

    await flushPending();

    onStatus({
      spec,
      state: 'verifying',
      downloadedBytes,
      totalBytes,
      verifiedCheck: false,
      isImported: false,
    });

    const allChunks = await getModelChunks(spec.id);
    const assembled = new Blob(allChunks.map((c) => c.data));
    const valid = await verifyGgmlBlob(assembled, spec.expectedBytes);
    if (!valid) {
      await clearModelData(spec.id);
      throw new Error(
        `File check failed. Expected a valid GGML Whisper model (~${spec.approxSizeLabel}).`
      );
    }

    await putMeta({
      id: spec.id,
      fileName: spec.fileName,
      sizeBytes: assembled.size,
      totalBytes: assembled.size,
      isComplete: true,
      isImported: false,
      verifiedCheck: true,
    });

    onStatus({
      spec,
      state: 'ready',
      downloadedBytes: assembled.size,
      totalBytes: assembled.size,
      verifiedCheck: true,
      isImported: false,
    });
  } catch (err) {
    if (err instanceof DOMException && err.name === 'AbortError') {
      onStatus({
        spec,
        state: downloadedBytes > 0 ? 'paused' : 'not_downloaded',
        downloadedBytes,
        totalBytes,
        verifiedCheck: false,
        isImported: false,
      });
      return;
    }

    onStatus({
      spec,
      state: 'error',
      downloadedBytes,
      totalBytes,
      verifiedCheck: false,
      isImported: false,
      errorMessage: err instanceof Error ? err.message : 'Download failed.',
    });
  }
}

export async function importModelFile(
  spec: WhisperModelSpec,
  file: File
): Promise<WhisperModelStatus> {
  const valid = await verifyGgmlBlob(file);
  if (!valid) {
    return {
      spec,
      state: 'error',
      downloadedBytes: 0,
      totalBytes: spec.expectedBytes,
      verifiedCheck: false,
      isImported: false,
      errorMessage: 'Selected file is not a valid Whisper GGML (.bin) model.',
    };
  }

  await clearModelData(spec.id);
  const chunkSize = 4 * 1024 * 1024;
  let index = 0;
  for (let offset = 0; offset < file.size; offset += chunkSize) {
    await appendChunk({
      key: `${spec.id}_${String(index).padStart(6, '0')}`,
      modelId: spec.id,
      index: index++,
      data: file.slice(offset, Math.min(file.size, offset + chunkSize)),
    });
  }

  await putMeta({
    id: spec.id,
    fileName: spec.fileName,
    sizeBytes: file.size,
    totalBytes: file.size,
    isComplete: true,
    isImported: true,
    verifiedCheck: true,
  });

  return {
    spec,
    state: 'ready',
    downloadedBytes: file.size,
    totalBytes: file.size,
    verifiedCheck: true,
    isImported: true,
  };
}

export async function deleteStoredModel(spec: WhisperModelSpec): Promise<WhisperModelStatus> {
  await clearModelData(spec.id);
  return {
    spec,
    state: 'not_downloaded',
    downloadedBytes: 0,
    totalBytes: spec.expectedBytes,
    verifiedCheck: false,
    isImported: false,
  };
}
