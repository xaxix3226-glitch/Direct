import { useEffect, useMemo, useRef, useState } from 'react';
import { Check, ChevronLeft, Film, Image as ImageIcon, Volume2 } from 'lucide-react';
import type { LibraryAssetRecord, PlanAsset, SfxEvent } from '../types/project';
import { probeVideoFile, saveLibraryAsset } from '../storage/projectDb';
import { VideoTrimmerModal } from './VideoTrimmerModal';

interface AssetsViewProps {
  assets: PlanAsset[];
  sfxEvents: SfxEvent[];
  libraryMap: Record<string, LibraryAssetRecord>;
  assetTrims: Record<string, number>;
  onLibraryUpdated: (updated: LibraryAssetRecord) => void;
  onTrimSaved: (assetId: string, trimStartSec: number) => void;
  onBack: () => void;
  onContinue: () => void;
}

export function AssetsView({
  assets,
  sfxEvents,
  libraryMap,
  assetTrims,
  onLibraryUpdated,
  onTrimSaved,
  onBack,
  onContinue,
}: AssetsViewProps) {
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [activeTarget, setActiveTarget] = useState<PlanAsset | null>(null);
  const [trimmerTarget, setTrimmerTarget] = useState<{
    planAsset: PlanAsset;
    libraryAsset: LibraryAssetRecord;
  } | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [missingWarning, setMissingWarning] = useState<PlanAsset[] | null>(null);

  const [isAddSoundOpen, setIsAddSoundOpen] = useState(false);
  const [newSoundId, setNewSoundId] = useState('');

  const groupedSfx = useMemo(() => {
    const map = new Map<string, SfxEvent[]>();
    for (const sfx of sfxEvents) {
      const list = map.get(sfx.id) ?? [];
      list.push(sfx);
      map.set(sfx.id, list);
    }
    return map;
  }, [sfxEvents]);

  const sfxPlanAssets = useMemo<PlanAsset[]>(() => {
    const items: PlanAsset[] = [];
    groupedSfx.forEach((events, id) => {
      items.push({
        id,
        type: 'audio',
        description: id,
        startSec: Math.min(...events.map((e) => e.timeSec)),
        endSec: Math.max(...events.map((e) => e.timeSec)),
        placement: { kind: 'full' },
      });
    });
    return items;
  }, [groupedSfx]);

  const combinedAssets = useMemo(() => [...assets, ...sfxPlanAssets], [assets, sfxPlanAssets]);
  const addedCount = combinedAssets.filter((a) => Boolean(libraryMap[a.id])).length;

  const extraSounds = useMemo(() => {
    return Object.values(libraryMap)
      .filter((lib) => lib.type === 'audio' && !groupedSfx.has(lib.id))
      .sort((a, b) => a.id.localeCompare(b.id));
  }, [libraryMap, groupedSfx]);

  const [thumbUrls, setThumbUrls] = useState<Record<string, string>>({});
  useEffect(() => {
    const created: Record<string, string> = {};
    for (const asset of combinedAssets) {
      const lib = libraryMap[asset.id];
      if (lib && lib.type === 'image') {
        created[asset.id] = URL.createObjectURL(lib.blob);
      }
    }
    setThumbUrls(created);
    return () => {
      Object.values(created).forEach((u) => URL.revokeObjectURL(u));
    };
  }, [combinedAssets, libraryMap]);

  const triggerPick = (asset: PlanAsset) => {
    setActiveTarget(asset);
    setErrorMessage(null);
    if (fileInputRef.current) {
      fileInputRef.current.accept =
        asset.type === 'video' ? 'video/*' : asset.type === 'audio' ? 'audio/*' : 'image/*';
      fileInputRef.current.value = '';
      fileInputRef.current.click();
    }
  };

  const handleFilePicked = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    const target = activeTarget;
    setActiveTarget(null);
    if (!file || !target) return;

    try {
      if (target.type === 'video') {
        const probe = await probeVideoFile(file);
        const neededSec = target.endSec - target.startSec;
        if (probe.durationSeconds + 0.01 < neededSec) {
          setErrorMessage(
            `This video is too short (${probe.durationSeconds.toFixed(1)}s). "${target.description}" requires at least ${neededSec.toFixed(1)}s. Please pick another video.`
          );
          return;
        }
        const saved = await saveLibraryAsset({
          id: target.id,
          type: 'video',
          file,
          durationSeconds: probe.durationSeconds,
        });
        onLibraryUpdated(saved);
        setTrimmerTarget({ planAsset: target, libraryAsset: saved });
      } else if (target.type === 'audio') {
        const saved = await saveLibraryAsset({
          id: target.id,
          type: 'audio',
          file,
        });
        onLibraryUpdated(saved);
      } else {
        const saved = await saveLibraryAsset({
          id: target.id,
          type: 'image',
          file,
        });
        onLibraryUpdated(saved);
      }
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : 'Unable to save asset to library.');
    }
  };

  const handleOpenExistingTrimmer = (planAsset: PlanAsset) => {
    const lib = libraryMap[planAsset.id];
    if (!lib || lib.type !== 'video') return;
    const neededSec = planAsset.endSec - planAsset.startSec;
    if (lib.durationSeconds + 0.01 < neededSec) {
      setErrorMessage(
        `The stored video for "${planAsset.description}" is too short (${lib.durationSeconds.toFixed(1)}s, needs ${neededSec.toFixed(1)}s). Please replace it with a longer video.`
      );
      return;
    }
    setTrimmerTarget({ planAsset, libraryAsset: lib });
  };

  const handleContinueClick = () => {
    const missing = combinedAssets.filter((a) => !libraryMap[a.id]);
    if (missing.length > 0) {
      setMissingWarning(missing);
      return;
    }
    onContinue();
  };

  return (
    <div className="space-y-5 max-w-xl mx-auto">
      <input
        ref={fileInputRef}
        type="file"
        onChange={(e) => void handleFilePicked(e)}
        className="hidden"
      />

      <div className="flex items-center justify-between gap-4">
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back to New video"
            className="min-h-[40px] min-w-[36px] -ml-2 flex items-center justify-center rounded-xl text-[#F4F3FA] hover:bg-[#171525] transition-colors"
          >
            <ChevronLeft className="w-6 h-6" strokeWidth={2} />
          </button>
          <h1 className="text-lg font-semibold text-[#F4F3FA]">Assets</h1>
        </div>

        <span className="text-xs font-medium text-[#9895AD] tabular-nums">
          {addedCount} of {combinedAssets.length}
        </span>
      </div>

      <ol className="space-y-2.5">
        {combinedAssets.map((asset, index) => {
          const lib = libraryMap[asset.id];
          const trimStart = assetTrims[asset.id] ?? 0;
          const needed = asset.endSec - asset.startSec;
          const sfxSummary =
            asset.type === 'audio'
              ? groupedSfx
                  .get(asset.id)
                  ?.map((ev) => `${ev.timeSec.toFixed(1)}s (${Math.round(ev.volume * 100)}%)`)
                  .join(', ')
              : null;
          const placementLabel =
            asset.placement.kind === 'full'
              ? 'full'
              : `${asset.placement.x},${asset.placement.y},${asset.placement.width}`;

          return (
            <li
              key={`${asset.type}_${asset.id}_${index}`}
              className={`bg-[#171525] border rounded-2xl px-3.5 py-3 flex items-center justify-between gap-3 transition-colors ${
                lib ? 'border-[#8B7BFF]/40' : 'border-[#2C2845]'
              }`}
            >
              <div className="flex items-center gap-3 min-w-0">
                <span className="text-xs font-semibold text-[#A89BFF] w-4 text-center tabular-nums shrink-0">
                  {index + 1}
                </span>

                <div
                  className="w-11 h-11 rounded-xl border border-[#2C2845] flex items-center justify-center overflow-hidden shrink-0"
                  style={{
                    background: 'linear-gradient(145deg, #4B4378 0%, #242041 100%)',
                  }}
                >
                  {thumbUrls[asset.id] ? (
                    <img
                      src={thumbUrls[asset.id]}
                      alt={asset.description}
                      className="w-full h-full object-cover"
                    />
                  ) : asset.type === 'video' ? (
                    <Film className="w-4 h-4 text-[#E3DEFF]" />
                  ) : asset.type === 'audio' ? (
                    <Volume2 className="w-4 h-4 text-[#E3DEFF]" />
                  ) : (
                    <ImageIcon className="w-4 h-4 text-[#E3DEFF]" />
                  )}
                </div>

                <div className="min-w-0">
                  <div className="text-sm font-semibold text-[#F4F3FA] truncate">
                    {asset.description}
                  </div>
                  <div className="mt-0.5 text-[11px] text-[#9895AD] tabular-nums truncate">
                    {asset.type === 'audio' ? (
                      <>
                        Sound · {sfxSummary ?? `${asset.startSec.toFixed(1)}s`}
                      </>
                    ) : (
                      <>
                        {asset.type === 'video' ? 'Video' : 'Image'} ·{' '}
                        {asset.startSec.toFixed(1)}–{asset.endSec.toFixed(1)}s · {placementLabel}
                        {asset.animation && asset.animation !== 'none' ? ` · ${asset.animation}` : ''}
                      </>
                    )}
                  </div>
                  {lib && (
                    <div className="mt-0.5 text-[11px] text-[#3DD6B5] truncate tabular-nums">
                      {lib.originalFileName}
                      {asset.type === 'video'
                        ? ` · trim ${trimStart.toFixed(1)}–${(trimStart + needed).toFixed(1)}s`
                        : ''}
                    </div>
                  )}
                </div>
              </div>

              <div className="flex items-center gap-1.5 shrink-0">
                {lib && asset.type === 'video' && (
                  <button
                    type="button"
                    onClick={() => handleOpenExistingTrimmer(asset)}
                    className="min-h-[38px] px-2.5 py-1.5 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-[11px] font-medium text-[#F4F3FA] hover:border-[#8B7BFF] transition-colors"
                  >
                    Trim
                  </button>
                )}

                {lib ? (
                  <button
                    type="button"
                    onClick={() => triggerPick(asset)}
                    aria-label={`Replace ${asset.description}`}
                    className="min-h-[38px] px-2.5 py-1.5 rounded-xl bg-[#1F1C33] border border-[#2C2845] text-[11px] font-medium text-[#A89BFF] hover:border-[#8B7BFF] transition-colors flex items-center gap-1"
                  >
                    <Check className="w-3.5 h-3.5" />
                    <span className="hidden sm:inline">Replace</span>
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => triggerPick(asset)}
                    className="min-h-[38px] px-3.5 py-1.5 rounded-xl text-xs font-semibold text-[#A89BFF] hover:bg-[#1F1C33] transition-colors"
                  >
                    Add
                  </button>
                )}
              </div>
            </li>
          );
        })}
      </ol>

      {/* Sound library card for storing custom audio files */}
      <section className="bg-[#171525] border border-[#2C2845] rounded-2xl p-4 space-y-3">
        <div className="flex items-center justify-between gap-4">
          <div className="flex items-center gap-2.5 min-w-0">
            <Volume2 className="w-4 h-4 text-[#A89BFF] shrink-0" />
            <div className="min-w-0">
              <h2 className="text-sm font-semibold text-[#F4F3FA]">Sound library</h2>
              <p className="text-xs text-[#9895AD]">
                Store audio files for ; sfx: cues
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={() => {
              setNewSoundId('');
              setIsAddSoundOpen(true);
            }}
            className="min-h-[40px] px-3.5 py-2 rounded-xl bg-[#1F1C33] border border-[#2C2845] hover:border-[#8B7BFF] text-xs font-semibold text-[#A89BFF] transition-colors whitespace-nowrap shrink-0"
          >
            Add sound
          </button>
        </div>

        {extraSounds.length > 0 && (
          <ul className="divide-y divide-[#2C2845] border-t border-[#2C2845]">
            {extraSounds.map((sound) => (
              <li key={sound.id} className="flex items-center justify-between gap-3 py-2.5">
                <div className="min-w-0">
                  <div className="text-xs font-medium text-[#F4F3FA] truncate">{sound.id}</div>
                  <div className="text-[11px] text-[#3DD6B5] truncate">
                    {sound.originalFileName}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() =>
                    triggerPick({
                      id: sound.id,
                      type: 'audio',
                      description: sound.id,
                      startSec: 0,
                      endSec: 0,
                      placement: { kind: 'full' },
                    })
                  }
                  className="min-h-[36px] px-3 py-1.5 rounded-xl bg-[#1F1C33] border border-[#2C2845] hover:border-[#8B7BFF] text-[11px] font-medium text-[#F4F3FA] shrink-0"
                >
                  Replace
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      <div className="pt-2">
        <button
          type="button"
          onClick={handleContinueClick}
          className="w-full min-h-[52px] px-6 py-3 rounded-2xl director-cta text-sm font-semibold transition-all"
        >
          Continue
        </button>
      </div>

      {isAddSoundOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="dialog"
          aria-modal="true"
        >
          <div className="w-full max-w-sm bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl space-y-4">
            <div>
              <h2 className="text-base font-semibold text-[#F4F3FA]">Add sound to library</h2>
              <p className="mt-1 text-xs text-[#9895AD]">
                Enter the sound id used in ; sfx: id|time|volume.
              </p>
            </div>
            <input
              type="text"
              value={newSoundId}
              onChange={(e) => setNewSoundId(e.target.value)}
              placeholder="e.g. whoosh"
              className="w-full min-h-[44px] rounded-xl bg-[#0B0A14] border border-[#2C2845] px-3.5 text-sm text-[#F4F3FA] focus:outline-none focus:border-[#8B7BFF]"
            />
            <div className="flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setIsAddSoundOpen(false)}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33]"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={!newSoundId.trim()}
                onClick={() => {
                  const cleanId = newSoundId.trim();
                  setIsAddSoundOpen(false);
                  triggerPick({
                    id: cleanId,
                    type: 'audio',
                    description: cleanId,
                    startSec: 0,
                    endSec: 0,
                    placement: { kind: 'full' },
                  });
                }}
                className="min-h-[44px] px-5 py-2 rounded-xl text-sm font-semibold director-cta"
              >
                Pick audio
              </button>
            </div>
          </div>
        </div>
      )}

      {trimmerTarget && (
        <VideoTrimmerModal
          planAsset={trimmerTarget.planAsset}
          libraryAsset={trimmerTarget.libraryAsset}
          initialTrimStart={assetTrims[trimmerTarget.planAsset.id] ?? 0}
          onSave={(trimStartSec) => {
            onTrimSaved(trimmerTarget.planAsset.id, trimStartSec);
            setTrimmerTarget(null);
          }}
          onClose={() => setTrimmerTarget(null)}
        />
      )}

      {errorMessage && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="alertdialog"
          aria-modal="true"
        >
          <div className="w-full max-w-sm bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
            <h2 className="text-base font-semibold text-[#F4F3FA]">Asset error</h2>
            <p className="mt-2 text-sm text-[#9895AD] leading-relaxed">{errorMessage}</p>
            <div className="mt-5 flex justify-end">
              <button
                type="button"
                onClick={() => setErrorMessage(null)}
                className="min-h-[44px] px-5 py-2 rounded-xl text-sm font-semibold director-cta"
              >
                OK
              </button>
            </div>
          </div>
        </div>
      )}

      {missingWarning && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 backdrop-blur-sm p-4"
          role="alertdialog"
          aria-modal="true"
        >
          <div className="w-full max-w-md bg-[#171525] border border-[#2C2845] rounded-2xl p-6 shadow-2xl">
            <h2 className="text-base font-semibold text-[#F4F3FA]">Missing assets</h2>
            <p className="mt-2 text-sm text-[#9895AD]">
              These assets are missing and will be skipped during rendering:
            </p>
            <ul className="mt-3 space-y-1 text-sm text-[#F4F3FA]">
              {missingWarning.map((item) => (
                <li key={`${item.type}_${item.id}`}>
                  • {item.description} ({item.type === 'audio' ? 'sound' : item.type} · {item.id})
                </li>
              ))}
            </ul>
            <div className="mt-6 flex items-center justify-end gap-3">
              <button
                type="button"
                onClick={() => setMissingWarning(null)}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-medium text-[#9895AD] hover:text-[#F4F3FA] hover:bg-[#1F1C33]"
              >
                Go back
              </button>
              <button
                type="button"
                onClick={() => {
                  setMissingWarning(null);
                  onContinue();
                }}
                className="min-h-[44px] px-4 py-2 rounded-xl text-sm font-semibold director-cta"
              >
                Continue anyway
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
