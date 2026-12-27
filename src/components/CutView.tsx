import { useEffect, useMemo, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Pause, Play, Redo2, Scissors, Trash2, Undo2 } from 'lucide-react';
import type { CutSegment, WhisperModelId } from '../types/project';
import { formatTimecode, probeVideoFile } from '../storage/projectDb';
import { getSelectedWhisperModelId, setSelectedWhisperModelId } from '../storage/modelStore';
import { WHISPER_MODELS } from '../data/whisperModels';
import { exportCutSegments, extractAudioWaveform } from '../utils/cutExporter';

interface CutViewProps {
  sourceFile: File;
  onExit: () => void;
  onUseInNewVideo: (cutFile: File) => void;
}

interface CutUndoSnapshot {
  segments: CutSegment[];
  selectedSegmentId: string | null;
}

export function CutView({ sourceFile, onExit, onUseInNewVideo }: CutViewProps) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const trackRef = useRef<HTMLDivElement>(null);
  const exportAbortRef = useRef<AbortController | null>(null);
  const lastDragRef = useRef<{ x: number; timeMs: number } | null>(null);
  const lastSeekMsRef = useRef<number>(0);

  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const [segments, setSegments] = useState<CutSegment[]>([]);
  const [selectedSegmentId, setSelectedSegmentId] = useState<string | null>(null);
  const [undoStack, setUndoStack] = useState<CutUndoSnapshot[]>([]);
  const [redoStack, setRedoStack] = useState<CutUndoSnapshot[]>([]);
  const [waveformPeaks, setWaveformPeaks] = useState<number[]>([]);
  const [timelineSec, setTimelineSec] = useState(0);
  const [isPlaying, setIsPlaying] = useState(false);

  const [modelId, setModelId] = useState<WhisperModelId>(() => getSelectedWhisperModelId());
  const [isModelPickerOpen, setIsModelPickerOpen] = useState(false);

  const [isExporting, setIsExporting] = useState(false);
  const [exportProgress, setExportProgress] = useState(0);
  const [exportedCutFile, setExportedCutFile] = useState<File | null>(null);
  const [exportNotice, setExportNotice] = useState<string | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);
  const [showDiscardDialog, setShowDiscardDialog] = useState(false);

  const totalDurationSec = useMemo(
    () => segments.reduce((sum, seg) => sum + Math.max(0, seg.endSec - seg.startSec), 0),
    [segments]
  );

  useEffect(() => {
    const url = URL.createObjectURL(sourceFile);
    setVideoUrl(url);

    let active = true;
    void (async () => {
      const [probe, peaks] = await Promise.all([
        probeVideoFile(sourceFile),
        extractAudioWaveform(sourceFile),
      ]);
      if (!active) return;
      const dur = Math.max(0.5, probe.durationSeconds);
      const firstId = crypto.randomUUID();
      setSegments([{ id: firstId, startSec: 0, endSec: dur }]);
      setSelectedSegmentId(firstId);
      setWaveformPeaks(peaks);
      setTimelineSec(0);
    })();

    return () => {
      active = false;
      URL.revokeObjectURL(url);
      exportAbortRef.current?.abort();
    };
  }, [sourceFile]);

  useEffect(() => {
    if (timelineSec > totalDurationSec) {
      setTimelineSec(totalDurationSec);
    }
  }, [totalDurationSec, timelineSec]);

  const timelineToSource = (tSec: number): number => {
    let remaining = Math.max(0, Math.min(totalDurationSec, tSec));
    for (const seg of segments) {
      const dur = seg.endSec - seg.startSec;
      if (remaining <= dur) {
        return seg.startSec + remaining;
      }
      remaining -= dur;
    }
    return segments[segments.length - 1]?.endSec ?? 0;
  };

  const sourceToTimeline = (srcSec: number): number => {
    let acc = 0;
    for (const seg of segments) {
      if (srcSec >= seg.startSec - 0.03 && srcSec <= seg.endSec + 0.03) {
        return acc + Math.max(0, srcSec - seg.startSec);
      }
      acc += seg.endSec - seg.startSec;
    }
    return timelineSec;
  };

  const scrubTo = (targetTimelineSec: number, immediate: boolean) => {
    const clamped = Math.max(0, Math.min(totalDurationSec, targetTimelineSec));
    setTimelineSec(clamped);
    const now = performance.now();
    if (immediate || now - lastSeekMsRef.current >= 40) {
      lastSeekMsRef.current = now;
      const v = videoRef.current;
      if (v) {
        v.currentTime = timelineToSource(clamped);
      }
    }
  };

  const handleTimeUpdate = () => {
    const v = videoRef.current;
    if (!v || !isPlaying || segments.length === 0) return;
    const srcSec = v.currentTime;
    const idx = segments.findIndex(
      (s) => srcSec >= s.startSec - 0.04 && srcSec <= s.endSec + 0.04
    );
    if (idx >= 0) {
      const cur = segments[idx];
      if (srcSec >= cur.endSec - 0.04) {
        const next = segments[idx + 1];
        if (next) {
          v.currentTime = next.startSec;
        } else {
          v.pause();
          setIsPlaying(false);
          setTimelineSec(totalDurationSec);
        }
      } else {
        setTimelineSec(sourceToTimeline(srcSec));
      }
    }
  };

  const handleTogglePlay = () => {
    const v = videoRef.current;
    if (!v || segments.length === 0) return;
    if (v.paused) {
      if (timelineSec >= totalDurationSec - 0.05) {
        scrubTo(0, true);
      }
      void v.play();
      setIsPlaying(true);
    } else {
      v.pause();
      setIsPlaying(false);
    }
  };

  const handlePointerDownTrack = (e: React.PointerEvent<HTMLDivElement>) => {
    const rect = trackRef.current?.getBoundingClientRect();
    if (!rect || rect.width <= 0) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    const v = videoRef.current;
    if (v && !v.paused) {
      v.pause();
      setIsPlaying(false);
    }
    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    const targetSec = ratio * totalDurationSec;
    scrubTo(targetSec, true);

    let acc = 0;
    for (const seg of segments) {
      const dur = seg.endSec - seg.startSec;
      if (targetSec >= acc && targetSec <= acc + dur) {
        setSelectedSegmentId(seg.id);
        break;
      }
      acc += dur;
    }

    lastDragRef.current = { x: e.clientX, timeMs: performance.now() };
  };

  const handlePointerMoveTrack = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!lastDragRef.current) return;
    const rect = trackRef.current?.getBoundingClientRect();
    if (!rect || rect.width <= 0 || totalDurationSec <= 0) return;

    const now = performance.now();
    const dx = e.clientX - lastDragRef.current.x;
    const dtSec = Math.max(0.004, (now - lastDragRef.current.timeMs) / 1000);
    lastDragRef.current = { x: e.clientX, timeMs: now };

    const speedPxPerSec = Math.abs(dx) / dtSec;
    const speedNorm = Math.min(4.5, speedPxPerSec / 900);
    const accelMultiplier = 1 + speedNorm * speedNorm;
    const deltaSec = (dx / rect.width) * totalDurationSec * accelMultiplier;

    scrubTo(timelineSec + deltaSec, false);
  };

  const handlePointerUpTrack = () => {
    if (!lastDragRef.current) return;
    lastDragRef.current = null;
    scrubTo(timelineSec, true);
  };

  const handleSplit = () => {
    let acc = 0;
    const nextSegments: CutSegment[] = [];
    let nextSelected = selectedSegmentId;
    let didSplit = false;

    for (const seg of segments) {
      const dur = seg.endSec - seg.startSec;
      const segStartT = acc;
      const segEndT = acc + dur;
      if (!didSplit && timelineSec > segStartT + 0.08 && timelineSec < segEndT - 0.08) {
        const splitSrc = seg.startSec + (timelineSec - segStartT);
        const left: CutSegment = {
          id: crypto.randomUUID(),
          startSec: seg.startSec,
          endSec: splitSrc,
        };
        const right: CutSegment = {
          id: crypto.randomUUID(),
          startSec: splitSrc,
          endSec: seg.endSec,
        };
        nextSegments.push(left, right);
        nextSelected = right.id;
        didSplit = true;
      } else {
        nextSegments.push(seg);
      }
      acc = segEndT;
    }

    if (!didSplit) return;
    setUndoStack((prev) => [...prev, { segments, selectedSegmentId }]);
    setRedoStack([]);
    setSegments(nextSegments);
    setSelectedSegmentId(nextSelected);
    setExportedCutFile(null);
    setExportNotice(null);
  };

  const handleDelete = () => {
    if (segments.length <= 1 || !selectedSegmentId) return;
    const remaining = segments.filter((s) => s.id !== selectedSegmentId);
    if (remaining.length === 0) return;

    setUndoStack((prev) => [...prev, { segments, selectedSegmentId }]);
    setRedoStack([]);
    setSegments(remaining);
    setSelectedSegmentId(remaining[0].id);
    setExportedCutFile(null);
    setExportNotice(null);
  };

  const handleUndo = () => {
    const prev = undoStack[undoStack.length - 1];
    if (!prev) return;
    setUndoStack((s) => s.slice(0, -1));
    setRedoStack((r) => [...r, { segments, selectedSegmentId }]);
    setSegments(prev.segments);
    setSelectedSegmentId(prev.selectedSegmentId);
    setExportedCutFile(null);
    setExportNotice(null);
  };

  const handleRedo = () => {
    const next = redoStack[redoStack.length - 1];
    if (!next) return;
    setRedoStack((r) => r.slice(0, -1));
    setUndoStack((s) => [...s, { segments, selectedSegmentId }]);
    setSegments(next.segments);
    setSelectedSegmentId(next.selectedSegmentId);
    setExportedCutFile(null);
    setExportNotice(null);
  };

  const handleExport = async () => {
    if (isExporting || segments.length === 0) return;
    const v = videoRef.current;
    if (v && !v.paused) {
      v.pause();
      setIsPlaying(false);
    }

    exportAbortRef.current?.abort();
    const controller = new AbortController();
    exportAbortRef.current = controller;

    setIsExporting(true);
    setExportProgress(0);
    setExportError(null);
    setExportNotice(null);

    try {
      const { file, blob } = await exportCutSegments({
        sourceFile,
        segments,
        signal: controller.signal,
        onProgress: setExportProgress,
      });

      const url = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = file.name;
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 4000);

      setExportedCutFile(file);
      setExportNotice(`Saved ${file.name} to gallery downloads`);
    } catch (err) {
      if (err instanceof DOMException && err.name === 'AbortError') {
        setExportNotice('Export cancelled');
      } else {
        setExportError(err instanceof Error ? err.message : 'Cut export failed.');
      }
    } finally {
      setIsExporting(false);
    }
  };

  const playheadPercent =
    totalDurationSec > 0 ? Math.max(0, Math.min(100, (timelineSec / totalDurationSec) * 100)) : 0;

  return (
    <div className="space-y-4 max-w-2xl mx-auto">
      <div className="flex items-center justify-between gap-4">
        <div className="flex items-center gap-2 min-w-0">
          <button
            type="button"
            disabled={isExporting}
            onClick={() => setShowDiscardDialog(true)}
            aria-label="Back"
            className="min-h-[40px] min-w-[36px] -ml-2 flex items-center justify-center rounded-xl text-[#F4F3FA] hover:bg-[#171525] transition-colors shrink-0"
          >
            <ChevronLeft className="w-6 h-6" strokeWidth={2} />
          </button>
          <h1 className="text-lg font-semibold text-[#F4F3FA] truncate">Cut</h1>
        </div>

        <button
          type="button"
          disabled={isExporting || segments.length === 0}
          onClick={() => void handleExport()}
          className="min-h-[40px] px-3 py-1.5 rounded-xl text-sm font-semibold text-[#A89BFF] hover:bg-[#171525] disabled:opacity-40 transition-colors whitespace-nowrap shrink-0"
        >
          Export
        </button>
      </div>

      {/* Large preview */}
      <div
        onClick={handleTogglePlay}
        className="relative w-full aspect-video max-h-[420px] director-preview-stage border border-[#2C2845] rounded-[28px] overflow-hidden flex items-center justify-center cursor-pointer shadow-[0_24px_56px_-22px_rgba(0,0,0,0.85)]"
      >
        {videoUrl && (
          <video
            ref={videoRef}
            src={videoUrl}
            playsInline
            onTimeUpdate={handleTimeUpdate}
            className="w-full h-full object-contain bg-[#0B0A14]"
          />
        )}
        <div className="w-14 h-14 absolute rounded-full bg-[#0B0A14]/60 border border-white/15 backdrop-blur-sm flex items-center justify-center text-[#F4F3FA] pointer-events-none">
          {isPlaying ? <Pause className="w-6 h-6" /> : <Play className="w-6 h-6 ml-0.5" />}
        </div>
      </div>

      {/* Transport row matching PDF screen 4 */}
      <div className="flex items-center justify-between text-xs tabular-nums px-0.5">
        <span className="text-[#9895AD]">
          <span className="text-[#F4F3FA] font-medium">{formatTimecode(timelineSec)}</span>
          {' / '}
          {formatTimecode(totalDurationSec)}
        </span>

        <button
          type="button"
          onClick={handleTogglePlay}
          aria-label={isPlaying ? 'Pause' : 'Play'}
          className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-lg text-[#F4F3FA] hover:bg-[#171525]"
        >
          {isPlaying ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4 ml-0.5" />}
        </button>

        <div className="flex items-center gap-0.5">
          <button
            type="button"
            disabled={undoStack.length === 0 || isExporting}
            onClick={handleUndo}
            aria-label="Undo"
            className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-lg text-[#F4F3FA] disabled:opacity-35 hover:bg-[#171525] transition-colors"
          >
            <Undo2 className="w-4 h-4" />
          </button>
          <button
            type="button"
            disabled={redoStack.length === 0 || isExporting}
            onClick={handleRedo}
            aria-label="Redo"
            className="min-h-[36px] min-w-[36px] flex items-center justify-center rounded-lg text-[#F4F3FA] disabled:opacity-35 hover:bg-[#171525] transition-colors"
          >
            <Redo2 className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* Static track with mint-teal waveform and moving white line */}
      <div
        ref={trackRef}
        onPointerDown={handlePointerDownTrack}
        onPointerMove={handlePointerMoveTrack}
        onPointerUp={handlePointerUpTrack}
        onPointerCancel={handlePointerUpTrack}
        className="relative h-24 w-full bg-[#171525] border border-[#2C2845] rounded-2xl overflow-hidden select-none touch-none cursor-ew-resize"
      >
        {/* Remaining segments strip (top half) */}
        <div className="absolute inset-x-0 top-0 h-12 flex border-b border-[#2C2845]/70">
          {segments.map((seg) => {
            const dur = seg.endSec - seg.startSec;
            const widthPct = totalDurationSec > 0 ? (dur / totalDurationSec) * 100 : 100;
            const isSelected = seg.id === selectedSegmentId;
            return (
              <div
                key={seg.id}
                style={{ width: `${widthPct}%` }}
                className={`h-full border-r border-[#0B0A14] transition-colors ${
                  isSelected
                    ? 'bg-gradient-to-b from-[#8B7BFF]/35 to-[#2D274E] border-t-2 border-t-[#A89BFF]'
                    : 'bg-gradient-to-b from-[#2A2644] to-[#1D1A33]'
                }`}
              />
            );
          })}
        </div>

        {/* Mint-teal audio waveform bars (bottom half) matching PDF Screen 4 */}
        <div className="absolute inset-x-1.5 bottom-2 h-8 flex items-end justify-between gap-[2px] pointer-events-none">
          {waveformPeaks.map((amp, i) => (
            <div
              key={i}
              style={{ height: `${Math.max(14, Math.round(amp * 100))}%` }}
              className="flex-1 bg-[#3DD6B5] rounded-t-sm opacity-90"
            />
          ))}
        </div>

        {/* Moving white playhead line */}
        <div
          style={{ left: `calc(${playheadPercent}% - 1px)` }}
          className="absolute top-0 bottom-0 w-0.5 bg-white shadow-[0_0_10px_rgba(255,255,255,0.7)] pointer-events-none"
        />
      </div>

      {/* Action chips matching PDF Screen 4 */}
      <div className="flex flex-wrap items-center gap-2">
        <button
          type="button"
          disabled={isExporting || totalDurationSec <= 0.2}
          onClick={handleSplit}
          className="min-h-[42px] px-3.5 py-2 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] disabled:opacity-40 text-xs font-medium text-[#F4F3FA] flex items-center justify-center gap-1.5"
        >
          <Scissors className="w-3.5 h-3.5 text-[#A89BFF]" />
          <span>Split</span>
        </button>

        <button
          type="button"
          disabled={isExporting || segments.length <= 1 || !selectedSegmentId}
          onClick={handleDelete}
          className="min-h-[42px] px-3.5 py-2 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#EF4444]/60 disabled:opacity-40 text-xs font-medium text-[#F4F3FA] hover:text-[#EF4444] flex items-center justify-center gap-1.5"
        >
          <Trash2 className="w-3.5 h-3.5" />
          <span>Delete</span>
        </button>

        <button
          type="button"
          onClick={() => setIsModelPickerOpen(true)}
          className="ml-auto min-h-[42px] px-3.5 py-2 rounded-xl bg-[#171525] border border-[#2C2845] hover:border-[#8B7BFF] text-xs font-medium text-[#F4F3FA] flex items-center gap-1 whitespace-nowrap"
        >
          <span className="text-[#9895AD]">Model:</span>
          <span className="text-[#A89BFF]">{modelId.replace('.en', '')}</span>
          <ChevronRight className="w-3.5 h-3.5 text-[#9895AD]" />
        </button>
      </div>

      {isExporting && (
        <div className="bg-[#171525] border border-[#2C2845] rounded-2xl p-4 space-y-2.5">
          <div className="flex items-center justify-between text-xs">
            <span className="text-[#F4F3FA]">Exporting cut...</span>
            <span className="text-[#9895AD] tabular-nums">{Math.round(exportProgress * 100)}%</span>
          </div>
          <div className="h-1.5 w-full bg-[#1F1C33] rounded-full overflow-hidden">
            <div
              className="h-full bg-[#8B7BFF] rounded-full transition-all duration-150"
              style={{ width: `${Math.round(exportProgress * 100)}%` }}
            />
          </div>
          <button
            type="button"
            onClick={() => exportAbortRef.current?.abort()}
            className="text-xs text-[#EF4444] font-medium"
          >
            Cancel
          </button>
        </div>
      )}

      {exportNotice && <p className="text-xs text-[#3DD6B5]">{exportNotice}</p>}
      {exportError && <p className="text-xs text-[#EF4444]">{exportError}</p>}

      {exportedCutFile && (
        <button
          type="button"
          onClick={() => onUseInNewVideo(exportedCutFile)}
          className="w-full min-h-[50px] px-5 py-3 rounded-2xl director-cta text-sm font-semibold transition-all"
        >
          Use in New video
        </button>
      )}

      {showDiscardDialog && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="alertdialog"
          aria-modal="true"
        >
          <div className="w-full max-w-sm bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
            <h2 className="text-base font-semibold text-[#F4F3FA]">Discard cuts?</h2>
            <p className="mt-2 text-sm text-[#9895AD]">
              Unsaved cuts on this clip will be lost if you exit.
            </p>
            <div className="mt-5 flex items-center justify-end gap-3">
              <button
                type="button"
                onClick={() => setShowDiscardDialog(false)}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33]"
              >
                Keep editing
              </button>
              <button
                type="button"
                onClick={onExit}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-semibold bg-[#EF4444] text-white hover:bg-[#F87171]"
              >
                Discard
              </button>
            </div>
          </div>
        </div>
      )}
      {isModelPickerOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="dialog"
          aria-modal="true"
        >
          <div className="w-full max-w-xs bg-[#171525] border border-[#2C2845] rounded-2xl p-5 shadow-2xl space-y-2">
            <h2 className="text-sm font-semibold text-[#F4F3FA] pb-1">Transcription model</h2>
            {WHISPER_MODELS.map((spec) => {
              const active = spec.id === modelId;
              return (
                <button
                  key={spec.id}
                  type="button"
                  onClick={() => {
                    setSelectedWhisperModelId(spec.id);
                    setModelId(spec.id);
                    setIsModelPickerOpen(false);
                  }}
                  className={`w-full min-h-[44px] px-3.5 py-2.5 rounded-xl border text-left flex items-center justify-between text-xs transition-colors ${
                    active
                      ? 'bg-[#8B7BFF]/20 border-[#8B7BFF] text-[#F4F3FA] font-semibold'
                      : 'bg-[#1F1C33] border-[#2C2845] text-[#F4F3FA] hover:border-[#3E3861]'
                  }`}
                >
                  <span>{spec.displayName}</span>
                  <span className="text-[11px] text-[#9895AD] tabular-nums">{spec.approxSizeLabel}</span>
                </button>
              );
            })}
            <button
              type="button"
              onClick={() => setIsModelPickerOpen(false)}
              className="w-full min-h-[40px] mt-1 text-xs font-medium text-[#9895AD] hover:text-[#F4F3FA]"
            >
              Close
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
