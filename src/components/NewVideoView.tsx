import { useEffect, useRef, useState } from 'react';
import {
  Check,
  ChevronLeft,
  ChevronRight,
  Copy,
  Pause,
  Play,
} from 'lucide-react';
import type { LibraryAssetRecord, ParsedAssPlan, PlanCheckReport } from '../types/project';
import { formatPlanCheckForCopy } from '../utils/assParser';

export interface RenderUiState {
  phase: 'idle' | 'running' | 'succeeded' | 'failed' | 'cancelled';
  progress: number;
  exportedBlob: Blob | null;
  exportedFileName: string | null;
  fullLog: string;
}

interface NewVideoViewProps {
  videoFile: File | null;
  planFile: File | null;
  parsedPlan: ParsedAssPlan | null;
  planCheckReport?: PlanCheckReport | null;
  libraryMap: Record<string, LibraryAssetRecord>;
  renderState: RenderUiState;
  scheduledAtMillis: number | null;
  errorMessage: string | null;
  onBack: () => void;
  onVideoPicked: (file: File) => void;
  onPlanPicked: (file: File) => void;
  onOpenAssets: () => void;
  onRunNow: () => void;
  onSchedule: (triggerAtMillis: number) => void;
  onCancelRender: () => void;
  onOpenFinished: () => void;
}

export function NewVideoView({
  videoFile,
  planFile,
  parsedPlan,
  planCheckReport = null,
  libraryMap,
  renderState,
  scheduledAtMillis,
  errorMessage,
  onBack,
  onVideoPicked,
  onPlanPicked,
  onOpenAssets,
  onRunNow,
  onSchedule,
  onCancelRender,
  onOpenFinished,
}: NewVideoViewProps) {
  const videoInputRef = useRef<HTMLInputElement>(null);
  const planInputRef = useRef<HTMLInputElement>(null);
  const previewVideoRef = useRef<HTMLVideoElement>(null);

  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const [isPlaying, setIsPlaying] = useState(false);
  const [isScheduleOpen, setIsScheduleOpen] = useState(false);
  const [scheduleInput, setScheduleInput] = useState(() => {
    const d = new Date(Date.now() + 10 * 60 * 1000);
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(
      d.getHours()
    )}:${pad(d.getMinutes())}`;
  });
  const [copiedLog, setCopiedLog] = useState(false);
  const [copiedPlanCheck, setCopiedPlanCheck] = useState(false);
  const [elapsedSec, setElapsedSec] = useState(0);

  useEffect(() => {
    if (!videoFile) {
      setPreviewUrl(null);
      setIsPlaying(false);
      return;
    }
    const url = URL.createObjectURL(videoFile);
    setPreviewUrl(url);
    setIsPlaying(false);
    return () => {
      URL.revokeObjectURL(url);
    };
  }, [videoFile]);

  const isRendering = renderState.phase === 'running';

  useEffect(() => {
    if (!isRendering) {
      setElapsedSec(0);
      return;
    }
    const started = Date.now();
    const timer = window.setInterval(() => {
      setElapsedSec(Math.floor((Date.now() - started) / 1000));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [isRendering]);

  const formatElapsed = (sec: number) => {
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return m > 0 ? `${m} min ${s} s elapsed` : `${s} s elapsed`;
  };
  const hasPlanErrors = Boolean(planCheckReport?.hasErrors);
  const isReady = Boolean(videoFile && parsedPlan && !hasPlanErrors);
  const uniqueSfxIds = parsedPlan
    ? Array.from(new Set(parsedPlan.sfxEvents.map((s) => s.id)))
    : [];
  const totalRequiredAssets = parsedPlan ? parsedPlan.assets.length + uniqueSfxIds.length : 0;
  const addedCount = parsedPlan
    ? parsedPlan.assets.filter((a) => Boolean(libraryMap[a.id])).length +
      uniqueSfxIds.filter((id) => Boolean(libraryMap[id])).length
    : 0;

  const handlePreviewAreaClick = () => {
    if (isRendering) return;
    if (!videoFile) {
      videoInputRef.current?.click();
      return;
    }
    const v = previewVideoRef.current;
    if (!v) return;
    if (v.paused) {
      void v.play();
      setIsPlaying(true);
    } else {
      v.pause();
      setIsPlaying(false);
    }
  };

  const handleCopyLog = async () => {
    try {
      await navigator.clipboard.writeText(renderState.fullLog);
      setCopiedLog(true);
      window.setTimeout(() => setCopiedLog(false), 1800);
    } catch {
      // Ignore clipboard failures
    }
  };

  const handleCopyPlanCheck = async () => {
    if (!planCheckReport) return;
    try {
      await navigator.clipboard.writeText(formatPlanCheckForCopy(planCheckReport));
      setCopiedPlanCheck(true);
      window.setTimeout(() => setCopiedPlanCheck(false), 1800);
    } catch {
      // Ignore clipboard failures
    }
  };

  return (
    <div className="space-y-6 max-w-md mx-auto">
      <input
        ref={videoInputRef}
        type="file"
        accept="video/*"
        onChange={(e) => {
          const picked = e.target.files?.[0];
          if (picked) onVideoPicked(picked);
        }}
        className="hidden"
      />
      <input
        ref={planInputRef}
        type="file"
        accept=".ass"
        onChange={(e) => {
          const picked = e.target.files?.[0];
          if (picked) onPlanPicked(picked);
          e.target.value = '';
        }}
        className="hidden"
      />

      <div className="flex items-center gap-2">
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to projects"
          className="min-h-[40px] min-w-[36px] -ml-2 flex items-center justify-center rounded-xl text-[#F4F3FA] hover:bg-[#171525] transition-colors"
        >
          <ChevronLeft className="w-6 h-6" strokeWidth={2} />
        </button>
        <h1 className="text-lg font-semibold text-[#F4F3FA]">
          {isRendering ? 'Rendering' : 'New video'}
        </h1>
      </div>

      <div
        onClick={handlePreviewAreaClick}
        role="button"
        tabIndex={0}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            handlePreviewAreaClick();
          }
        }}
        className="relative w-full max-w-[300px] mx-auto aspect-[9/16] director-preview-stage border border-[#2C2845] hover:border-[#8B7BFF]/60 rounded-[28px] overflow-hidden flex items-center justify-center cursor-pointer transition-colors shadow-[0_24px_56px_-22px_rgba(0,0,0,0.85)]"
      >
        {previewUrl ? (
          <>
            <video
              ref={previewVideoRef}
              src={previewUrl}
              playsInline
              onEnded={() => setIsPlaying(false)}
              className="w-full h-full object-contain bg-[#0B0A14]"
            />
            <div className="absolute inset-0 flex items-center justify-center pointer-events-none">
              <div className="w-14 h-14 rounded-full bg-[#0B0A14]/60 border border-white/15 backdrop-blur-sm flex items-center justify-center text-[#F4F3FA]">
                {isPlaying ? <Pause className="w-6 h-6" /> : <Play className="w-6 h-6 ml-0.5" />}
              </div>
            </div>
            {!isRendering && (
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  videoInputRef.current?.click();
                }}
                className="absolute bottom-5 px-4 py-1.5 rounded-full bg-[#0B0A14]/70 border border-white/10 backdrop-blur-md text-xs font-medium text-[#F4F3FA] hover:border-[#8B7BFF] max-w-[85%] truncate"
              >
                {videoFile?.name}
              </button>
            )}
          </>
        ) : (
          <div className="flex flex-col items-center text-center px-6">
            <div className="w-14 h-14 rounded-full bg-white/8 border border-white/15 flex items-center justify-center text-[#F4F3FA]">
              <Play className="w-6 h-6 ml-0.5" />
            </div>
            <span className="mt-4 text-sm font-medium text-[#F4F3FA]">Tap to pick clip</span>
            <span className="mt-1 text-xs text-[#9895AD]">9:16 video preview</span>
          </div>
        )}
      </div>

      {isRendering ? (
        /* PDF Screen 5 Rendering state */
        <div className="space-y-3.5 pt-1 text-center">
          <div className="text-[48px] leading-none font-bold text-[#F4F3FA] tabular-nums tracking-tight">
            {Math.round(renderState.progress * 100)}%
          </div>
          <div className="h-1.5 w-full bg-[#2C2845] rounded-full overflow-hidden">
            <div
              className="h-full rounded-full transition-all duration-150"
              style={{
                width: `${Math.round(renderState.progress * 100)}%`,
                background: 'linear-gradient(90deg, #B4AAFF 0%, #8B7BFF 100%)',
              }}
            />
          </div>
          <p className="text-xs text-[#9895AD] tabular-nums">
            {renderState.progress < 0.35
              ? 'Cropping & framing'
              : renderState.progress < 0.78
                ? 'Drawing graphics'
                : 'Finalising video'}{' '}
            · {formatElapsed(elapsedSec)}
          </p>
          <div className="pt-1">
            <button
              type="button"
              onClick={onCancelRender}
              className="w-full min-h-[50px] rounded-2xl bg-[#171525]/50 border border-[#2C2845] text-sm font-semibold text-[#F4F3FA] hover:border-[#EF4444]/60 hover:text-[#EF4444] transition-colors"
            >
              Cancel
            </button>
          </div>
        </div>
      ) : (
        <>
          {/* PDF Screen 2 Plan row */}
          <button
            type="button"
            onClick={() => planInputRef.current?.click()}
            className={`w-full bg-[#171525] border rounded-2xl px-4 py-3.5 text-left transition-colors flex items-center justify-between gap-3 ${
              planFile ? 'border-[#8B7BFF]/50' : 'border-[#2C2845] hover:border-[#3E3861]'
            }`}
          >
            <div className="min-w-0">
              <div className="text-sm font-medium text-[#F4F3FA]">Plan</div>
              {parsedPlan && (
                <div className="mt-0.5 text-[11px] text-[#9895AD] tabular-nums truncate">
                  {parsedPlan.assets.length} assets · {parsedPlan.dialogueCount} captions ·{' '}
                  {parsedPlan.cropKeyframes.length} crop
                  {parsedPlan.zoomEffects.length > 0 ? ` · ${parsedPlan.zoomEffects.length} zoom` : ''}
                  {parsedPlan.flashEffects.length > 0 ? ` · ${parsedPlan.flashEffects.length} flash` : ''}
                  {parsedPlan.sfxEvents.length > 0 ? ` · ${parsedPlan.sfxEvents.length} sfx` : ''}
                </div>
              )}
            </div>
            <div className="flex items-center gap-1 min-w-0 shrink-0">
              <span
                className={`text-xs font-medium truncate max-w-[160px] ${
                  planFile ? 'text-[#A89BFF]' : 'text-[#9895AD]'
                }`}
              >
                {planFile ? planFile.name : 'Choose .ass'}
              </span>
              <ChevronRight className="w-4 h-4 text-[#A89BFF] shrink-0" />
            </div>
          </button>

          {parsedPlan && totalRequiredAssets > 0 && (
            <button
              type="button"
              onClick={onOpenAssets}
              className="w-full bg-[#171525] border border-[#2C2845] hover:border-[#3E3861] rounded-2xl px-4 py-3.5 flex items-center justify-between transition-colors"
            >
              <div className="text-left">
                <div className="text-sm font-medium text-[#F4F3FA]">Assets</div>
                <div className="text-xs text-[#9895AD] tabular-nums">
                  {addedCount} of {totalRequiredAssets} added
                </div>
              </div>
              <div className="flex items-center gap-1 text-xs font-medium text-[#A89BFF]">
                <span>Manage</span>
                <ChevronRight className="w-4 h-4" />
              </div>
            </button>
          )}

          {planCheckReport && planCheckReport.issues.length > 0 && (
            <div
              className={`bg-[#171525] border rounded-2xl p-4 space-y-3 ${
                planCheckReport.hasErrors ? 'border-[#EF4444]/60' : 'border-[#8B7BFF]/45'
              }`}
              role="region"
              aria-label="Plan check"
            >
              <div className="flex items-center justify-between gap-2">
                <span
                  className={`text-xs font-semibold tabular-nums ${
                    planCheckReport.hasErrors ? 'text-[#EF4444]' : 'text-[#A89BFF]'
                  }`}
                >
                  Plan check ·{' '}
                  {[
                    planCheckReport.errorCount > 0
                      ? `${planCheckReport.errorCount} error${planCheckReport.errorCount === 1 ? '' : 's'}`
                      : null,
                    planCheckReport.warningCount > 0
                      ? `${planCheckReport.warningCount} warning${planCheckReport.warningCount === 1 ? '' : 's'}`
                      : null,
                  ]
                    .filter(Boolean)
                    .join(' · ')}
                </span>
                <button
                  type="button"
                  onClick={() => void handleCopyPlanCheck()}
                  className="min-h-[36px] px-3 py-1.5 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-xs text-[#F4F3FA] flex items-center gap-1.5 shrink-0"
                >
                  {copiedPlanCheck ? (
                    <Check className="w-3.5 h-3.5 text-[#3DD6B5]" />
                  ) : (
                    <Copy className="w-3.5 h-3.5" />
                  )}
                  <span>{copiedPlanCheck ? 'Copied' : 'Copy'}</span>
                </button>
              </div>
              <ul className="space-y-2.5 max-h-64 overflow-auto pr-1">
                {planCheckReport.issues.map((issue, idx) => (
                  <li key={`${issue.lineNumber}-${idx}`} className="space-y-0.5">
                    <div
                      className={`text-xs leading-snug ${
                        issue.severity === 'error' ? 'text-[#EF4444]' : 'text-[#F4F3FA]'
                      }`}
                    >
                      <span className="font-semibold tabular-nums">
                        {issue.lineNumber > 0 ? `Line ${issue.lineNumber}` : 'Plan'}
                      </span>{' '}
                      · {issue.message}
                    </div>
                    {issue.rawLine && (
                      <pre className="text-[11px] font-mono text-[#9895AD] whitespace-pre-wrap break-words">
                        {issue.rawLine}
                      </pre>
                    )}
                  </li>
                ))}
              </ul>
            </div>
          )}

          {errorMessage && (
            <p className="text-sm text-[#EF4444]" role="alert">
              {errorMessage}
            </p>
          )}

          {scheduledAtMillis && (
            <p className="text-xs text-[#3DD6B5] tabular-nums">
              Scheduled for {new Date(scheduledAtMillis).toLocaleString()}
            </p>
          )}

          {renderState.phase === 'succeeded' && (
            <button
              type="button"
              onClick={onOpenFinished}
              className="w-full min-h-[48px] px-5 py-3 rounded-2xl director-cta text-sm font-semibold transition-colors"
            >
              Ready to review · Open Finished
            </button>
          )}

          {/* Side-by-side Schedule (left) & Run now (right) matching PDF Screen 2 */}
          <div className="grid grid-cols-2 gap-3 pt-1">
            <button
              type="button"
              disabled={!isReady}
              onClick={() => setIsScheduleOpen(true)}
              className="min-h-[50px] px-4 py-3 rounded-2xl bg-[#0B0A14]/60 border border-[#2C2845] hover:border-[#8B7BFF]/60 disabled:opacity-45 text-sm font-semibold text-[#F4F3FA] transition-colors flex items-center justify-center whitespace-nowrap"
            >
              Schedule
            </button>
            <button
              type="button"
              disabled={!isReady}
              onClick={onRunNow}
              className="min-h-[50px] px-5 py-3 rounded-2xl director-cta text-sm font-semibold transition-all"
            >
              Run now
            </button>
          </div>
        </>
      )}

      {renderState.phase === 'failed' && renderState.fullLog && (
        <div className="bg-[#171525] border border-[#EF4444]/60 rounded-2xl p-4 space-y-3">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-semibold text-[#EF4444]">
              Render failed · Log
            </span>
            <button
              type="button"
              onClick={() => void handleCopyLog()}
              className="min-h-[36px] px-3 py-1.5 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-xs text-[#F4F3FA] flex items-center gap-1.5"
            >
              {copiedLog ? (
                <Check className="w-3.5 h-3.5 text-[#3DD6B5]" />
              ) : (
                <Copy className="w-3.5 h-3.5" />
              )}
              <span>{copiedLog ? 'Copied' : 'Copy'}</span>
            </button>
          </div>
          <pre className="text-[11px] font-mono text-[#9895AD] whitespace-pre-wrap break-words max-h-60 overflow-auto">
            {renderState.fullLog}
          </pre>
        </div>
      )}

      {isScheduleOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="dialog"
          aria-modal="true"
        >
          <div className="w-full max-w-sm bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
            <h2 className="text-base font-semibold text-[#F4F3FA]">Schedule render</h2>
            <p className="mt-1 text-xs text-[#9895AD]">
              Pick the date and time to start rendering automatically.
            </p>
            <input
              type="datetime-local"
              value={scheduleInput}
              onChange={(e) => setScheduleInput(e.target.value)}
              className="mt-4 w-full min-h-[44px] rounded-xl bg-[#0B0A14] border border-[#2C2845] px-3.5 py-2 text-sm text-[#F4F3FA] focus:outline-none focus:border-[#8B7BFF]"
            />
            <div className="mt-5 flex items-center justify-end gap-3">
              <button
                type="button"
                onClick={() => setIsScheduleOpen(false)}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33]"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  const ts = new Date(scheduleInput).getTime();
                  if (!Number.isNaN(ts)) {
                    onSchedule(ts);
                    setIsScheduleOpen(false);
                  }
                }}
                className="min-h-[44px] px-5 py-2 rounded-xl text-sm font-semibold director-cta"
              >
                Schedule
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
