import { useEffect, useRef, useState } from 'react';
import {
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Download,
  FolderOpen,
  Pause,
  Trash2,
} from 'lucide-react';
import type {
  CustomFontRecord,
  LibraryAssetRecord,
  WhisperModelId,
  WhisperModelSpec,
  WhisperModelStatus,
} from '../types/project';
import { WHISPER_MODELS } from '../data/whisperModels';
import {
  deleteStoredModel,
  downloadOrResumeModel,
  getSelectedWhisperModelId,
  importModelFile,
  loadAllModelStatuses,
  setSelectedWhisperModelId,
} from '../storage/modelStore';
import { importCustomFont, listCustomFonts, removeCustomFont } from '../storage/fontStore';
import {
  cleanupRenderedExports,
  deleteLibraryAsset,
  exportLibraryBackupJson,
  formatFileSize,
  getStorageUsageBytes,
  importLibraryBackupJson,
  renameLibraryAsset,
} from '../storage/projectDb';
import {
  cycleBitrate,
  cycleExportQuality,
  cycleFrameRate,
  saveDirectorSettings,
  type DirectorSettings,
} from '../storage/settingsStore';

interface ModelsViewProps {
  settings: DirectorSettings;
  onSettingsChange: (next: DirectorSettings) => void;
  libraryMap: Record<string, LibraryAssetRecord>;
  onLibraryReload: () => Promise<void>;
  onProjectsReload: () => Promise<void>;
  onBack: () => void;
}

type SettingsSection = 'root' | 'models' | 'fonts' | 'library' | 'storage' | 'backup';

function SettingsRow({
  label,
  value,
  onClick,
}: {
  label: string;
  value?: string;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="w-full min-h-[52px] px-4 py-3.5 rounded-2xl bg-[#171525] border border-[#2C2845] hover:border-[#3E3861] flex items-center justify-between gap-3 text-left transition-colors"
    >
      <span className="text-[14px] font-medium text-[#F4F3FA]">{label}</span>
      <span className="flex items-center gap-1 min-w-0 shrink-0">
        {value && (
          <span className="text-[13px] font-medium text-[#A89BFF] tabular-nums">{value}</span>
        )}
        <ChevronRight className="w-4 h-4 text-[#A89BFF]/80 shrink-0" />
      </span>
    </button>
  );
}

export function ModelsView({
  settings,
  onSettingsChange,
  libraryMap,
  onLibraryReload,
  onProjectsReload,
  onBack,
}: ModelsViewProps) {
  const fileInputRef = useRef<HTMLInputElement>(null);
  const fontInputRef = useRef<HTMLInputElement>(null);
  const restoreInputRef = useRef<HTMLInputElement>(null);
  const importTargetRef = useRef<WhisperModelSpec | null>(null);
  const controllersRef = useRef<Partial<Record<WhisperModelId, AbortController>>>({});

  const [section, setSection] = useState<SettingsSection>('root');
  const [statuses, setStatuses] = useState<Partial<Record<WhisperModelId, WhisperModelStatus>>>({});
  const [selectedModelId, setSelectedModelId] = useState<WhisperModelId>(() =>
    getSelectedWhisperModelId()
  );
  const [customFonts, setCustomFonts] = useState<CustomFontRecord[]>([]);
  const [fontNotice, setFontNotice] = useState<{ kind: 'ok' | 'error'; text: string } | null>(null);
  const [storage, setStorage] = useState<{
    totalBytes: number;
    projectsBytes: number;
    exportsBytes: number;
    libraryBytes: number;
    libraryCount: number;
  } | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [renamingId, setRenamingId] = useState<string | null>(null);
  const [renameDraft, setRenameDraft] = useState('');

  const refreshStorage = async () => {
    try {
      setStorage(await getStorageUsageBytes());
    } catch {
      // Ignore
    }
  };

  useEffect(() => {
    let active = true;
    void Promise.all([loadAllModelStatuses(), listCustomFonts(), getStorageUsageBytes()]).then(
      ([loaded, fonts, usage]) => {
        if (!active) return;
        setStatuses(loaded);
        setCustomFonts(fonts);
        setStorage(usage);
      }
    );
    return () => {
      active = false;
    };
  }, []);

  const updateSetting = <K extends keyof DirectorSettings>(key: K, value: DirectorSettings[K]) => {
    const next = saveDirectorSettings({ ...settings, [key]: value });
    onSettingsChange(next);
  };

  const updateOne = (status: WhisperModelStatus) => {
    setStatuses((prev) => ({ ...prev, [status.spec.id]: status }));
  };

  const handleDownloadOrResume = (spec: WhisperModelSpec) => {
    controllersRef.current[spec.id]?.abort();
    const controller = new AbortController();
    controllersRef.current[spec.id] = controller;
    void downloadOrResumeModel({
      spec,
      signal: controller.signal,
      onStatus: updateOne,
    });
  };

  const handlePause = (spec: WhisperModelSpec) => {
    controllersRef.current[spec.id]?.abort();
    delete controllersRef.current[spec.id];
  };

  const handleImportClick = (spec: WhisperModelSpec) => {
    importTargetRef.current = spec;
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
      fileInputRef.current.click();
    }
  };

  const handleImportPicked = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    const target = importTargetRef.current;
    importTargetRef.current = null;
    if (!file || !target) return;

    handlePause(target);
    updateOne({
      spec: target,
      state: 'verifying',
      downloadedBytes: file.size,
      totalBytes: file.size,
      verifiedCheck: false,
      isImported: true,
    });
    const result = await importModelFile(target, file);
    updateOne(result);
  };

  const handleDeleteModel = async (spec: WhisperModelSpec) => {
    handlePause(spec);
    updateOne(await deleteStoredModel(spec));
  };

  const handleSelectDefault = (spec: WhisperModelSpec) => {
    setSelectedWhisperModelId(spec.id);
    setSelectedModelId(spec.id);
  };

  const handleFontPicked = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setFontNotice(null);
    try {
      const saved = await importCustomFont(file);
      setCustomFonts((prev) => [saved, ...prev.filter((f) => f.id !== saved.id)]);
      setFontNotice({ kind: 'ok', text: `Added ${saved.fileName} (${saved.familyName})` });
    } catch (err) {
      setFontNotice({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Unable to import font file.',
      });
    }
  };

  const handleExportBackup = async () => {
    setNotice(null);
    try {
      const { fileName, count, blob } = await exportLibraryBackupJson();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = fileName;
      document.body.appendChild(a);
      a.click();
      a.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 4000);
      setNotice(`Backed up ${count} asset${count === 1 ? '' : 's'} to ${fileName}`);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Backup failed.');
    }
  };

  const handleRestoreBackup = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setNotice(null);
    try {
      const count = await importLibraryBackupJson(file);
      await onLibraryReload();
      await refreshStorage();
      setNotice(`Restored ${count} asset${count === 1 ? '' : 's'}`);
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Unable to restore backup file.');
    }
  };

  const handleToggleNotifications = async () => {
    const next = !settings.notificationsEnabled;
    if (next && typeof Notification !== 'undefined' && Notification.permission === 'default') {
      await Notification.requestPermission().catch(() => 'denied');
    }
    updateSetting('notificationsEnabled', next);
  };

  const libraryEntries = Object.values(libraryMap).filter((i) => !i.id.startsWith('__backup__::'));
  const headerTitle =
    section === 'root'
      ? 'Settings'
      : section === 'models'
        ? 'Transcription model'
        : section === 'fonts'
          ? 'Fonts'
          : section === 'library'
            ? 'Asset library'
            : section === 'storage'
              ? 'Storage'
              : 'Back up library';

  return (
    <div className="space-y-4 max-w-md mx-auto">
      <input
        ref={fileInputRef}
        type="file"
        accept=".bin,*/*"
        onChange={(e) => void handleImportPicked(e)}
        className="hidden"
      />
      <input
        ref={fontInputRef}
        type="file"
        accept=".ttf,.otf,font/ttf,font/otf"
        onChange={(e) => void handleFontPicked(e)}
        className="hidden"
      />
      <input
        ref={restoreInputRef}
        type="file"
        accept=".json,application/json"
        onChange={(e) => void handleRestoreBackup(e)}
        className="hidden"
      />

      {/* Bare chevron header matching PDF Screen 15 */}
      <div className="flex items-center gap-2 pb-1">
        <button
          type="button"
          onClick={() => (section === 'root' ? onBack() : setSection('root'))}
          aria-label="Back"
          className="min-h-[40px] min-w-[36px] -ml-2 flex items-center justify-center rounded-xl text-[#F4F3FA] hover:bg-[#171525] transition-colors"
        >
          <ChevronLeft className="w-6 h-6" strokeWidth={2} />
        </button>
        <h1 className="text-lg font-semibold text-[#F4F3FA]">{headerTitle}</h1>
      </div>

      {/* ROOT: Exact 9-row layout from PDF Screen 15 */}
      {section === 'root' && (
        <div className="space-y-2.5">
          <SettingsRow
            label="Export quality"
            value={settings.exportQuality}
            onClick={() => updateSetting('exportQuality', cycleExportQuality(settings.exportQuality))}
          />
          <SettingsRow
            label="Frame rate"
            value={`${settings.frameRate}`}
            onClick={() => updateSetting('frameRate', cycleFrameRate(settings.frameRate))}
          />
          <SettingsRow
            label="Bitrate"
            value={`${settings.bitrateMbps} Mbps`}
            onClick={() => updateSetting('bitrateMbps', cycleBitrate(settings.bitrateMbps))}
          />
          <SettingsRow
            label="Transcription model"
            value={selectedModelId}
            onClick={() => setSection('models')}
          />
          <SettingsRow
            label="Fonts"
            value={customFonts.length > 0 ? `${customFonts.length} custom` : 'Import'}
            onClick={() => setSection('fonts')}
          />
          <SettingsRow
            label="Asset library"
            value={`${libraryEntries.length} item${libraryEntries.length === 1 ? '' : 's'}`}
            onClick={() => setSection('library')}
          />
          <SettingsRow
            label="Storage"
            value={storage ? formatFileSize(storage.totalBytes) : '—'}
            onClick={() => {
              void refreshStorage();
              setSection('storage');
            }}
          />
          <SettingsRow label="Back up library" onClick={() => setSection('backup')} />
          <SettingsRow
            label="Notifications"
            value={settings.notificationsEnabled ? 'On' : 'Off'}
            onClick={() => void handleToggleNotifications()}
          />
        </div>
      )}

      {/* Transcription models sub-screen */}
      {section === 'models' && (
        <ul className="space-y-2.5">
          {WHISPER_MODELS.map((spec) => {
            const status: WhisperModelStatus = statuses[spec.id] ?? {
              spec,
              state: 'not_downloaded',
              downloadedBytes: 0,
              totalBytes: spec.expectedBytes,
              verifiedCheck: false,
              isImported: false,
            };
            const isSelected = spec.id === selectedModelId;
            const pct =
              status.totalBytes > 0
                ? Math.min(100, Math.round((status.downloadedBytes / status.totalBytes) * 100))
                : 0;

            return (
              <li
                key={spec.id}
                className={`bg-[#171525] border rounded-2xl p-4 space-y-3 ${
                  isSelected ? 'border-[#8B7BFF]/65' : 'border-[#2C2845]'
                }`}
              >
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[#F4F3FA]">{spec.displayName}</div>
                    <div className="mt-0.5 text-xs text-[#9895AD] tabular-nums">
                      {spec.approxSizeLabel}
                      {isSelected ? ' · Selected' : spec.isDefault ? ' · Default' : ''}
                    </div>
                  </div>
                  {(status.state === 'ready' || status.state === 'paused') && (
                    <button
                      type="button"
                      onClick={() => void handleDeleteModel(spec)}
                      aria-label={`Delete ${spec.displayName}`}
                      className="min-h-[38px] min-w-[38px] flex items-center justify-center rounded-xl text-[#9895AD] hover:text-[#EF4444] hover:bg-[#1F1C33]"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  )}
                </div>

                {status.state === 'ready' && (
                  <div className="flex items-center gap-1.5 text-xs text-[#3DD6B5] tabular-nums">
                    <CheckCircle2 className="w-4 h-4 shrink-0" />
                    <span>Verified ({formatFileSize(status.downloadedBytes)})</span>
                  </div>
                )}

                {(status.state === 'downloading' ||
                  status.state === 'paused' ||
                  status.state === 'verifying') && (
                  <div className="space-y-1.5">
                    <div className="flex items-center justify-between text-xs tabular-nums">
                      <span className="text-[#9895AD]">
                        {status.state === 'verifying'
                          ? 'Checking file...'
                          : `${formatFileSize(status.downloadedBytes)} / ${formatFileSize(status.totalBytes)}`}
                      </span>
                      <span className="text-[#F4F3FA]">{pct}%</span>
                    </div>
                    <div className="h-1.5 w-full bg-[#1F1C33] rounded-full overflow-hidden">
                      <div
                        className="h-full bg-[#8B7BFF] rounded-full transition-all"
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                  </div>
                )}

                {status.state === 'error' && status.errorMessage && (
                  <p className="text-xs text-[#EF4444]">{status.errorMessage}</p>
                )}

                <div className="flex flex-wrap gap-2">
                  {(status.state === 'not_downloaded' || status.state === 'error' || status.state === 'paused') && (
                    <button
                      type="button"
                      onClick={() => handleDownloadOrResume(spec)}
                      className="min-h-[40px] px-4 rounded-xl director-cta text-xs font-semibold flex items-center gap-1.5"
                    >
                      <Download className="w-3.5 h-3.5" />
                      <span>{status.downloadedBytes > 0 ? 'Resume' : 'Download'}</span>
                    </button>
                  )}
                  {status.state === 'downloading' && (
                    <button
                      type="button"
                      onClick={() => handlePause(spec)}
                      className="min-h-[40px] px-4 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-xs font-medium text-[#F4F3FA] flex items-center gap-1.5"
                    >
                      <Pause className="w-3.5 h-3.5" />
                      <span>Pause</span>
                    </button>
                  )}
                  {status.state === 'ready' && !isSelected && (
                    <button
                      type="button"
                      onClick={() => handleSelectDefault(spec)}
                      className="min-h-[40px] px-4 rounded-xl director-cta text-xs font-semibold"
                    >
                      Use model
                    </button>
                  )}
                  {status.state !== 'downloading' && status.state !== 'verifying' && (
                    <button
                      type="button"
                      onClick={() => handleImportClick(spec)}
                      className="min-h-[40px] px-3.5 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-xs font-medium text-[#F4F3FA] flex items-center gap-1.5"
                    >
                      <FolderOpen className="w-3.5 h-3.5 text-[#A89BFF]" />
                      <span>Import file</span>
                    </button>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {/* Fonts sub-screen (no font grid) */}
      {section === 'fonts' && (
        <div className="bg-[#171525] border border-[#2C2845] rounded-2xl p-4 space-y-3">
          <div className="flex items-center justify-between gap-3">
            <div>
              <div className="text-sm font-semibold text-[#F4F3FA]">Custom fonts</div>
              <div className="text-xs text-[#9895AD]">
                18 Google Fonts built in · add .ttf or .otf
              </div>
            </div>
            <button
              type="button"
              onClick={() => fontInputRef.current?.click()}
              className="min-h-[40px] px-3.5 rounded-xl director-cta text-xs font-semibold shrink-0"
            >
              Import
            </button>
          </div>
          {fontNotice && (
            <p className={`text-xs ${fontNotice.kind === 'error' ? 'text-[#EF4444]' : 'text-[#3DD6B5]'}`}>
              {fontNotice.text}
            </p>
          )}
          {customFonts.length > 0 && (
            <ul className="divide-y divide-[#2C2845] border-t border-[#2C2845]">
              {customFonts.map((font) => (
                <li key={font.id} className="flex items-center justify-between gap-3 py-2.5">
                  <div className="min-w-0">
                    <div className="text-xs font-medium text-[#F4F3FA] truncate">{font.fileName}</div>
                    <div className="text-[11px] text-[#9895AD] tabular-nums">
                      {font.familyName} · {formatFileSize(font.sizeBytes)}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={async () => {
                      await removeCustomFont(font.id);
                      setCustomFonts((prev) => prev.filter((f) => f.id !== font.id));
                    }}
                    className="min-h-[38px] min-w-[38px] flex items-center justify-center rounded-xl text-[#9895AD] hover:text-[#EF4444]"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {/* Asset library sub-screen */}
      {section === 'library' && (
        <div className="space-y-2.5">
          {libraryEntries.length === 0 ? (
            <div className="bg-[#171525] border border-[#2C2845] rounded-2xl p-6 text-center text-xs text-[#9895AD]">
              No assets stored in your library yet.
            </div>
          ) : (
            libraryEntries.map((item) => (
              <div
                key={item.id}
                className="bg-[#171525] border border-[#2C2845] rounded-2xl px-4 py-3 flex items-center justify-between gap-3"
              >
                {renamingId === item.id ? (
                  <div className="flex-1 flex items-center gap-2">
                    <input
                      type="text"
                      value={renameDraft}
                      onChange={(e) => setRenameDraft(e.target.value)}
                      className="flex-1 min-h-[36px] rounded-lg bg-[#0B0A14] border border-[#8B7BFF] px-2.5 text-xs text-[#F4F3FA]"
                    />
                    <button
                      type="button"
                      onClick={async () => {
                        await renameLibraryAsset(item.id, renameDraft);
                        setRenamingId(null);
                        await onLibraryReload();
                      }}
                      className="text-xs font-semibold text-[#A89BFF]"
                    >
                      Save
                    </button>
                  </div>
                ) : (
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-[#F4F3FA] truncate">{item.id}</div>
                    <div className="text-[11px] text-[#9895AD] tabular-nums truncate">
                      {item.type} · {item.originalFileName} · {formatFileSize(item.sizeBytes)}
                    </div>
                  </div>
                )}

                {renamingId !== item.id && (
                  <div className="flex items-center gap-1.5 shrink-0">
                    <button
                      type="button"
                      onClick={() => {
                        setRenamingId(item.id);
                        setRenameDraft(item.id);
                      }}
                      className="text-xs font-medium text-[#A89BFF] px-2 py-1"
                    >
                      Rename
                    </button>
                    <button
                      type="button"
                      onClick={async () => {
                        await deleteLibraryAsset(item.id);
                        await onLibraryReload();
                        await refreshStorage();
                      }}
                      className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-lg text-[#9895AD] hover:text-[#EF4444]"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  </div>
                )}
              </div>
            ))
          )}
        </div>
      )}

      {/* Storage sub-screen */}
      {section === 'storage' && (
        <div className="space-y-3">
          <div className="bg-[#171525] border border-[#2C2845] rounded-2xl p-4 space-y-2 text-xs tabular-nums">
            <div className="flex justify-between">
              <span className="text-[#9895AD]">Projects &amp; plans</span>
              <span className="text-[#F4F3FA] font-medium">
                {storage ? formatFileSize(storage.projectsBytes) : '—'}
              </span>
            </div>
            <div className="flex justify-between">
              <span className="text-[#9895AD]">Rendered exports</span>
              <span className="text-[#F4F3FA] font-medium">
                {storage ? formatFileSize(storage.exportsBytes) : '—'}
              </span>
            </div>
            <div className="flex justify-between">
              <span className="text-[#9895AD]">Asset library</span>
              <span className="text-[#F4F3FA] font-medium">
                {storage ? formatFileSize(storage.libraryBytes) : '—'}
              </span>
            </div>
          </div>

          <button
            type="button"
            disabled={!storage || storage.exportsBytes === 0}
            onClick={async () => {
              const freed = await cleanupRenderedExports();
              await refreshStorage();
              await onProjectsReload();
              setNotice(`Cleared ${formatFileSize(freed)} of rendered exports.`);
            }}
            className="w-full min-h-[48px] rounded-2xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] disabled:opacity-40 text-sm font-semibold text-[#F4F3FA]"
          >
            Clean up rendered exports
          </button>
          {notice && <p className="text-xs text-[#3DD6B5] text-center">{notice}</p>}
        </div>
      )}

      {/* Back up / Restore library sub-screen */}
      {section === 'backup' && (
        <div className="space-y-2.5">
          <button
            type="button"
            onClick={() => void handleExportBackup()}
            className="w-full min-h-[50px] rounded-2xl director-cta text-sm font-semibold"
          >
            Export library backup (.json)
          </button>
          <button
            type="button"
            onClick={() => restoreInputRef.current?.click()}
            className="w-full min-h-[50px] rounded-2xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] text-sm font-semibold text-[#F4F3FA]"
          >
            Restore from backup file
          </button>
          {notice && <p className="text-xs text-[#3DD6B5] text-center pt-1">{notice}</p>}
        </div>
      )}
    </div>
  );
}
