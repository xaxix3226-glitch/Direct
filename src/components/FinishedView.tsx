import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ChevronLeft,
  FileText,
  Image as ImageIcon,
  Pause,
  Play,
  Redo2,
  Scan,
  TrendingUp,
  Type,
  Undo2,
  Volume2,
  Wrench,
  X,
} from 'lucide-react';
import type {
  AssetAnimation,
  CropKeyframe,
  EditableCaptionLine,
  EditablePlanItem,
  FixPlanDiff,
  FlashEffect,
  LibraryAssetRecord,
  PlanAsset,
  SfxEvent,
  StoredProjectRecord,
  TimelineTrackCategory,
  ZoomEffect,
} from '../types/project';
import type { DirectorSettings } from '../storage/settingsStore';
import {
  backupLibraryAsset,
  formatTimecode,
  hasLibraryAssetBackup,
  probeVideoFile,
  restoreLibraryAsset,
  saveLibraryAsset,
} from '../storage/projectDb';
import {
  applyPositionChange,
  applyTimingChange,
  changeItemAnimation,
  checkAssPlan,
  deletePlanItem,
  extractCaptionLines,
  extractEditableItems,
  parseAssPlan,
  previewAndMergeFixPlan,
  replaceMotionGraphicWithAsset,
  restoreHiddenMotionGraphic,
  updateCaptionLine,
  updateCropKeyframe,
  updateStyleOverride,
} from '../utils/assParser';
import {
  duplicatePlanItem,
  splitPlanItemAtTime,
  updateAssetPlacement,
  updateCaptionOverrideTags,
  upsertFlashEffect,
  upsertSfxEvent,
  upsertZoomEffect,
} from '../utils/assPlanHelpers';
import type { RenderUiState } from './NewVideoView';
import { VideoTrimmerModal } from './VideoTrimmerModal';
import { ReviewToolDrawer, type ReviewToolId } from './ReviewToolDrawer';

interface FinishedViewProps {
  record: StoredProjectRecord;
  libraryMap: Record<string, LibraryAssetRecord>;
  renderState: RenderUiState;
  settings: DirectorSettings;
  onSettingsChange: (next: DirectorSettings) => void;
  onBack: () => void;
  onSavePlanText: (updatedPlanText: string) => Promise<void>;
  onLibraryUpdated: (updated: LibraryAssetRecord) => void;
  onUpdateAssetTrim: (assetId: string, trimStartSec: number) => Promise<void>;
  onRenderAgain: () => void;
  onCancelRender: () => void;
  onApproveAndExport: () => Promise<void>;
}

const RAIL_TOOLS: { id: ReviewToolId; label: string; icon: React.ReactNode }[] = [
  { id: 'text', label: 'Text', icon: <Type className="w-[18px] h-[18px]" /> },
  { id: 'media', label: 'Media', icon: <ImageIcon className="w-[18px] h-[18px]" /> },
  { id: 'motion', label: 'Motion', icon: <TrendingUp className="w-[18px] h-[18px]" /> },
  { id: 'camera', label: 'Camera', icon: <Scan className="w-[18px] h-[18px]" /> },
  { id: 'sound', label: 'Sound', icon: <Volume2 className="w-[18px] h-[18px]" /> },
  { id: 'fix', label: 'Fix', icon: <Wrench className="w-[18px] h-[18px]" /> },
  { id: 'plan', label: 'Plan', icon: <FileText className="w-[18px] h-[18px]" /> },
];

export function FinishedView({
  record,
  libraryMap,
  renderState,
  settings,
  onSettingsChange,
  onBack,
  onSavePlanText,
  onLibraryUpdated,
  onUpdateAssetTrim,
  onRenderAgain,
  onCancelRender,
  onApproveAndExport,
}: FinishedViewProps) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const previewBoxRef = useRef<HTMLDivElement>(null);
  const mainTrackRef = useRef<HTMLDivElement>(null);
  const replaceInputRef = useRef<HTMLInputElement>(null);
  const fixPlanInputRef = useRef<HTMLInputElement>(null);

  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const [planText, setPlanText] = useState<string>(record.planText);
  const [undoStack, setUndoStack] = useState<string[]>([]);
  const [redoStack, setRedoStack] = useState<string[]>([]);
  const [hasPendingChanges, setHasPendingChanges] = useState(false);

  const [activeTool, setActiveTool] = useState<ReviewToolId | null>(null);
  const [selectedCategory, setSelectedCategory] =
    useState<TimelineTrackCategory>('motion_graphics');
  const [selectedItemKey, setSelectedItemKey] = useState<string | null>(null);
  const [selectedCropTimeSec, setSelectedCropTimeSec] = useState<number | null>(null);

  const [playheadSec, setPlayheadSec] = useState(0);
  const [isPlaying, setIsPlaying] = useState(false);
  const [exportNotice, setExportNotice] = useState<string | null>(null);

  // Drag states
  const [trackDrag, setTrackDrag] = useState<{
    key: string;
    mode: 'move' | 'left' | 'right';
    origStart: number;
    origEnd: number;
    startClientX: number;
    deltaSec: number;
  } | null>(null);
  const [previewDrag, setPreviewDrag] = useState<{
    key: string;
    startX: number;
    startY: number;
    dxPx: number;
    dyPx: number;
  } | null>(null);
  const [cropDrag, setCropDrag] = useState<{
    startClientX: number;
    dxPx: number;
    origX: number;
    timeSec: number;
    mode: 'jump' | 'glide';
  } | null>(null);

  // Modals
  const [replaceTarget, setReplaceTarget] = useState<EditablePlanItem | null>(null);
  const [trimmerTarget, setTrimmerTarget] = useState<{
    planAsset: PlanAsset;
    libraryAsset: LibraryAssetRecord;
  } | null>(null);
  const [replaceError, setReplaceError] = useState<string | null>(null);
  const [pendingDeleteItem, setPendingDeleteItem] = useState<EditablePlanItem | null>(null);
  const [canRestoreSelected, setCanRestoreSelected] = useState(false);

  const [editingCaption, setEditingCaption] = useState<EditableCaptionLine | null>(null);
  const [captionDraftWords, setCaptionDraftWords] = useState('');
  const [captionDraftStart, setCaptionDraftStart] = useState('');
  const [captionDraftEnd, setCaptionDraftEnd] = useState('');

  const [pendingFixDiff, setPendingFixDiff] = useState<FixPlanDiff | null>(null);
  const [fixError, setFixError] = useState<string | null>(null);

  useEffect(() => {
    setPlanText(record.planText);
  }, [record.id, record.planText]);

  useEffect(() => {
    const blob = record.exportedVideoBlob;
    if (!blob) {
      setVideoUrl(null);
      return;
    }
    const url = URL.createObjectURL(blob);
    setVideoUrl(url);
    return () => URL.revokeObjectURL(url);
  }, [record.exportedVideoBlob]);

  const totalDurationSec = Math.max(1, record.videoDurationSeconds || 1);
  const sourceWidthPx = record.videoWidth > 0 ? record.videoWidth : 1920;
  const isRendering = renderState.phase === 'running';

  const parsedPlan = useMemo(() => parseAssPlan(planText), [planText]);
  const planCheck = useMemo(
    () => checkAssPlan(planText, { videoDurationSec: totalDurationSec }),
    [planText, totalDurationSec]
  );
  const editableItems = useMemo(() => extractEditableItems(planText), [planText]);
  const captionLines = useMemo(() => extractCaptionLines(planText), [planText]);
  const cropKeyframes: CropKeyframe[] = parsedPlan.cropKeyframes;

  // Show items matching the open drawer category, or all items when no tool is open so the timeline stays lively like PDF Screen 6
  const trackItems = useMemo(() => {
    if (activeTool === 'text') return editableItems.filter((i) => i.category === 'captions');
    if (activeTool === 'media') return editableItems.filter((i) => i.category === 'b_roll');
    if (activeTool === 'motion')
      return editableItems.filter((i) => i.category === 'motion_graphics');
    return editableItems;
  }, [editableItems, activeTool]);

  const selectedItem = useMemo(
    () => editableItems.find((i) => i.key === selectedItemKey) ?? null,
    [editableItems, selectedItemKey]
  );

  useEffect(() => {
    if (!selectedItem) {
      setCanRestoreSelected(false);
      return;
    }
    if (selectedItem.isReplacedGraphic) {
      setCanRestoreSelected(true);
      return;
    }
    if (selectedItem.assetId) {
      void hasLibraryAssetBackup(selectedItem.assetId).then(setCanRestoreSelected);
    } else {
      setCanRestoreSelected(false);
    }
  }, [selectedItem]);

  const seekTo = (sec: number) => {
    const clamped = Math.max(0, Math.min(totalDurationSec, sec));
    setPlayheadSec(clamped);
    if (videoRef.current) videoRef.current.currentTime = clamped;
  };

  const commitPlanEdit = async (nextText: string) => {
    if (nextText === planText) return;
    setUndoStack((prev) => [...prev, planText]);
    setRedoStack([]);
    setPlanText(nextText);
    setHasPendingChanges(true);
    await onSavePlanText(nextText);
  };

  const handleUndo = async () => {
    const prev = undoStack[undoStack.length - 1];
    if (!prev) return;
    setUndoStack((s) => s.slice(0, -1));
    setRedoStack((r) => [...r, planText]);
    setPlanText(prev);
    setHasPendingChanges(true);
    await onSavePlanText(prev);
  };

  const handleRedo = async () => {
    const next = redoStack[redoStack.length - 1];
    if (!next) return;
    setRedoStack((r) => r.slice(0, -1));
    setUndoStack((s) => [...s, planText]);
    setPlanText(next);
    setHasPendingChanges(true);
    await onSavePlanText(next);
  };

  const handleTogglePlay = () => {
    const v = videoRef.current;
    if (!v) return;
    if (v.paused) {
      void v.play();
      setIsPlaying(true);
    } else {
      v.pause();
      setIsPlaying(false);
    }
  };

  const handleRailToolClick = (toolId: ReviewToolId) => {
    if (activeTool === toolId) {
      setActiveTool(null);
      if (toolId === 'camera') setSelectedCategory('motion_graphics');
      return;
    }
    setActiveTool(toolId);
    if (toolId === 'text') setSelectedCategory('captions');
    else if (toolId === 'media') setSelectedCategory('b_roll');
    else if (toolId === 'motion') setSelectedCategory('motion_graphics');
    else if (toolId === 'camera') {
      setSelectedCategory('crop');
      if (cropKeyframes.length > 0 && selectedCropTimeSec === null) {
        setSelectedCropTimeSec(cropKeyframes[0].timeSec);
      }
    }
  };

  const startItemTrackDrag = (
    e: React.PointerEvent,
    item: EditablePlanItem,
    mode: 'move' | 'left' | 'right'
  ) => {
    e.stopPropagation();
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    setSelectedItemKey(item.key);
    seekTo(item.startSec);
    setTrackDrag({
      key: item.key,
      mode,
      origStart: item.startSec,
      origEnd: item.endSec,
      startClientX: e.clientX,
      deltaSec: 0,
    });
  };

  const moveItemTrackDrag = (e: React.PointerEvent) => {
    if (!trackDrag || !mainTrackRef.current) return;
    const width = mainTrackRef.current.getBoundingClientRect().width;
    if (width <= 0) return;
    const deltaSec = ((e.clientX - trackDrag.startClientX) / width) * totalDurationSec;
    setTrackDrag((prev) => (prev ? { ...prev, deltaSec } : null));
  };

  const endItemTrackDrag = async (item: EditablePlanItem) => {
    if (!trackDrag || trackDrag.key !== item.key) return;
    const drag = trackDrag;
    setTrackDrag(null);
    if (Math.abs(drag.deltaSec) < 0.03) return;

    const dur = item.endSec - item.startSec;
    let nextStart = item.startSec;
    let nextEnd = item.endSec;
    if (drag.mode === 'move') {
      nextStart = Math.max(0, Math.min(totalDurationSec - dur, drag.origStart + drag.deltaSec));
      nextEnd = nextStart + dur;
    } else if (drag.mode === 'left' && !item.isDurationLocked) {
      nextStart = Math.max(0, Math.min(drag.origEnd - 0.15, drag.origStart + drag.deltaSec));
    } else if (drag.mode === 'right' && !item.isDurationLocked) {
      nextEnd = Math.max(
        drag.origStart + 0.15,
        Math.min(totalDurationSec, drag.origEnd + drag.deltaSec)
      );
    }
    await commitPlanEdit(applyTimingChange(planText, item, nextStart, nextEnd));
  };

  const handlePreviewBoxPointerDown = (e: React.PointerEvent, item: EditablePlanItem) => {
    e.stopPropagation();
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    setPreviewDrag({
      key: item.key,
      startX: e.clientX,
      startY: e.clientY,
      dxPx: 0,
      dyPx: 0,
    });
  };

  const handlePreviewBoxPointerMove = (e: React.PointerEvent) => {
    if (!previewDrag) return;
    setPreviewDrag((prev) =>
      prev
        ? { ...prev, dxPx: e.clientX - prev.startX, dyPx: e.clientY - prev.startY }
        : null
    );
  };

  const handlePreviewBoxPointerUp = async (item: EditablePlanItem) => {
    if (!previewDrag || previewDrag.key !== item.key || !previewBoxRef.current) return;
    const drag = previewDrag;
    setPreviewDrag(null);
    if (Math.abs(drag.dxPx) < 2 && Math.abs(drag.dyPx) < 2) return;
    const rect = previewBoxRef.current.getBoundingClientRect();
    const nextX = Math.max(
      0,
      Math.min(1080, Math.round(item.posX + (drag.dxPx / Math.max(1, rect.width)) * 1080))
    );
    const nextY = Math.max(
      0,
      Math.min(1920, Math.round(item.posY + (drag.dyPx / Math.max(1, rect.height)) * 1920))
    );
    await commitPlanEdit(applyPositionChange(planText, item, nextX, nextY));
  };

  const handleCropPreviewPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (selectedCategory !== 'crop') return;
    const activeKf =
      cropKeyframes.find(
        (k) => selectedCropTimeSec !== null && Math.abs(k.timeSec - selectedCropTimeSec) < 0.08
      ) ?? cropKeyframes[0];
    if (!activeKf) return;
    e.stopPropagation();
    e.currentTarget.setPointerCapture(e.pointerId);
    setCropDrag({
      startClientX: e.clientX,
      dxPx: 0,
      origX: activeKf.xPixels,
      timeSec: activeKf.timeSec,
      mode: activeKf.mode ?? 'jump',
    });
  };

  const handleCropPreviewPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!cropDrag) return;
    setCropDrag((prev) => (prev ? { ...prev, dxPx: e.clientX - prev.startClientX } : null));
  };

  const handleCropPreviewPointerUp = async () => {
    if (!cropDrag || !previewBoxRef.current) return;
    const drag = cropDrag;
    setCropDrag(null);
    if (Math.abs(drag.dxPx) < 2) return;
    const rect = previewBoxRef.current.getBoundingClientRect();
    const nextX = Math.max(
      0,
      Math.min(
        sourceWidthPx,
        Math.round(drag.origX - (drag.dxPx / Math.max(1, rect.width)) * sourceWidthPx)
      )
    );
    await commitPlanEdit(updateCropKeyframe(planText, drag.timeSec, nextX, drag.mode));
  };

  const handleRequestReplace = (item: EditablePlanItem) => {
    setReplaceTarget(item);
    setReplaceError(null);
    if (replaceInputRef.current) {
      replaceInputRef.current.accept =
        item.category === 'b_roll' ? 'image/*,video/*' : 'image/*,video/*';
      replaceInputRef.current.value = '';
      replaceInputRef.current.click();
    }
  };

  const handleReplaceFilePicked = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    const target = replaceTarget;
    setReplaceTarget(null);
    if (!file || !target) return;

    try {
      const isVideo = file.type.startsWith('video/');
      const neededLength = Math.max(0.2, target.endSec - target.startSec);
      let durationSec = 0;

      if (isVideo) {
        const probe = await probeVideoFile(file);
        if (probe.durationSeconds + 0.01 < neededLength) {
          setReplaceError(
            `This video (${probe.durationSeconds.toFixed(1)}s) is shorter than needed (${neededLength.toFixed(1)}s).`
          );
          return;
        }
        durationSec = probe.durationSeconds;
      }

      if (target.assetId) {
        await backupLibraryAsset(target.assetId);
        const saved = await saveLibraryAsset({
          id: target.assetId,
          type: isVideo ? 'video' : 'image',
          file,
          durationSeconds: durationSec,
        });
        onLibraryUpdated(saved);
        if (isVideo) {
          setTrimmerTarget({
            planAsset: {
              id: target.assetId,
              type: 'video',
              description: target.label,
              startSec: target.startSec,
              endSec: target.endSec,
              placement: target.isFullScreen
                ? { kind: 'full' }
                : { kind: 'box', x: target.posX, y: target.posY, width: target.widthPx },
              animation: target.animation,
            },
            libraryAsset: saved,
          });
        } else {
          setHasPendingChanges(true);
        }
      } else {
        const newAssetId = `rep_${target.label.toLowerCase().replace(/[^a-z0-9]+/g, '_')}_${Date.now().toString(36).slice(-4)}`;
        const saved = await saveLibraryAsset({
          id: newAssetId,
          type: isVideo ? 'video' : 'image',
          file,
          durationSeconds: durationSec,
        });
        onLibraryUpdated(saved);
        const updatedPlan = replaceMotionGraphicWithAsset(
          planText,
          target,
          newAssetId,
          isVideo ? 'video' : 'image',
          file.name
        );
        await commitPlanEdit(updatedPlan);
        if (isVideo) {
          setTrimmerTarget({
            planAsset: {
              id: newAssetId,
              type: 'video',
              description: target.label,
              startSec: target.startSec,
              endSec: target.endSec,
              placement: { kind: 'box', x: target.posX, y: target.posY, width: target.widthPx },
            },
            libraryAsset: saved,
          });
        }
      }
    } catch (err) {
      setReplaceError(err instanceof Error ? err.message : 'Unable to replace item.');
    }
  };

  const handleRestoreOriginal = async (item: EditablePlanItem) => {
    if (item.isReplacedGraphic && item.assetId) {
      await commitPlanEdit(restoreHiddenMotionGraphic(planText, item.assetId));
      return;
    }
    if (item.assetId) {
      const restored = await restoreLibraryAsset(item.assetId);
      if (restored) {
        onLibraryUpdated(restored);
        setHasPendingChanges(true);
      }
    }
  };

  const handleFixPlanPicked = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    setFixError(null);
    try {
      const fixText = await file.text();
      const diff = previewAndMergeFixPlan(planText, fixText);
      if (diff.replacing.length === 0 && diff.adding.length === 0 && diff.removing.length === 0) {
        setFixError('No matching changes found in that fix plan.');
        return;
      }
      setPendingFixDiff(diff);
      setActiveTool('fix');
    } catch (err) {
      setFixError(err instanceof Error ? err.message : 'Unable to read fix plan.');
    }
  };

  const handleSaveCaptionEdit = async () => {
    if (!editingCaption) return;
    const s = Number(captionDraftStart);
    const en = Number(captionDraftEnd);
    const nextStart = Number.isFinite(s) ? s : editingCaption.startSec;
    const nextEnd = Number.isFinite(en) && en > nextStart ? en : editingCaption.endSec;
    await commitPlanEdit(
      updateCaptionLine(
        planText,
        editingCaption.lineIndex,
        captionDraftWords,
        nextStart,
        nextEnd
      )
    );
    setEditingCaption(null);
  };

  const handleExportPlanFile = () => {
    const blob = new Blob([planText], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = record.planFileName || `${record.title}.ass`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 3000);
  };

  const handleApproveExportClick = async () => {
    await onApproveAndExport();
    setExportNotice('Exported to Downloads');
    window.setTimeout(() => setExportNotice(null), 3000);
  };

  const playheadPct = Math.max(0, Math.min(100, (playheadSec / totalDurationSec) * 100));
  const rulerTicks = useMemo(() => {
    const step = Math.max(2, Math.round(totalDurationSec / 5));
    const list: number[] = [];
    for (let t = step; t < totalDurationSec - 0.5; t += step) list.push(t);
    return list;
  }, [totalDurationSec]);

  return (
    <div className="space-y-3.5 max-w-md mx-auto">
      <input
        ref={replaceInputRef}
        type="file"
        onChange={(e) => void handleReplaceFilePicked(e)}
        className="hidden"
      />
      <input
        ref={fixPlanInputRef}
        type="file"
        accept=".ass"
        onChange={(e) => void handleFixPlanPicked(e)}
        className="hidden"
      />

      {/* Top Bar matching PDF Screen 6: < Review        1080p */}
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back to Home"
            className="min-h-[40px] min-w-[36px] -ml-2 flex items-center justify-center rounded-xl text-[#F4F3FA] hover:bg-[#171525] transition-colors shrink-0"
          >
            <ChevronLeft className="w-6 h-6" strokeWidth={2} />
          </button>
          <h1 className="text-lg font-semibold text-[#F4F3FA] truncate">Review</h1>
        </div>
        <span className="text-xs font-medium text-[#9895AD] tabular-nums shrink-0">
          {settings.exportQuality}
        </span>
      </div>

      {/* Preview stage + 7-bubble right-edge tool rail (PDF Screen 6 & 7) */}
      <div className="flex items-center justify-center gap-3">
        <div
          ref={previewBoxRef}
          onClick={handleTogglePlay}
          onPointerDown={handleCropPreviewPointerDown}
          onPointerMove={handleCropPreviewPointerMove}
          onPointerUp={() => void handleCropPreviewPointerUp()}
          className={`relative flex-1 aspect-[9/16] director-preview-stage border rounded-[28px] overflow-hidden select-none shadow-[0_24px_56px_-22px_rgba(0,0,0,0.85)] ${
            activeTool ? 'max-w-[216px]' : 'max-w-[280px]'
          } transition-all ${
            selectedCategory === 'crop'
              ? 'border-[#8B7BFF] cursor-ew-resize touch-none'
              : 'border-[#2C2845] cursor-pointer'
          }`}
        >
          {videoUrl && (
            <video
              ref={videoRef}
              src={videoUrl}
              playsInline
              onTimeUpdate={() => {
                if (videoRef.current) setPlayheadSec(videoRef.current.currentTime);
              }}
              onEnded={() => setIsPlaying(false)}
              className="w-full h-full object-contain pointer-events-none"
            />
          )}

          {selectedItem && !selectedItem.isFullScreen && selectedCategory !== 'crop' && (
            <div
              onClick={(e) => e.stopPropagation()}
              onPointerDown={(e) => handlePreviewBoxPointerDown(e, selectedItem)}
              onPointerMove={handlePreviewBoxPointerMove}
              onPointerUp={() => void handlePreviewBoxPointerUp(selectedItem)}
              style={{
                left: `${(selectedItem.posX / 1080) * 100}%`,
                top: `${(selectedItem.posY / 1920) * 100}%`,
                width: `${Math.max(18, Math.min(85, (selectedItem.widthPx / 1080) * 100))}%`,
                transform:
                  previewDrag && previewDrag.key === selectedItem.key
                    ? `translate(${previewDrag.dxPx}px, ${previewDrag.dyPx}px)`
                    : undefined,
              }}
              className="absolute min-h-[34px] border-2 border-[#A89BFF] rounded-md bg-[#8B7BFF]/20 cursor-move touch-none"
            >
              <span className="block px-1.5 py-0.5 text-[10px] font-medium text-[#F4F3FA] bg-[#0B0A14]/75 truncate">
                {selectedItem.label}
              </span>
            </div>
          )}

          <div className="absolute inset-0 flex items-center justify-center pointer-events-none">
            <div className="w-12 h-12 rounded-full bg-[#0B0A14]/45 border border-white/15 backdrop-blur-sm flex items-center justify-center text-white">
              {isPlaying ? <Pause className="w-5 h-5" /> : <Play className="w-5 h-5 ml-0.5" />}
            </div>
          </div>
        </div>

        {/* 7-bubble vertical tool rail matching PDF Screen 6 & 7 */}
        {!activeTool && (
          <div className="flex flex-col items-center gap-2 shrink-0">
            {RAIL_TOOLS.map((tool) => {
              const isActive = activeTool === tool.id || (tool.id === 'motion' && selectedCategory === 'motion_graphics' && selectedItem !== null);
              return (
                <button
                  key={tool.id}
                  type="button"
                  onClick={() => handleRailToolClick(tool.id)}
                  className="flex flex-col items-center gap-0.5 group"
                >
                  <span
                    className={`w-10 h-10 rounded-full border flex items-center justify-center transition-all ${
                      isActive
                        ? 'bg-[#8B7BFF] border-[#B4AAFF] text-white shadow-[0_0_18px_rgba(139,123,255,0.55)]'
                        : 'bg-[#171525] border-[#2C2845] text-[#E6E3F7] group-hover:border-[#8B7BFF]/70 group-hover:bg-[#1F1C33]'
                    }`}
                  >
                    {tool.icon}
                  </span>
                  <span className="text-[10px] font-medium text-[#9895AD] group-hover:text-[#F4F3FA] leading-none">
                    {tool.label}
                  </span>
                </button>
              );
            })}
          </div>
        )}
      </div>

      {replaceError && <p className="text-xs text-[#EF4444] text-center">{replaceError}</p>}

      {/* Active Tool Drawer (PDF Screens 8–14) */}
      {activeTool ? (
        <ReviewToolDrawer
          activeTool={activeTool}
          planText={planText}
          planCheck={planCheck}
          totalDurationSec={totalDurationSec}
          playheadSec={playheadSec}
          editableItems={editableItems}
          captionLines={captionLines}
          cropKeyframes={cropKeyframes}
          zoomEffects={parsedPlan.zoomEffects}
          flashEffects={parsedPlan.flashEffects}
          sfxEvents={parsedPlan.sfxEvents}
          selectedItem={selectedItem}
          selectedCropTimeSec={selectedCropTimeSec}
          libraryMap={libraryMap}
          settings={settings}
          pendingFixDiff={pendingFixDiff}
          fixError={fixError}
          canUndo={undoStack.length > 0}
          onClose={() => {
            setActiveTool(null);
            if (selectedCategory === 'crop') setSelectedCategory('motion_graphics');
          }}
          onSelectItem={(key) => setSelectedItemKey(key)}
          onEditCaption={(cap) => {
            setEditingCaption(cap);
            setCaptionDraftWords(cap.plainText);
            setCaptionDraftStart(cap.startSec.toFixed(2));
            setCaptionDraftEnd(cap.endSec.toFixed(2));
          }}
          onCaptionStyleChange={(lineIndex, updates) =>
            void commitPlanEdit(updateCaptionOverrideTags(planText, lineIndex, updates))
          }
          onRequestReplace={handleRequestReplace}
          onChangeAnimation={(item, anim) =>
            void commitPlanEdit(changeItemAnimation(planText, item, anim))
          }
          onCommitOpacity={(item, opacity) =>
            void commitPlanEdit(
              updateStyleOverride(planText, item.assetId ?? item.groupName ?? item.label, opacity, undefined)
            )
          }
          onCommitIntensity={(item, intensity) =>
            void commitPlanEdit(
              updateStyleOverride(planText, item.assetId ?? item.groupName ?? item.label, undefined, intensity)
            )
          }
          onUpdateAssetLayout={(assetId, layout) =>
            void commitPlanEdit(
              updateAssetPlacement(
                planText,
                assetId,
                layout === 'full' ? { kind: 'full' } : { kind: 'box', x: 240, y: 260, width: 600 }
              )
            )
          }
          onUpdateAssetPositionPreset={(item, preset) => {
            const y = preset === 'top' ? 220 : preset === 'bottom' ? 1320 : 760;
            void commitPlanEdit(applyPositionChange(planText, item, item.posX, y));
          }}
          onUpdateAssetSize={(item, widthPx) => {
            if (!item.assetId) return;
            void commitPlanEdit(
              updateAssetPlacement(planText, item.assetId, {
                kind: 'box',
                x: item.posX,
                y: item.posY,
                width: widthPx,
              })
            );
          }}
          onCommitTiming={(item, s, e) => void commitPlanEdit(applyTimingChange(planText, item, s, e))}
          onUpsertZoom={(zoom: ZoomEffect) => void commitPlanEdit(upsertZoomEffect(planText, zoom))}
          onUpsertFlash={(flash: FlashEffect) =>
            void commitPlanEdit(upsertFlashEffect(planText, flash))
          }
          onToggleCropMode={() => {
            const activeKf = cropKeyframes.find(
              (k) => selectedCropTimeSec !== null && Math.abs(k.timeSec - selectedCropTimeSec) < 0.08
            ) ?? cropKeyframes[0];
            if (!activeKf) return;
            void commitPlanEdit(
              updateCropKeyframe(
                planText,
                activeKf.timeSec,
                activeKf.xPixels,
                activeKf.mode === 'glide' ? 'jump' : 'glide'
              )
            );
          }}
          onSelectCropTime={(timeSec) => {
            setSelectedCropTimeSec(timeSec);
            seekTo(timeSec);
          }}
          onUpsertSfx={(sfx: SfxEvent) => void commitPlanEdit(upsertSfxEvent(planText, sfx))}
          onSettingsChange={(patch) => onSettingsChange({ ...settings, ...patch })}
          onPickFixFile={() => {
            setFixError(null);
            fixPlanInputRef.current?.click();
          }}
          onApplyFix={() => {
            if (!pendingFixDiff) return;
            const merged = pendingFixDiff.mergedPlanText;
            setPendingFixDiff(null);
            void commitPlanEdit(merged);
          }}
          onUndoLastFix={() => void handleUndo()}
          onSaveRawPlan={(nextText) => void commitPlanEdit(nextText)}
          onExportPlanFile={handleExportPlanFile}
        />
      ) : (
        <>
          {/* Transport Row matching PDF Screen 6 & 7 */}
          <div className="flex items-center justify-between text-xs tabular-nums px-0.5">
            <span className="text-[#9895AD]">
              <span className="text-[#F4F3FA] font-medium">{formatTimecode(playheadSec)}</span>
              {' / '}
              {formatTimecode(totalDurationSec)}
            </span>

            <button
              type="button"
              onClick={handleTogglePlay}
              aria-label={isPlaying ? 'Pause' : 'Play'}
              className="min-h-[34px] min-w-[34px] flex items-center justify-center rounded-lg text-[#F4F3FA] hover:bg-[#171525]"
            >
              {isPlaying ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4 ml-0.5" />}
            </button>

            <div className="flex items-center gap-0.5">
              <button
                type="button"
                disabled={undoStack.length === 0 || isRendering}
                onClick={() => void handleUndo()}
                aria-label="Undo"
                className="min-h-[34px] min-w-[34px] flex items-center justify-center rounded-lg text-[#F4F3FA] disabled:opacity-35 hover:bg-[#171525]"
              >
                <Undo2 className="w-4 h-4" />
              </button>
              <button
                type="button"
                disabled={redoStack.length === 0 || isRendering}
                onClick={() => void handleRedo()}
                aria-label="Redo"
                className="min-h-[34px] min-w-[34px] flex items-center justify-center rounded-lg text-[#F4F3FA] disabled:opacity-35 hover:bg-[#171525]"
              >
                <Redo2 className="w-4 h-4" />
              </button>
            </div>
          </div>

          {/* Ruler + Main video track + Violet clip pills row (PDF Screen 6 & 7) */}
          <div
            ref={mainTrackRef}
            onPointerDown={(e) => {
              const rect = mainTrackRef.current?.getBoundingClientRect();
              if (!rect || rect.width <= 0) return;
              if (videoRef.current && !videoRef.current.paused) {
                videoRef.current.pause();
                setIsPlaying(false);
              }
              const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
              seekTo(ratio * totalDurationSec);
              setSelectedItemKey(null);
            }}
            className="relative space-y-1.5 pt-4 pb-1 select-none"
          >
            {/* Ruler ticks */}
            <div className="absolute top-0 inset-x-0 h-3.5 text-[9px] text-[#6E6B84] tabular-nums pointer-events-none">
              {rulerTicks.map((t) => (
                <span
                  key={t}
                  style={{ left: `${(t / totalDurationSec) * 100}%` }}
                  className="absolute -translate-x-1/2"
                >
                  {formatTimecode(t).replace(/\.\d+$/, '')}
                </span>
              ))}
            </div>

            {/* Segmented filmstrip main track */}
            <div className="relative h-11 w-full rounded-xl overflow-hidden flex border border-[#2C2845] cursor-ew-resize">
              {Array.from({ length: 12 }).map((_, i) => (
                <div
                  key={i}
                  className={`flex-1 h-full border-r border-[#0B0A14]/40 ${
                    i % 3 === 0
                      ? 'bg-[#2C2748]'
                      : i % 3 === 1
                        ? 'bg-[#3A345C]'
                        : 'bg-[#221E39]'
                  }`}
                />
              ))}
            </div>

            {/* Overlay clip pills row */}
            <div className="relative h-9 w-full">
              {trackItems.length === 0 ? (
                <div className="h-full rounded-lg bg-[#171525]/60 border border-[#2C2845]/60 flex items-center justify-center text-[11px] text-[#6E6B84]">
                  No overlay clips in plan
                </div>
              ) : (
                trackItems.map((item) => {
                  const isSelected = item.key === selectedItemKey;
                  const activeDrag = trackDrag?.key === item.key ? trackDrag : null;
                  let s = item.startSec;
                  let en = item.endSec;
                  if (activeDrag) {
                    const dur = item.endSec - item.startSec;
                    if (activeDrag.mode === 'move') {
                      s = Math.max(0, Math.min(totalDurationSec - dur, activeDrag.origStart + activeDrag.deltaSec));
                      en = s + dur;
                    } else if (activeDrag.mode === 'left' && !item.isDurationLocked) {
                      s = Math.max(0, Math.min(activeDrag.origEnd - 0.15, activeDrag.origStart + activeDrag.deltaSec));
                    } else if (activeDrag.mode === 'right' && !item.isDurationLocked) {
                      en = Math.max(activeDrag.origStart + 0.15, Math.min(totalDurationSec, activeDrag.origEnd + activeDrag.deltaSec));
                    }
                  }
                  const leftPct = Math.max(0, (s / totalDurationSec) * 100);
                  const widthPct = Math.max(12, Math.min(100 - leftPct, ((en - s) / totalDurationSec) * 100));

                  return (
                    <div
                      key={item.key}
                      style={{ left: `${leftPct}%`, width: `${widthPct}%` }}
                      onPointerDown={(e) => startItemTrackDrag(e, item, 'move')}
                      onPointerMove={moveItemTrackDrag}
                      onPointerUp={() => void endItemTrackDrag(item)}
                      onPointerCancel={() => setTrackDrag(null)}
                      className={`absolute top-0 bottom-0 rounded-lg border flex items-center justify-center px-2 cursor-grab active:cursor-grabbing touch-none transition-colors ${
                        isSelected
                          ? 'bg-white border-white text-[#0B0A14] font-semibold z-20 shadow-[0_0_0_2px_#8B7BFF]'
                          : 'bg-[#6956EE] border-[#8B7BFF]/80 text-white font-medium hover:bg-[#7C68F9]'
                      }`}
                    >
                      <span className="text-[11px] truncate pointer-events-none">{item.label}</span>
                    </div>
                  );
                })
              )}
            </div>

            {/* White playhead line across ruler, main track & clip pills */}
            <div
              style={{ left: `calc(${playheadPct}% - 1px)` }}
              className="absolute top-3.5 bottom-1 w-0.5 bg-white shadow-[0_0_10px_rgba(255,255,255,0.7)] pointer-events-none z-30"
            />
          </div>

          {/* Screen 7 bottom action bar when an item is selected, else Approve and export */}
          {isRendering ? (
            <div className="bg-[#171525] border border-[#2C2845] rounded-2xl p-4 space-y-2.5">
              <div className="flex items-center justify-between text-xs">
                <span className="text-[#F4F3FA]">Rendering again...</span>
                <span className="text-[#9895AD] tabular-nums">
                  {Math.round(renderState.progress * 100)}%
                </span>
              </div>
              <div className="h-1.5 w-full bg-[#1F1C33] rounded-full overflow-hidden">
                <div
                  className="h-full bg-[#8B7BFF] transition-all duration-150 rounded-full"
                  style={{ width: `${Math.round(renderState.progress * 100)}%` }}
                />
              </div>
              <button
                type="button"
                onClick={onCancelRender}
                className="text-xs font-medium text-[#EF4444]"
              >
                Cancel
              </button>
            </div>
          ) : selectedItem ? (
            <div className="space-y-2 pt-1">
              <div className="grid grid-cols-6 gap-1.5">
                <button
                  type="button"
                  onClick={() => handleRequestReplace(selectedItem)}
                  className="min-h-[42px] px-1 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] text-[11px] font-medium text-[#F4F3FA] truncate"
                >
                  Replace
                </button>
                <button
                  type="button"
                  onClick={() =>
                    setActiveTool(
                      selectedItem.category === 'b_roll'
                        ? 'media'
                        : selectedItem.category === 'captions'
                          ? 'text'
                          : 'motion'
                    )
                  }
                  className="min-h-[42px] px-1 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] text-[11px] font-medium text-[#F4F3FA] truncate"
                >
                  Anim
                </button>
                <button
                  type="button"
                  onClick={() =>
                    setActiveTool(
                      selectedItem.category === 'b_roll'
                        ? 'media'
                        : selectedItem.category === 'captions'
                          ? 'text'
                          : 'motion'
                    )
                  }
                  className="min-h-[42px] px-1 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] text-[11px] font-medium text-[#F4F3FA] truncate"
                >
                  Look
                </button>
                <button
                  type="button"
                  disabled={selectedItem.isDurationLocked}
                  onClick={() =>
                    void commitPlanEdit(splitPlanItemAtTime(planText, selectedItem, playheadSec))
                  }
                  className="min-h-[42px] px-1 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] disabled:opacity-35 text-[11px] font-medium text-[#F4F3FA] truncate"
                >
                  Split
                </button>
                <button
                  type="button"
                  onClick={() => void commitPlanEdit(duplicatePlanItem(planText, selectedItem))}
                  className="min-h-[42px] px-1 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] text-[11px] font-medium text-[#F4F3FA] truncate"
                >
                  Dup
                </button>
                <button
                  type="button"
                  onClick={() => setPendingDeleteItem(selectedItem)}
                  className="min-h-[42px] px-1 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#EF4444]/60 text-[11px] font-medium text-[#EF4444] truncate"
                >
                  Delete
                </button>
              </div>
              {canRestoreSelected && (
                <button
                  type="button"
                  onClick={() => void handleRestoreOriginal(selectedItem)}
                  className="w-full text-xs font-medium text-[#A89BFF] py-1 hover:underline"
                >
                  Restore original
                </button>
              )}
            </div>
          ) : (
            <div className="space-y-2 pt-1">
              {hasPendingChanges && (
                <button
                  type="button"
                  onClick={onRenderAgain}
                  className="w-full min-h-[46px] px-5 py-2.5 rounded-2xl bg-[#171525] border border-[#8B7BFF] text-sm font-semibold text-[#A89BFF] hover:bg-[#1F1C33] transition-colors"
                >
                  Render again
                </button>
              )}

              <button
                type="button"
                onClick={() => void handleApproveExportClick()}
                className="w-full min-h-[52px] px-5 py-3 rounded-2xl director-cta text-sm font-semibold transition-all"
              >
                Approve and export
              </button>
            </div>
          )}

          {exportNotice && <p className="text-xs text-center text-[#3DD6B5]">{exportNotice}</p>}
        </>
      )}

      {/* Video Trimmer Modal for replaced video assets */}
      {trimmerTarget && (
        <VideoTrimmerModal
          planAsset={trimmerTarget.planAsset}
          libraryAsset={trimmerTarget.libraryAsset}
          initialTrimStart={record.assetTrims?.[trimmerTarget.planAsset.id] ?? 0}
          onSave={async (trimStartSec) => {
            await onUpdateAssetTrim(trimmerTarget.planAsset.id, trimStartSec);
            setTrimmerTarget(null);
            setHasPendingChanges(true);
          }}
          onClose={() => setTrimmerTarget(null)}
        />
      )}

      {/* Caption line editor modal */}
      {editingCaption && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 backdrop-blur-sm p-4"
          role="dialog"
          aria-modal="true"
        >
          <div className="w-full max-w-sm bg-[#171525] border border-[#2C2845] rounded-2xl p-5 shadow-2xl space-y-4">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-semibold text-[#F4F3FA]">Edit caption</h2>
              <button
                type="button"
                onClick={() => setEditingCaption(null)}
                className="text-[#9895AD] hover:text-[#F4F3FA]"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <textarea
              value={captionDraftWords}
              onChange={(e) => setCaptionDraftWords(e.target.value)}
              rows={3}
              className="w-full rounded-xl bg-[#0B0A14] border border-[#2C2845] px-3 py-2 text-sm text-[#F4F3FA] focus:outline-none focus:border-[#8B7BFF]"
            />
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="block text-[11px] text-[#9895AD] mb-1">Start (s)</label>
                <input
                  type="text"
                  value={captionDraftStart}
                  onChange={(e) => setCaptionDraftStart(e.target.value)}
                  className="w-full min-h-[42px] rounded-xl bg-[#0B0A14] border border-[#2C2845] px-3 text-sm text-[#F4F3FA] tabular-nums focus:outline-none focus:border-[#8B7BFF]"
                />
              </div>
              <div>
                <label className="block text-[11px] text-[#9895AD] mb-1">End (s)</label>
                <input
                  type="text"
                  value={captionDraftEnd}
                  onChange={(e) => setCaptionDraftEnd(e.target.value)}
                  className="w-full min-h-[42px] rounded-xl bg-[#0B0A14] border border-[#2C2845] px-3 text-sm text-[#F4F3FA] tabular-nums focus:outline-none focus:border-[#8B7BFF]"
                />
              </div>
            </div>
            <div className="flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setEditingCaption(null)}
                className="min-h-[42px] px-4 rounded-xl text-xs font-medium text-[#9895AD] hover:text-[#F4F3FA]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => void handleSaveCaptionEdit()}
                className="min-h-[42px] px-5 rounded-xl text-xs font-semibold director-cta"
              >
                Save
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Delete confirm modal */}
      {pendingDeleteItem && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="alertdialog"
          aria-modal="true"
        >
          <div className="w-full max-w-xs bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
            <h2 className="text-base font-semibold text-[#F4F3FA]">Delete item?</h2>
            <p className="mt-2 text-xs text-[#9895AD]">
              Remove &ldquo;{pendingDeleteItem.label}&rdquo; from this plan?
            </p>
            <div className="mt-5 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setPendingDeleteItem(null)}
                className="min-h-[42px] px-4 rounded-xl text-xs font-medium text-[#9895AD] hover:text-[#F4F3FA]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  const next = deletePlanItem(planText, pendingDeleteItem);
                  setPendingDeleteItem(null);
                  setSelectedItemKey(null);
                  void commitPlanEdit(next);
                }}
                className="min-h-[42px] px-4 rounded-xl text-xs font-semibold bg-[#EF4444] text-white"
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
