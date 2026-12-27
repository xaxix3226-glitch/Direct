import { useEffect, useState } from 'react';
import { ArrowLeft, Trash2 } from 'lucide-react';
import type { StoredProjectRecord } from '../types/project';
import { formatDate, formatFileSize } from '../storage/projectDb';

interface ProjectDetailProps {
  record: StoredProjectRecord;
  onBack: () => void;
  onRequestDelete: () => void;
}

export function ProjectDetail({ record, onBack, onRequestDelete }: ProjectDetailProps) {
  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const [exportedUrl, setExportedUrl] = useState<string | null>(null);

  useEffect(() => {
    const objectUrl = URL.createObjectURL(record.videoBlob);
    setVideoUrl(objectUrl);
    return () => {
      URL.revokeObjectURL(objectUrl);
    };
  }, [record]);

  useEffect(() => {
    if (!record.exportedVideoBlob) {
      setExportedUrl(null);
      return;
    }
    const url = URL.createObjectURL(record.exportedVideoBlob);
    setExportedUrl(url);
    return () => {
      URL.revokeObjectURL(url);
    };
  }, [record]);

  const previewLines = record.planText.split(/\r?\n/).slice(0, 80).join('\n');

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between gap-4">
        <div className="flex items-center gap-3 min-w-0">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back to projects"
            className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-xl bg-[#171525] border border-[#2C2845] text-[#F4F3FA] hover:bg-[#1F1C33] transition-colors shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="min-w-0">
            <h1 className="text-xl font-semibold text-[#F4F3FA] truncate">{record.title}</h1>
            <p className="text-xs text-[#9895AD] tabular-nums">
              Stored {formatDate(record.createdAtMillis)}
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onRequestDelete}
          className="min-h-[44px] px-4 py-2 rounded-xl bg-[#171525] border border-[#2C2845] text-sm font-medium text-[#EF4444] hover:bg-[#1F1C33] transition-colors flex items-center gap-2 whitespace-nowrap shrink-0"
        >
          <Trash2 className="w-4 h-4" />
          <span>Delete</span>
        </button>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        <div className="lg:col-span-6 space-y-4">
          {exportedUrl ? (
            <div className="bg-[#171525] border border-[#2C2845] rounded-2xl overflow-hidden">
              <div className="aspect-[9/16] max-h-[520px] mx-auto bg-[#0B0A14] flex items-center justify-center">
                <video
                  src={exportedUrl}
                  controls
                  playsInline
                  className="w-full h-full object-contain"
                />
              </div>
              <div className="px-5 py-3.5 border-t border-[#2C2845] text-xs text-[#3DD6B5] truncate">
                Exported · {record.exportedFileName}
              </div>
            </div>
          ) : (
            <div className="bg-[#171525] border border-[#2C2845] rounded-2xl overflow-hidden">
              <div className="aspect-video bg-[#0B0A14] flex items-center justify-center">
                {videoUrl ? (
                  <video
                    src={videoUrl}
                    controls
                    playsInline
                    className="w-full h-full object-contain"
                  />
                ) : (
                  <span className="text-sm text-[#6E6B84]">Loading stored video...</span>
                )}
              </div>
              <div className="px-5 py-4 border-t border-[#2C2845] flex flex-wrap items-center justify-between gap-2 text-sm">
                <span className="text-[#F4F3FA] font-medium truncate">{record.videoFileName}</span>
                <span className="text-[#9895AD] tabular-nums">
                  {formatFileSize(record.videoSizeBytes)}
                </span>
              </div>
            </div>
          )}
        </div>

        <div className="lg:col-span-6 bg-[#171525] border border-[#2C2845] rounded-2xl overflow-hidden">
          <div className="px-5 py-4 border-b border-[#2C2845] flex items-center justify-between gap-3">
            <div className="min-w-0">
              <div className="text-sm font-medium text-[#F4F3FA] truncate">
                {record.planFileName}
              </div>
              <div className="text-xs text-[#9895AD] tabular-nums mt-0.5">
                {formatFileSize(record.planSizeBytes)} · {record.planAssets.length} assets ·{' '}
                {record.planEventCount} captions
              </div>
            </div>
          </div>
          <pre className="p-4 text-xs font-mono leading-relaxed text-[#9895AD] overflow-auto max-h-[420px] whitespace-pre-wrap break-words">
            {previewLines || 'Empty .ass file'}
          </pre>
        </div>
      </div>
    </div>
  );
}
