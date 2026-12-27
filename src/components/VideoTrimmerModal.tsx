import { useEffect, useRef, useState } from 'react';
import { X } from 'lucide-react';
import type { LibraryAssetRecord, PlanAsset } from '../types/project';

interface VideoTrimmerModalProps {
  planAsset: PlanAsset;
  libraryAsset: LibraryAssetRecord;
  initialTrimStart: number;
  onSave: (trimStartSec: number) => void;
  onClose: () => void;
}

export function VideoTrimmerModal({
  planAsset,
  libraryAsset,
  initialTrimStart,
  onSave,
  onClose,
}: VideoTrimmerModalProps) {
  const neededLength = Math.max(0.1, planAsset.endSec - planAsset.startSec);
  const maxStart = Math.max(0, libraryAsset.durationSeconds - neededLength);
  const [trimStart, setTrimStart] = useState(() =>
    Math.min(maxStart, Math.max(0, initialTrimStart))
  );
  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const videoRef = useRef<HTMLVideoElement>(null);

  useEffect(() => {
    const url = URL.createObjectURL(libraryAsset.blob);
    setVideoUrl(url);
    return () => {
      URL.revokeObjectURL(url);
    };
  }, [libraryAsset]);

  useEffect(() => {
    const video = videoRef.current;
    if (!video || !videoUrl) return;

    video.currentTime = trimStart;
    void video.play().catch(() => undefined);

    const endLimit = trimStart + neededLength;
    const handleTimeUpdate = () => {
      if (video.currentTime >= endLimit || video.currentTime < trimStart) {
        video.currentTime = trimStart;
      }
    };

    video.addEventListener('timeupdate', handleTimeUpdate);
    return () => {
      video.removeEventListener('timeupdate', handleTimeUpdate);
    };
  }, [trimStart, neededLength, videoUrl]);

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 backdrop-blur-sm p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="trimmer-heading"
    >
      <div className="w-full max-w-md bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 id="trimmer-heading" className="text-base font-semibold text-[#F4F3FA]">
              Trim {planAsset.description}
            </h2>
            <p className="mt-1 text-xs text-[#9895AD] tabular-nums">
              Locked length: {neededLength.toFixed(2)}s · Clip duration: {libraryAsset.durationSeconds.toFixed(2)}s
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close trimmer"
            className="min-h-[40px] min-w-[40px] -mr-2 -mt-2 flex items-center justify-center rounded-xl text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33]"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        <div className="mt-4 aspect-video bg-[#0B0A14] border border-[#2C2845] rounded-xl overflow-hidden flex items-center justify-center">
          {videoUrl && (
            <video
              ref={videoRef}
              src={videoUrl}
              muted
              playsInline
              className="w-full h-full object-contain"
            />
          )}
        </div>

        <div className="mt-4 space-y-2">
          <div className="flex items-center justify-between text-xs tabular-nums">
            <span className="text-[#A89BFF] font-medium">
              Window: {trimStart.toFixed(2)}s – {(trimStart + neededLength).toFixed(2)}s
            </span>
            <span className="text-[#6E6B84]">Slide to adjust</span>
          </div>

          <input
            type="range"
            min={0}
            max={Math.max(0.01, maxStart)}
            step={0.05}
            disabled={maxStart <= 0}
            value={trimStart}
            onChange={(e) => setTrimStart(Number(e.target.value))}
            className="w-full accent-[#8B7BFF] cursor-pointer"
          />
        </div>

        <div className="mt-5 flex items-center justify-end gap-3">
          <button
            type="button"
            onClick={onClose}
            className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33]"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={() => onSave(trimStart)}
            className="min-h-[44px] px-5 py-2 rounded-xl text-sm font-semibold director-cta"
          >
            Save trim
          </button>
        </div>
      </div>
    </div>
  );
}
