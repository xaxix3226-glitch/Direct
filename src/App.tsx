import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ChevronRight,
  Code2,
  Plus,
  Scissors,
  Settings,
  Trash2,
} from 'lucide-react';
import type {
  DirectorProject,
  LibraryAssetRecord,
  ParsedAssPlan,
  PlanCheckReport,
  StoredProjectRecord,
} from './types/project';
import {
  deleteProject,
  formatFileSize,
  formatTimecode,
  getProjectRecord,
  listProjects,
  loadLibraryMap,
  markProjectExported,
  saveEditedPlanText,
  saveProjectRecord,
  updateProjectAssetTrim,
  updateProjectExportBlob,
  updateProjectSchedule,
} from './storage/projectDb';
import { loadDirectorSettings, type DirectorSettings } from './storage/settingsStore';
import { loadAndRegisterCustomFonts } from './storage/fontStore';
import { checkAssPlan, parseAssPlan } from './utils/assParser';
import {
  RenderCancelledError,
  RenderFailureError,
  renderProjectVideo,
} from './utils/videoRenderer';
import { NewVideoView, type RenderUiState } from './components/NewVideoView';
import { AssetsView } from './components/AssetsView';
import { CutView } from './components/CutView';
import { FinishedView } from './components/FinishedView';
import { ModelsView } from './components/ModelsView';
import { ProjectDetail } from './components/ProjectDetail';
import { AndroidSourceModal } from './components/AndroidSourceModal';

type Screen = 'home' | 'cut' | 'new_video' | 'assets' | 'finished' | 'models' | 'detail';

const INITIAL_RENDER_STATE: RenderUiState = {
  phase: 'idle',
  progress: 0,
  exportedBlob: null,
  exportedFileName: null,
  fullLog: '',
};

export default function App() {
  const [screen, setScreen] = useState<Screen>('home');
  const [projects, setProjects] = useState<DirectorProject[]>([]);
  const [libraryMap, setLibraryMap] = useState<Record<string, LibraryAssetRecord>>({});
  const [settings, setSettings] = useState<DirectorSettings>(() => loadDirectorSettings());
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  // Cut screen state
  const cutPickerRef = useRef<HTMLInputElement>(null);
  const [cutSourceFile, setCutSourceFile] = useState<File | null>(null);

  // New video draft state
  const [draftProjectId, setDraftProjectId] = useState<string | null>(null);
  const [draftVideoFile, setDraftVideoFile] = useState<File | null>(null);
  const [draftVideoDurationSec, setDraftVideoDurationSec] = useState<number | null>(null);
  const [draftPlanFile, setDraftPlanFile] = useState<File | null>(null);
  const [draftPlanText, setDraftPlanText] = useState<string>('');
  const [draftParsedPlan, setDraftParsedPlan] = useState<ParsedAssPlan | null>(null);
  const [draftPlanCheck, setDraftPlanCheck] = useState<PlanCheckReport | null>(null);
  const [draftAssetTrims, setDraftAssetTrims] = useState<Record<string, number>>({});
  const [draftError, setDraftError] = useState<string | null>(null);
  const [scheduledAtMillis, setScheduledAtMillis] = useState<number | null>(null);
  const [renderState, setRenderState] = useState<RenderUiState>(INITIAL_RENDER_STATE);

  // Finished / Review state
  const [finishedRecord, setFinishedRecord] = useState<StoredProjectRecord | null>(null);
  const [reviewNotificationProject, setReviewNotificationProject] =
    useState<DirectorProject | null>(null);

  // Detail & modal state
  const [selectedRecord, setSelectedRecord] = useState<StoredProjectRecord | null>(null);
  const [pendingDelete, setPendingDelete] = useState<DirectorProject | null>(null);
  const [isSourceOpen, setIsSourceOpen] = useState(false);

  const screenRef = useRef<Screen>(screen);
  screenRef.current = screen;
  const renderAbortRef = useRef<AbortController | null>(null);
  const scheduleTimerRef = useRef<number | null>(null);

  const loadAll = useCallback(async () => {
    setIsLoading(true);
    setLoadError(null);
    try {
      const [items, library] = await Promise.all([listProjects(), loadLibraryMap()]);
      setProjects(items);
      setLibraryMap(library);
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : 'Unable to read local project storage.');
    } finally {
      setIsLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadAll();
    void loadAndRegisterCustomFonts();
    return () => {
      if (scheduleTimerRef.current !== null) {
        window.clearTimeout(scheduleTimerRef.current);
      }
      renderAbortRef.current?.abort();
    };
  }, [loadAll]);

  const notifyReadyToReview = async (record: StoredProjectRecord) => {
    setReviewNotificationProject(record);
    if (typeof Notification !== 'undefined') {
      if (Notification.permission === 'default') {
        await Notification.requestPermission().catch(() => 'denied');
      }
      if (Notification.permission === 'granted') {
        const n = new Notification('Ready to review', {
          body: record.title,
        });
        n.onclick = () => {
          void openFinishedById(record.id);
        };
      }
    }
  };

  const openNewVideoScreen = () => {
    setDraftProjectId(null);
    setDraftVideoFile(null);
    setDraftVideoDurationSec(null);
    setDraftPlanFile(null);
    setDraftPlanText('');
    setDraftParsedPlan(null);
    setDraftPlanCheck(null);
    setDraftAssetTrims({});
    setDraftError(null);
    setScheduledAtMillis(null);
    setRenderState(INITIAL_RENDER_STATE);
    setScreen('new_video');
  };

  const probeVideoDuration = (file: File): Promise<number | null> =>
    new Promise((resolve) => {
      const url = URL.createObjectURL(file);
      const video = document.createElement('video');
      video.preload = 'metadata';
      video.onloadedmetadata = () => {
        const dur = Number.isFinite(video.duration) && video.duration > 0 ? video.duration : null;
        URL.revokeObjectURL(url);
        resolve(dur);
      };
      video.onerror = () => {
        URL.revokeObjectURL(url);
        resolve(null);
      };
      video.src = url;
    });

  const handleVideoPicked = async (file: File) => {
    setDraftVideoFile(file);
    setDraftError(null);
    setRenderState(INITIAL_RENDER_STATE);
    const dur = await probeVideoDuration(file);
    setDraftVideoDurationSec(dur);
    if (draftPlanText) {
      setDraftPlanCheck(checkAssPlan(draftPlanText, { videoDurationSec: dur }));
    }
  };

  const handlePlanPicked = async (file: File) => {
    if (!file.name.toLowerCase().endsWith('.ass')) {
      setDraftError('Plan file must have a .ass extension.');
      return;
    }

    try {
      const content = await file.text();
      const parsed = parseAssPlan(content);
      const report = checkAssPlan(content, { videoDurationSec: draftVideoDurationSec });
      const latestLibrary = await loadLibraryMap();
      setLibraryMap(latestLibrary);
      setDraftPlanFile(file);
      setDraftPlanText(content);
      setDraftParsedPlan(parsed);
      setDraftPlanCheck(report);
      setDraftError(null);
      setDraftAssetTrims((prev) => {
        const next = { ...prev };
        for (const asset of parsed.assets) {
          if (asset.type === 'video' && next[asset.id] === undefined) {
            next[asset.id] = 0;
          }
        }
        return next;
      });

      if (!report.hasErrors && (parsed.assets.length > 0 || parsed.sfxEvents.length > 0)) {
        setScreen('assets');
      }
    } catch (err) {
      setDraftError(err instanceof Error ? err.message : 'Unable to read .ass plan file.');
    }
  };

  const persistDraftToAppStorage = async (): Promise<StoredProjectRecord | null> => {
    if (!draftVideoFile || !draftPlanFile) {
      setDraftError('Select both a video clip and a .ass plan file.');
      return null;
    }

    const saved = await saveProjectRecord({
      existingProjectId: draftProjectId,
      videoFile: draftVideoFile,
      planFile: draftPlanFile,
      assetTrims: draftAssetTrims,
    });
    setDraftProjectId(saved.id);
    const refreshed = await listProjects();
    setProjects(refreshed);
    return saved;
  };

  const executeRenderForRecord = async (record: StoredProjectRecord) => {
    renderAbortRef.current?.abort();
    const controller = new AbortController();
    renderAbortRef.current = controller;

    setRenderState({
      phase: 'running',
      progress: 0,
      exportedBlob: null,
      exportedFileName: null,
      fullLog: '',
    });

    try {
      const latestLibrary = await loadLibraryMap();
      setLibraryMap(latestLibrary);

      const output = await renderProjectVideo({
        project: record,
        libraryMap: latestLibrary,
        signal: controller.signal,
        onProgress: (progress) => {
          setRenderState((prev) =>
            prev.phase === 'running' ? { ...prev, progress } : prev
          );
        },
      });

      const updatedRecord = await updateProjectExportBlob(
        record.id,
        output.blob,
        output.fileName
      );
      const refreshed = await listProjects();
      setProjects(refreshed);
      setScheduledAtMillis(null);

      setRenderState({
        phase: 'succeeded',
        progress: 1,
        exportedBlob: output.blob,
        exportedFileName: output.fileName,
        fullLog: output.log,
      });

      if (updatedRecord) {
        await notifyReadyToReview(updatedRecord);
        if (screenRef.current === 'new_video' || screenRef.current === 'finished') {
          setFinishedRecord(updatedRecord);
          setScreen('finished');
        }
      }
    } catch (err) {
      if (err instanceof RenderCancelledError) {
        setRenderState({
          phase: 'cancelled',
          progress: 0,
          exportedBlob: null,
          exportedFileName: null,
          fullLog: '',
        });
        return;
      }
      const fullLog =
        err instanceof RenderFailureError
          ? err.fullLog
          : err instanceof Error
            ? err.stack || err.message
            : 'Render failed.';
      setRenderState({
        phase: 'failed',
        progress: 0,
        exportedBlob: null,
        exportedFileName: null,
        fullLog,
      });
    }
  };

  const handleRunNow = async () => {
    if (draftPlanCheck?.hasErrors) {
      setDraftError(`Fix ${draftPlanCheck.errorCount} plan check error(s) before rendering.`);
      return;
    }
    setDraftError(null);
    try {
      if (typeof Notification !== 'undefined' && Notification.permission === 'default') {
        void Notification.requestPermission().catch(() => 'denied');
      }
      const record = await persistDraftToAppStorage();
      if (!record) return;
      await executeRenderForRecord(record);
    } catch (err) {
      setDraftError(err instanceof Error ? err.message : 'Unable to copy project files.');
    }
  };

  const handleSchedule = async (triggerAtMillis: number) => {
    if (draftPlanCheck?.hasErrors) {
      setDraftError(`Fix ${draftPlanCheck.errorCount} plan check error(s) before scheduling.`);
      return;
    }
    setDraftError(null);
    try {
      if (typeof Notification !== 'undefined' && Notification.permission === 'default') {
        void Notification.requestPermission().catch(() => 'denied');
      }
      const record = await persistDraftToAppStorage();
      if (!record) return;
      await updateProjectSchedule(record.id, triggerAtMillis);
      setScheduledAtMillis(triggerAtMillis);
      const refreshed = await listProjects();
      setProjects(refreshed);

      if (scheduleTimerRef.current !== null) {
        window.clearTimeout(scheduleTimerRef.current);
      }
      const delayMs = Math.max(0, triggerAtMillis - Date.now());
      scheduleTimerRef.current = window.setTimeout(async () => {
        const latest = await getProjectRecord(record.id);
        if (latest) {
          void executeRenderForRecord(latest);
        }
      }, delayMs);
    } catch (err) {
      setDraftError(err instanceof Error ? err.message : 'Failed to schedule render.');
    }
  };

  const handleCancelRender = () => {
    renderAbortRef.current?.abort();
  };

  const openFinishedById = async (projectId: string) => {
    const fullRecord = await getProjectRecord(projectId);
    if (!fullRecord) return;
    setReviewNotificationProject(null);
    setFinishedRecord(fullRecord);
    setScreen('finished');
  };

  const handleOpenProjectFromHome = async (project: DirectorProject) => {
    if (project.reviewState === 'ready_to_review' && project.hasExportedVideo) {
      await openFinishedById(project.id);
      return;
    }
    const fullRecord = await getProjectRecord(project.id);
    if (fullRecord) {
      setSelectedRecord(fullRecord);
      setScreen('detail');
    }
  };

  const handleApproveAndExportFinished = async () => {
    if (!finishedRecord || !finishedRecord.exportedVideoBlob) return;
    const url = URL.createObjectURL(finishedRecord.exportedVideoBlob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = finishedRecord.exportedFileName || `${finishedRecord.title}.webm`;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 4000);

    const updated = await markProjectExported(finishedRecord.id);
    if (updated) {
      setFinishedRecord(updated);
    }
    const refreshed = await listProjects();
    setProjects(refreshed);
  };

  const handleConfirmDelete = async () => {
    if (!pendingDelete) return;
    const targetId = pendingDelete.id;
    await deleteProject(targetId);
    setProjects((prev) => prev.filter((item) => item.id !== targetId));
    if (selectedRecord?.id === targetId) {
      setSelectedRecord(null);
      setScreen('home');
    }
    if (finishedRecord?.id === targetId) {
      setFinishedRecord(null);
      setScreen('home');
    }
    setPendingDelete(null);
  };

  return (
    <div className="min-h-screen text-[#F4F3FA] flex flex-col">
      <input
        ref={cutPickerRef}
        type="file"
        accept="video/*"
        onChange={(e) => {
          const picked = e.target.files?.[0];
          if (picked) {
            setCutSourceFile(picked);
            setScreen('cut');
          }
          e.target.value = '';
        }}
        className="hidden"
      />

      {screen === 'home' && (
        <header className="sticky top-0 z-30 backdrop-blur-md bg-[#0B0A14]/45">
          <div className="max-w-4xl mx-auto px-5 sm:px-6 h-16 flex items-center justify-between gap-4">
            <button
              type="button"
              onClick={() => {
                setSelectedRecord(null);
                setFinishedRecord(null);
                setScreen('home');
              }}
              className="text-2xl font-bold tracking-tight text-[#F4F3FA] whitespace-nowrap shrink-0 text-left"
            >
              Director
            </button>

            <div className="flex items-center gap-1.5 shrink-0">
              <button
                type="button"
                onClick={() => setIsSourceOpen(true)}
                className="min-h-[44px] px-3 py-2 rounded-xl text-xs font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#171525] transition-colors flex items-center gap-1.5 whitespace-nowrap shrink-0"
              >
                <Code2 className="w-4 h-4" />
                <span className="hidden sm:inline">Android Kotlin</span>
              </button>

              <button
                type="button"
                onClick={() => setScreen('models')}
                aria-label="Settings"
                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-xl text-[#F4F3FA] hover:bg-[#171525] transition-colors shrink-0"
              >
                <Settings className="w-5 h-5" />
              </button>
            </div>
          </div>
        </header>
      )}

      {reviewNotificationProject && screen !== 'finished' && (
        <div className="bg-[#171525]/95 border-b border-[#8B7BFF]/40 px-4 py-2.5">
          <div className="max-w-4xl mx-auto flex items-center justify-between gap-3">
            <span className="text-xs text-[#F4F3FA] truncate">
              Ready to review: <strong className="font-semibold">{reviewNotificationProject.title}</strong>
            </span>
            <button
              type="button"
              onClick={() => void openFinishedById(reviewNotificationProject.id)}
              className="text-xs font-semibold text-[#A89BFF] hover:underline whitespace-nowrap shrink-0"
            >
              Review now
            </button>
          </div>
        </div>
      )}

      <main className="flex-1 w-full max-w-4xl mx-auto px-4 sm:px-6 py-5 sm:py-8">
        {screen === 'cut' && cutSourceFile && (
          <CutView
            sourceFile={cutSourceFile}
            onExit={() => {
              setCutSourceFile(null);
              setScreen('home');
            }}
            onUseInNewVideo={(cutFile) => {
              setCutSourceFile(null);
              openNewVideoScreen();
              setDraftVideoFile(cutFile);
            }}
          />
        )}

        {screen === 'new_video' && (
          <NewVideoView
            videoFile={draftVideoFile}
            planFile={draftPlanFile}
            parsedPlan={draftParsedPlan}
            planCheckReport={draftPlanCheck}
            libraryMap={libraryMap}
            renderState={renderState}
            scheduledAtMillis={scheduledAtMillis}
            errorMessage={draftError}
            onBack={() => setScreen('home')}
            onVideoPicked={(file) => void handleVideoPicked(file)}
            onPlanPicked={(file) => void handlePlanPicked(file)}
            onOpenAssets={() => setScreen('assets')}
            onRunNow={() => void handleRunNow()}
            onSchedule={(ts) => void handleSchedule(ts)}
            onCancelRender={handleCancelRender}
            onOpenFinished={() => {
              if (draftProjectId) void openFinishedById(draftProjectId);
            }}
          />
        )}

        {screen === 'assets' && (
          <AssetsView
            assets={draftParsedPlan?.assets ?? []}
            sfxEvents={draftParsedPlan?.sfxEvents ?? []}
            libraryMap={libraryMap}
            assetTrims={draftAssetTrims}
            onLibraryUpdated={(updated) =>
              setLibraryMap((prev) => ({ ...prev, [updated.id]: updated }))
            }
            onTrimSaved={(assetId, trimStartSec) =>
              setDraftAssetTrims((prev) => ({ ...prev, [assetId]: trimStartSec }))
            }
            onBack={() => setScreen('new_video')}
            onContinue={() => setScreen('new_video')}
          />
        )}

        {screen === 'finished' && finishedRecord && (
          <FinishedView
            record={finishedRecord}
            libraryMap={libraryMap}
            renderState={renderState}
            settings={settings}
            onSettingsChange={setSettings}
            onBack={() => {
              setFinishedRecord(null);
              setScreen('home');
            }}
            onSavePlanText={async (updatedText) => {
              const saved = await saveEditedPlanText(finishedRecord.id, updatedText);
              if (saved) setFinishedRecord(saved);
              const refreshed = await listProjects();
              setProjects(refreshed);
            }}
            onLibraryUpdated={(updated) =>
              setLibraryMap((prev) => ({ ...prev, [updated.id]: updated }))
            }
            onUpdateAssetTrim={async (assetId, trimStartSec) => {
              const saved = await updateProjectAssetTrim(finishedRecord.id, assetId, trimStartSec);
              if (saved) setFinishedRecord(saved);
            }}
            onRenderAgain={() => void executeRenderForRecord(finishedRecord)}
            onCancelRender={handleCancelRender}
            onApproveAndExport={handleApproveAndExportFinished}
          />
        )}

        {screen === 'models' && (
          <ModelsView
            settings={settings}
            onSettingsChange={setSettings}
            libraryMap={libraryMap}
            onLibraryReload={async () => {
              const refreshed = await loadLibraryMap();
              setLibraryMap(refreshed);
            }}
            onProjectsReload={async () => {
              const items = await listProjects();
              setProjects(items);
            }}
            onBack={() => setScreen('home')}
          />
        )}

        {screen === 'detail' && selectedRecord && (
          <ProjectDetail
            record={selectedRecord}
            onBack={() => {
              setSelectedRecord(null);
              setScreen('home');
            }}
            onRequestDelete={() => setPendingDelete(selectedRecord)}
          />
        )}

        {screen === 'home' && (
          <div className="space-y-8 max-w-md mx-auto sm:max-w-xl">
            {/* PDF Screen 1 Asymmetric Bento grid (Quick card hidden per Prompt 23) */}
            <div className="grid grid-cols-2 gap-4 items-center">
              <button
                type="button"
                onClick={openNewVideoScreen}
                className="director-new-tile rounded-[28px] p-6 min-h-[196px] sm:min-h-[216px] flex flex-col justify-between text-left text-white transition-transform active:scale-[0.98]"
              >
                <Plus className="w-8 h-8 text-white" strokeWidth={2.2} />
                <span className="text-[24px] sm:text-[26px] font-bold tracking-tight leading-[1.08]">
                  New
                  <br />
                  video
                </span>
              </button>

              <button
                type="button"
                onClick={() => cutPickerRef.current?.click()}
                className="director-cut-tile border rounded-[28px] p-6 min-h-[168px] sm:min-h-[188px] flex flex-col justify-between text-left text-[#F4F3FA] transition-transform active:scale-[0.98]"
              >
                <Scissors className="w-7 h-7 text-[#F4F3FA]" strokeWidth={1.9} />
                <span className="text-[24px] sm:text-[26px] font-bold tracking-tight leading-none">
                  Cut
                </span>
              </button>
            </div>

            {/* Recent projects list matching PDF Screen 1 */}
            <section className="space-y-2.5">
              <h2 className="text-xs font-medium text-[#9895AD] px-1">
                Recent
              </h2>

              {isLoading ? (
                <div className="py-12 text-center text-sm text-[#9895AD]">
                  Loading saved projects...
                </div>
              ) : loadError ? (
                <div className="py-12 text-center space-y-3">
                  <p className="text-sm text-[#EF4444]">{loadError}</p>
                  <button
                    type="button"
                    onClick={() => void loadAll()}
                    className="min-h-[44px] px-4 py-2 rounded-xl bg-[#171525] border border-[#2C2845] text-sm text-[#F4F3FA] hover:bg-[#1F1C33]"
                  >
                    Retry
                  </button>
                </div>
              ) : projects.length === 0 ? (
                <div className="bg-[#171525]/70 border border-[#2C2845] rounded-2xl px-5 py-8 text-center">
                  <p className="text-sm text-[#9895AD]">
                    No saved projects yet. Tap New video to import a clip and a .ass plan file.
                  </p>
                </div>
              ) : (
                <ul className="space-y-2.5">
                  {projects.map((project) => {
                    const statusLabel =
                      project.reviewState === 'ready_to_review'
                        ? 'Ready to review'
                        : project.reviewState === 'exported'
                          ? 'Exported'
                          : project.scheduledAtMillis
                            ? 'Scheduled'
                            : 'Draft';
                    const statusColor =
                      project.reviewState === 'ready_to_review'
                        ? 'text-[#A89BFF]'
                        : project.reviewState === 'exported'
                          ? 'text-[#A89BFF]/85'
                          : project.scheduledAtMillis
                            ? 'text-[#3DD6B5]'
                            : 'text-[#9895AD]';
                    const durationShort =
                      project.videoDurationSeconds > 0
                        ? formatTimecode(project.videoDurationSeconds).replace(/\.\d+$/, '')
                        : formatFileSize(project.videoSizeBytes);

                    return (
                      <li
                        key={project.id}
                        className="bg-[#171525] border border-[#2C2845] hover:border-[#3E3861] rounded-2xl transition-colors flex items-center gap-1 pr-1.5"
                      >
                        <button
                          type="button"
                          onClick={() => void handleOpenProjectFromHome(project)}
                          className="flex-1 min-w-0 px-4 py-3.5 text-left flex items-center justify-between gap-3"
                        >
                          <div className="min-w-0">
                            <div className="text-[14px] font-semibold text-[#F4F3FA] truncate">
                              {project.title}
                            </div>
                            <div className="mt-0.5 text-[11px] text-[#9895AD] tabular-nums truncate">
                              {durationShort} · {formatFileSize(project.videoSizeBytes)}
                            </div>
                          </div>

                          <div
                            className={`flex items-center gap-0.5 text-xs font-medium whitespace-nowrap shrink-0 ${statusColor}`}
                          >
                            <span>{statusLabel}</span>
                            <ChevronRight className="w-3.5 h-3.5 opacity-80" />
                          </div>
                        </button>

                        <button
                          type="button"
                          onClick={() => setPendingDelete(project)}
                          aria-label={`Delete ${project.title}`}
                          className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-xl text-[#6E6B84] hover:text-[#EF4444] hover:bg-[#1F1C33] transition-colors shrink-0"
                        >
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </li>
                    );
                  })}
                </ul>
              )}
            </section>
          </div>
        )}
      </main>

      <AndroidSourceModal isOpen={isSourceOpen} onClose={() => setIsSourceOpen(false)} />

      {pendingDelete && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="alertdialog"
          aria-modal="true"
          aria-labelledby="delete-dialog-title"
        >
          <div className="w-full max-w-sm bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
            <h2 id="delete-dialog-title" className="text-base font-semibold text-[#F4F3FA]">
              Delete project?
            </h2>
            <p className="mt-2 text-sm text-[#9895AD] leading-relaxed">
              This removes &ldquo;{pendingDelete.title}&rdquo; and its copied video and .ass files from app storage.
            </p>
            <div className="mt-5 flex items-center justify-end gap-3">
              <button
                type="button"
                onClick={() => setPendingDelete(null)}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33] transition-colors"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => void handleConfirmDelete()}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-semibold bg-[#EF4444] text-white hover:bg-[#F87171] transition-colors"
              >
                Delete
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
