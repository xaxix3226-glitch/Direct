import type {
  CustomFontRecord,
} from '../types/project';

const DB_NAME = 'director_fonts_storage';
const DB_VERSION = 1;
const STORE_NAME = 'custom_fonts';

const registeredFamilyIds = new Set<string>();

function openFontDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, DB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'id' });
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Unable to open font storage.'));
  });
}

function deriveFamilyName(fileName: string): string {
  const withoutExt = fileName.replace(/\.(ttf|otf)$/i, '').trim();
  const base = withoutExt.replace(/[-_]+(Regular|Bold|Black|Italic|BoldItalic|Medium|Light|SemiBold|ExtraBold)$/i, '');
  const cleaned = (base || withoutExt).replace(/[_-]+/g, ' ').replace(/\s+/g, ' ').trim();
  return cleaned || 'Custom Font';
}

async function registerFontFace(record: CustomFontRecord): Promise<void> {
  if (typeof FontFace === 'undefined' || typeof document === 'undefined') return;
  if (registeredFamilyIds.has(record.id)) return;
  const buffer = await record.blob.arrayBuffer();
  const face = new FontFace(record.familyName, buffer);
  await face.load();
  document.fonts.add(face);
  registeredFamilyIds.add(record.id);
}

export async function listCustomFonts(): Promise<CustomFontRecord[]> {
  const db = await openFontDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readonly');
    const store = tx.objectStore(STORE_NAME);
    const req = store.getAll();
    req.onsuccess = () => {
      const rows = (req.result as CustomFontRecord[] | undefined) ?? [];
      resolve(rows.sort((a, b) => b.addedAtMillis - a.addedAtMillis));
    };
    req.onerror = () => reject(req.error ?? new Error('Failed to load custom fonts.'));
    tx.oncomplete = () => db.close();
  });
}

export async function loadAndRegisterCustomFonts(): Promise<CustomFontRecord[]> {
  const records = await listCustomFonts();
  for (const record of records) {
    try {
      await registerFontFace(record);
    } catch {
      // Skip corrupt font entries without blocking app startup.
    }
  }
  return records;
}

export async function importCustomFont(file: File): Promise<CustomFontRecord> {
  const lower = file.name.toLowerCase();
  if (!lower.endsWith('.ttf') && !lower.endsWith('.otf')) {
    throw new Error('Only .ttf and .otf font files are supported.');
  }

  const buffer = await file.arrayBuffer();
  const blob = new Blob([buffer], {
    type: lower.endsWith('.otf') ? 'font/otf' : 'font/ttf',
  });
  const familyName = deriveFamilyName(file.name);
  const record: CustomFontRecord = {
    id: `${familyName.toLowerCase()}_${file.name.toLowerCase()}`,
    fileName: file.name,
    familyName,
    sizeBytes: blob.size,
    addedAtMillis: Date.now(),
    blob,
  };

  // Validate font binary by actually loading it into FontFace before persisting.
  const face = new FontFace(record.familyName, buffer);
  await face.load();
  document.fonts.add(face);
  registeredFamilyIds.add(record.id);

  const db = await openFontDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    const store = tx.objectStore(STORE_NAME);
    const req = store.put(record);
    req.onsuccess = () => resolve(record);
    req.onerror = () => reject(req.error ?? new Error('Failed to save custom font.'));
    tx.oncomplete = () => db.close();
  });
}

export async function removeCustomFont(id: string): Promise<void> {
  const db = await openFontDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    const store = tx.objectStore(STORE_NAME);
    const req = store.delete(id);
    req.onsuccess = () => {
      registeredFamilyIds.delete(id);
      resolve();
    };
    req.onerror = () => reject(req.error ?? new Error('Failed to remove font.'));
    tx.oncomplete = () => db.close();
  });
}
