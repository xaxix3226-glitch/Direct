import { useState } from 'react';
import { Check, Copy, X } from 'lucide-react';
import { ANDROID_SOURCE_FILES } from '../data/androidSources';

interface AndroidSourceModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export function AndroidSourceModal({ isOpen, onClose }: AndroidSourceModalProps) {
  const [selectedIndex, setSelectedIndex] = useState(0);
  const [copied, setCopied] = useState(false);

  if (!isOpen) return null;

  const activeFile = ANDROID_SOURCE_FILES[selectedIndex] ?? ANDROID_SOURCE_FILES[0];

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // Ignore clipboard permission errors
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 backdrop-blur-sm p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="android-source-heading"
    >
      <div className="w-full max-w-5xl h-[82vh] bg-[#171525] border border-[#2C2845] rounded-2xl flex flex-col overflow-hidden shadow-2xl">
        <div className="px-5 py-4 border-b border-[#2C2845] flex items-center justify-between gap-4">
          <div className="min-w-0">
            <h2 id="android-source-heading" className="text-base font-semibold text-[#F4F3FA]">
              Native Android Source (Kotlin &amp; Jetpack Compose)
            </h2>
            <p className="text-xs text-[#9895AD] truncate mt-0.5">{activeFile.path}</p>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={handleCopy}
              className="min-h-[40px] px-3.5 py-2 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-xs font-medium text-[#F4F3FA] hover:border-[#8B7BFF] transition-colors flex items-center gap-1.5 whitespace-nowrap"
            >
              {copied ? <Check className="w-3.5 h-3.5 text-[#3DD6B5]" /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copied ? 'Copied' : 'Copy file'}</span>
            </button>
            <button
              type="button"
              onClick={onClose}
              aria-label="Close source viewer"
              className="min-h-[40px] min-w-[40px] flex items-center justify-center rounded-xl text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33] transition-colors"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        <div className="flex-1 min-h-0 grid grid-cols-1 md:grid-cols-12">
          <aside className="md:col-span-4 border-b md:border-b-0 md:border-r border-[#2C2845] overflow-y-auto p-2 bg-[#0B0A14]/65">
            {ANDROID_SOURCE_FILES.map((file, index) => {
              const isSelected = index === selectedIndex;
              return (
                <button
                  key={file.path}
                  type="button"
                  onClick={() => {
                    setSelectedIndex(index);
                    setCopied(false);
                  }}
                  className={`w-full min-h-[44px] px-3 py-2 rounded-xl text-left text-sm transition-colors flex flex-col justify-center ${
                    isSelected
                      ? 'bg-[#1F1C33] text-[#F4F3FA] font-medium'
                      : 'text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#171525]'
                  }`}
                >
                  <span className="truncate">{file.label}</span>
                  <span className="text-[11px] font-mono text-[#6E6B84] truncate">
                    {file.path}
                  </span>
                </button>
              );
            })}
          </aside>

          <div className="md:col-span-8 overflow-auto bg-[#0B0A14] p-4">
            <pre className="text-xs font-mono leading-relaxed text-[#D8D5EB] whitespace-pre">
              {activeFile.content}
            </pre>
          </div>
        </div>
      </div>
    </div>
  );
}
