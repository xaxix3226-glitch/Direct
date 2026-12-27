import { useMemo, useState } from 'react';
import {
  Check,
  ChevronRight,
  Copy,
  FileText,
  Image as ImageIcon,
  Scan,
  TrendingUp,
  Type,
  Volume2,
  Wrench,
} from 'lucide-react';
import type {
  AssetAnimation,
  CropKeyframe,
  EditableCaptionLine,
  EditablePlanItem,
  FixPlanDiff,
  FlashEffect,
  LibraryAssetRecord,
  PlanCheckReport,
  SfxEvent,
  ZoomEffect,
  ZoomType,
} from '../types/project';
import type { DirectorSettings } from '../storage/settingsStore';
import { formatTimecode } from '../storage/projectDb';
import { formatPlanCheckForCopy } from '../utils/assParser';
import { listPlanEntries } from '../utils/assPlanHelpers';

export type ReviewToolId = 'text' | 'media' | 'motion' | 'camera' | 'sound' | 'fix' | 'plan';

interface ReviewToolDrawerProps {
  activeTool: ReviewToolId;
  planText: string;
  planCheck: PlanCheckReport;
  totalDurationSec: number;
  playheadSec: number;
  editableItems: EditablePlanItem[];
  captionLines: EditableCaptionLine[];
  cropKeyframes: CropKeyframe[];
  zoomEffects: ZoomEffect[];
  flashEffects: FlashEffect[];
  sfxEvents: SfxEvent[];
  selectedItem: EditablePlanItem | null;
  selectedCropTimeSec: number | null;
  libraryMap: Record<string, LibraryAssetRecord>;
  settings: DirectorSettings;
  pendingFixDiff: FixPlanDiff | null;
  fixError: string | null;
  canUndo: boolean;
  onClose: () => void;
  onSelectItem: (key: string) => void;
  onEditCaption: (cap: EditableCaptionLine) => void;
  onCaptionStyleChange: (
    lineIndex: number,
    updates: { fontName?: string; assColor?: string; fontSizePx?: number }
  ) => void;
  onRequestReplace: (item: EditablePlanItem) => void;
  onChangeAnimation: (item: EditablePlanItem, anim: AssetAnimation) => void;
  onCommitOpacity: (item: EditablePlanItem, opacity: number) => void;
  onCommitIntensity: (item: EditablePlanItem, intensity: number) => void;
  onUpdateAssetLayout: (assetId: string, layout: 'full' | 'card') => void;
  onUpdateAssetPositionPreset: (item: EditablePlanItem, preset: 'top' | 'center' | 'bottom') => void;
  onUpdateAssetSize: (item: EditablePlanItem, widthPx: number) => void;
  onCommitTiming: (item: EditablePlanItem, startSec: number, endSec: number) => void;
  onUpsertZoom: (zoom: ZoomEffect) => void;
  onUpsertFlash: (flash: FlashEffect) => void;
  onToggleCropMode: () => void;
  onSelectCropTime: (timeSec: number) => void;
  onUpsertSfx: (sfx: SfxEvent) => void;
  onSettingsChange: (patch: Partial<DirectorSettings>) => void;
  onPickFixFile: () => void;
  onApplyFix: () => void;
  onUndoLastFix: () => void;
  onSaveRawPlan: (nextPlanText: string) => void;
  onExportPlanFile: () => void;
}

const FONT_CYCLE = ['Montserrat', 'Poppins', 'Inter', 'Anton', 'Bebas Neue', 'Playfair Display', 'Oswald'];
const COLOR_OPTIONS: { label: string; ass: string }[] = [
  { label: 'White', ass: '&H00FFFFFF&' },
  { label: 'Gold', ass: '&H0048C8F5&' },
  { label: 'Mint', ass: '&H00B5D63D&' },
  { label: 'Violet', ass: '&H00FF9BA8&' },
];
const ANIM_OPTIONS: { value: AssetAnimation; label: string }[] = [
  { value: 'none', label: 'Fade' },
  { value: 'pop', label: 'Pop' },
  { value: 'slide', label: 'Slide up' },
  { value: 'float', label: 'Float' },
  { value: 'blurin', label: 'Blur-in' },
];
const ZOOM_TYPES: ZoomType[] = ['punch', 'snap', 'push', 'pull'];
const FOCUS_PRESETS: { label: string; x: number; y: number }[] = [
  { label: 'Center', x: 540, y: 960 },
  { label: 'Face', x: 540, y: 640 },
  { label: 'Left', x: 320, y: 820 },
  { label: 'Right', x: 760, y: 820 },
];

const TOOL_META: Record<ReviewToolId, { title: string; icon: React.ReactNode }> = {
  text: { title: 'Text', icon: <Type className="w-4 h-4 text-[#F4F3FA]" /> },
  media: { title: 'Media', icon: <ImageIcon className="w-4 h-4 text-[#F4F3FA]" /> },
  motion: { title: 'Motion', icon: <TrendingUp className="w-4 h-4 text-[#F4F3FA]" /> },
  camera: { title: 'Camera', icon: <Scan className="w-4 h-4 text-[#F4F3FA]" /> },
  sound: { title: 'Sound', icon: <Volume2 className="w-4 h-4 text-[#F4F3FA]" /> },
  fix: { title: 'Fix', icon: <Wrench className="w-4 h-4 text-[#F4F3FA]" /> },
  plan: { title: 'Plan', icon: <FileText className="w-4 h-4 text-[#F4F3FA]" /> },
};

function DrawerRow({
  label,
  value,
  onClick,
}: {
  label: string;
  value: string;
  onClick?: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={!onClick}
      className="w-full min-h-[42px] px-3.5 py-2.5 rounded-xl bg-[#0E0D19] border border-[#2C2845] hover:border-[#3E3861] disabled:hover:border-[#2C2845] flex items-center justify-between gap-3 text-left transition-colors"
    >
      <span className="text-xs font-medium text-[#F4F3FA] shrink-0">{label}</span>
      <span className="flex items-center gap-1 min-w-0">
        <span className="text-xs font-medium text-[#A89BFF] truncate tabular-nums">{value}</span>
        {onClick && <ChevronRight className="w-3.5 h-3.5 text-[#A89BFF]/80 shrink-0" />}
      </span>
    </button>
  );
}

function DrawerSlider({
  label,
  valuePct,
  min = 0,
  max = 100,
  onChange,
  onCommit,
}: {
  label: string;
  valuePct: number;
  min?: number;
  max?: number;
  onChange: (val: number) => void;
  onCommit?: (val: number) => void;
}) {
  return (
    <div className="space-y-1.5 pt-1 px-0.5">
      <div className="flex items-center justify-between text-xs tabular-nums">
        <span className="text-[#F4F3FA] font-medium">{label}</span>
        <span className="text-[#A89BFF] font-medium">{Math.round(valuePct)}%</span>
      </div>
      <input
        type="range"
        min={min}
        max={max}
        value={Math.round(valuePct)}
        onChange={(e) => onChange(Number(e.target.value))}
        onPointerUp={(e) => onCommit?.(Number((e.target as HTMLInputElement).value))}
        onKeyUp={(e) => onCommit?.(Number((e.target as HTMLInputElement).value))}
        className="w-full accent-[#8B7BFF] cursor-pointer"
      />
    </div>
  );
}

export function ReviewToolDrawer(props: ReviewToolDrawerProps) {
  const { activeTool, planText, planCheck, editableItems, captionLines } = props;

  // Local slider states for smooth scrubbing
  const [captionFontIdx, setCaptionFontIdx] = useState(0);
  const [captionColorIdx, setCaptionColorIdx] = useState(1); // Gold default per PDF
  const [captionSizePct, setCaptionSizePct] = useState(60);

  const [mediaOpacity, setMediaOpacity] = useState<number | null>(null);
  const [mediaSizePct, setMediaSizePct] = useState<number | null>(null);

  const [motionOpacity, setMotionOpacity] = useState<number | null>(null);
  const [motionIntensity, setMotionIntensity] = useState<number | null>(null);

  const [zoomAmountPct, setZoomAmountPct] = useState<number | null>(null);
  const [sfxVolPct, setSfxVolPct] = useState<number | null>(null);

  const [planTab, setPlanTab] = useState<'items' | 'text'>('items');
  const [planDraft, setPlanDraft] = useState(planText);
  const [copiedCheck, setCopiedCheck] = useState(false);

  const bRollItems = useMemo(
    () => editableItems.filter((i) => i.category === 'b_roll'),
    [editableItems]
  );
  const motionItems = useMemo(
    () => editableItems.filter((i) => i.category === 'motion_graphics'),
    [editableItems]
  );
  const planEntries = useMemo(() => listPlanEntries(planText), [planText]);

  const activeCaption = captionLines[0] ?? null;
  const activeMedia =
    (props.selectedItem?.category === 'b_roll' ? props.selectedItem : null) ?? bRollItems[0] ?? null;
  const activeMotion =
    (props.selectedItem?.category === 'motion_graphics' ? props.selectedItem : null) ??
    motionItems[0] ??
    null;

  const currentZoom: ZoomEffect = props.zoomEffects[0] ?? {
    type: 'punch',
    startSec: Math.max(0, Math.min(props.totalDurationSec - 2, props.playheadSec)),
    endSec: Math.min(props.totalDurationSec, Math.max(0.5, props.playheadSec) + 2),
    factor: 1.15,
    focusX: 540,
    focusY: 640,
  };
  const currentFlash: FlashEffect = props.flashEffects[0] ?? {
    timeSec: Math.min(props.totalDurationSec, Number(props.playheadSec.toFixed(2))),
    durationSec: 0.15,
    strength: 0.8,
  };
  const currentCrop =
    props.cropKeyframes.find(
      (k) => props.selectedCropTimeSec !== null && Math.abs(k.timeSec - props.selectedCropTimeSec) < 0.08
    ) ??
    props.cropKeyframes[0] ??
    null;
  const audioLibraryIds = useMemo(
    () =>
      Object.values(props.libraryMap)
        .filter((r) => r.type === 'audio')
        .map((r) => r.id),
    [props.libraryMap]
  );
  const currentSfx: SfxEvent = props.sfxEvents[0] ?? {
    id: audioLibraryIds[0] ?? 'whoosh',
    timeSec: Math.min(props.totalDurationSec, Number(props.playheadSec.toFixed(2))),
    volume: 0.6,
  };

  const meta = TOOL_META[activeTool];

  const cycleAnimation = (item: EditablePlanItem) => {
    const idx = ANIM_OPTIONS.findIndex((o) => o.value === (item.animation ?? 'none'));
    const next = ANIM_OPTIONS[(idx + 1) % ANIM_OPTIONS.length].value;
    props.onChangeAnimation(item, next);
  };

  const handleCopyCheck = async () => {
    try {
      await navigator.clipboard.writeText(formatPlanCheckForCopy(planCheck));
      setCopiedCheck(true);
      window.setTimeout(() => setCopiedCheck(false), 1600);
    } catch {
      // Ignore
    }
  };

  return (
    <div className="bg-[#171525] border border-[#2C2845] rounded-t-[28px] rounded-b-[20px] p-4 sm:p-5 space-y-3 shadow-[0_-16px_48px_rgba(0,0,0,0.65)]">
      {/* Drawer Header matching PDF Screens 8–14 */}
      <div className="flex items-center justify-between gap-3 pb-1">
        <div className="flex items-center gap-2">
          {meta.icon}
          <h2 className="text-base font-semibold text-[#F4F3FA]">{meta.title}</h2>
        </div>
        <button
          type="button"
          onClick={props.onClose}
          className="text-xs font-semibold text-[#A89BFF] hover:text-[#F4F3FA] px-2 py-1"
        >
          Done
        </button>
      </div>

      {/* Screen 8: Text */}
      {activeTool === 'text' && (
        <div className="space-y-2">
          {!activeCaption ? (
            <p className="text-xs text-[#9895AD] py-4 text-center">
              No style C caption lines found in this plan.
            </p>
          ) : (
            <>
              <DrawerRow
                label="Line"
                value={`"${activeCaption.plainText.slice(0, 26)}${activeCaption.plainText.length > 26 ? '…' : ''}"`}
                onClick={() => props.onEditCaption(activeCaption)}
              />
              <DrawerRow
                label="Start"
                value={formatTimecode(activeCaption.startSec)}
                onClick={() => props.onEditCaption(activeCaption)}
              />
              <DrawerRow
                label="End"
                value={formatTimecode(activeCaption.endSec)}
                onClick={() => props.onEditCaption(activeCaption)}
              />
              <DrawerRow
                label="Font"
                value={FONT_CYCLE[captionFontIdx]}
                onClick={() => {
                  const nextIdx = (captionFontIdx + 1) % FONT_CYCLE.length;
                  setCaptionFontIdx(nextIdx);
                  props.onCaptionStyleChange(activeCaption.lineIndex, {
                    fontName: FONT_CYCLE[nextIdx],
                  });
                }}
              />
              <DrawerRow
                label="Colour"
                value={COLOR_OPTIONS[captionColorIdx].label}
                onClick={() => {
                  const nextIdx = (captionColorIdx + 1) % COLOR_OPTIONS.length;
                  setCaptionColorIdx(nextIdx);
                  props.onCaptionStyleChange(activeCaption.lineIndex, {
                    assColor: COLOR_OPTIONS[nextIdx].ass,
                  });
                }}
              />
              {editableItems.find((i) => i.category === 'captions') && (
                <DrawerRow
                  label="Animation"
                  value={
                    ANIM_OPTIONS.find(
                      (o) =>
                        o.value ===
                        (editableItems.find((i) => i.category === 'captions')?.animation ?? 'none')
                    )?.label ?? 'Fade'
                  }
                  onClick={() => {
                    const capItem = editableItems.find((i) => i.category === 'captions');
                    if (capItem) cycleAnimation(capItem);
                  }}
                />
              )}
              <DrawerSlider
                label="Size"
                valuePct={captionSizePct}
                min={25}
                max={100}
                onChange={setCaptionSizePct}
                onCommit={(v) =>
                  props.onCaptionStyleChange(activeCaption.lineIndex, {
                    fontSizePx: Math.round(36 + v * 0.8),
                  })
                }
              />
            </>
          )}
        </div>
      )}

      {/* Screen 9: Media */}
      {activeTool === 'media' && (
        <div className="space-y-2">
          {!activeMedia ? (
            <p className="text-xs text-[#9895AD] py-4 text-center">
              No image or video assets in this plan yet.
            </p>
          ) : (
            <>
              <DrawerRow
                label={activeMedia.label}
                value="Replace"
                onClick={() => props.onRequestReplace(activeMedia)}
              />
              <DrawerRow
                label="Trim"
                value={`${(activeMedia.endSec - activeMedia.startSec).toFixed(1)} s`}
                onClick={() => props.onRequestReplace(activeMedia)}
              />
              <DrawerRow
                label="Layout"
                value={activeMedia.isFullScreen ? 'Full' : 'Card'}
                onClick={() => {
                  if (activeMedia.assetId) {
                    props.onUpdateAssetLayout(
                      activeMedia.assetId,
                      activeMedia.isFullScreen ? 'card' : 'full'
                    );
                  }
                }}
              />
              <DrawerRow
                label="Position"
                value={
                  activeMedia.posY < 600
                    ? 'Top'
                    : activeMedia.posY > 1200
                      ? 'Bottom'
                      : 'Center'
                }
                onClick={() => {
                  const next =
                    activeMedia.posY < 600
                      ? 'center'
                      : activeMedia.posY > 1200
                        ? 'top'
                        : 'bottom';
                  props.onUpdateAssetPositionPreset(activeMedia, next);
                }}
              />
              <DrawerRow
                label="Animation"
                value={
                  ANIM_OPTIONS.find((o) => o.value === (activeMedia.animation ?? 'none'))?.label ??
                  'Fade'
                }
                onClick={() => cycleAnimation(activeMedia)}
              />
              <DrawerSlider
                label="Opacity"
                valuePct={mediaOpacity ?? Math.round((activeMedia.opacity ?? 1) * 100)}
                onChange={setMediaOpacity}
                onCommit={(v) => {
                  props.onCommitOpacity(activeMedia, v / 100);
                  setMediaOpacity(null);
                }}
              />
              <DrawerSlider
                label="Size"
                valuePct={mediaSizePct ?? Math.round((activeMedia.widthPx / 1080) * 100)}
                min={15}
                max={100}
                onChange={setMediaSizePct}
                onCommit={(v) => {
                  props.onUpdateAssetSize(activeMedia, Math.round((v / 100) * 1080));
                  setMediaSizePct(null);
                }}
              />
            </>
          )}
        </div>
      )}

      {/* Screen 10: Motion */}
      {activeTool === 'motion' && (
        <div className="space-y-2">
          {!activeMotion ? (
            <p className="text-xs text-[#9895AD] py-4 text-center">
              No motion graphic groups in this plan.
            </p>
          ) : (
            <>
              <DrawerRow
                label="Graphic"
                value={activeMotion.label}
                onClick={() => {
                  const idx = motionItems.findIndex((i) => i.key === activeMotion.key);
                  const next = motionItems[(idx + 1) % motionItems.length];
                  if (next) props.onSelectItem(next.key);
                }}
              />
              <DrawerRow
                label="Animation"
                value={
                  ANIM_OPTIONS.find((o) => o.value === (activeMotion.animation ?? 'none'))?.label ??
                  'Fade'
                }
                onClick={() => cycleAnimation(activeMotion)}
              />
              <DrawerRow
                label="Replace with"
                value="Choose"
                onClick={() => props.onRequestReplace(activeMotion)}
              />
              <DrawerRow
                label="Start"
                value={formatTimecode(activeMotion.startSec)}
                onClick={() =>
                  props.onCommitTiming(
                    activeMotion,
                    Number(props.playheadSec.toFixed(2)),
                    Number((props.playheadSec + (activeMotion.endSec - activeMotion.startSec)).toFixed(2))
                  )
                }
              />
              <DrawerRow
                label="Duration"
                value={`${(activeMotion.endSec - activeMotion.startSec).toFixed(2)} s`}
              />
              <DrawerSlider
                label="Opacity"
                valuePct={motionOpacity ?? Math.round((activeMotion.opacity ?? 1) * 100)}
                onChange={setMotionOpacity}
                onCommit={(v) => {
                  props.onCommitOpacity(activeMotion, v / 100);
                  setMotionOpacity(null);
                }}
              />
              <DrawerSlider
                label="Intensity"
                valuePct={motionIntensity ?? Math.round((activeMotion.intensity ?? 1) * 100)}
                onChange={setMotionIntensity}
                onCommit={(v) => {
                  props.onCommitIntensity(activeMotion, v / 100);
                  setMotionIntensity(null);
                }}
              />
            </>
          )}
        </div>
      )}

      {/* Screen 11: Camera */}
      {activeTool === 'camera' && (
        <div className="space-y-2">
          <DrawerRow
            label="Zoom type"
            value={(currentZoom.type ?? 'punch').replace(/^./, (c) => c.toUpperCase())}
            onClick={() => {
              const idx = ZOOM_TYPES.indexOf(currentZoom.type ?? 'punch');
              const nextType = ZOOM_TYPES[(idx + 1) % ZOOM_TYPES.length];
              props.onUpsertZoom({ ...currentZoom, type: nextType });
            }}
          />
          <DrawerRow
            label="Time"
            value={`${currentZoom.startSec.toFixed(1)} – ${currentZoom.endSec.toFixed(1)}`}
            onClick={() => {
              const s = Number(props.playheadSec.toFixed(1));
              props.onUpsertZoom({
                ...currentZoom,
                startSec: s,
                endSec: Math.min(props.totalDurationSec, Number((s + 2).toFixed(1))),
              });
            }}
          />
          <DrawerRow
            label="Focus point"
            value={
              FOCUS_PRESETS.find((p) => Math.abs(p.x - (currentZoom.focusX ?? 540)) < 100)?.label ??
              'Center'
            }
            onClick={() => {
              const idx = FOCUS_PRESETS.findIndex(
                (p) => Math.abs(p.x - (currentZoom.focusX ?? 540)) < 100
              );
              const next = FOCUS_PRESETS[(idx + 1) % FOCUS_PRESETS.length];
              props.onUpsertZoom({ ...currentZoom, focusX: next.x, focusY: next.y });
            }}
          />
          <DrawerSlider
            label="Zoom amount"
            valuePct={zoomAmountPct ?? Math.round((currentZoom.factor - 1) * 100)}
            min={5}
            max={45}
            onChange={setZoomAmountPct}
            onCommit={(v) => {
              props.onUpsertZoom({ ...currentZoom, factor: 1 + v / 100 });
              setZoomAmountPct(null);
            }}
          />
          <DrawerRow
            label="Crop"
            value={currentCrop ? `x=${currentCrop.xPixels}px` : 'Center'}
            onClick={() => {
              if (currentCrop) props.onSelectCropTime(currentCrop.timeSec);
            }}
          />
          <DrawerRow
            label="Crop move"
            value={currentCrop?.mode === 'glide' ? 'Glide' : 'Jump'}
            onClick={props.onToggleCropMode}
          />
          <DrawerRow
            label="Flash"
            value={`${currentFlash.timeSec.toFixed(2)} s`}
            onClick={() =>
              props.onUpsertFlash({
                timeSec: Number(props.playheadSec.toFixed(2)),
                durationSec: 0.15,
                strength: currentFlash.strength ?? 0.8,
              })
            }
          />
        </div>
      )}

      {/* Screen 12: Sound */}
      {activeTool === 'sound' && (
        <div className="space-y-2">
          <DrawerRow
            label="Effect"
            value={currentSfx.id}
            onClick={() => {
              const ids = Array.from(new Set([currentSfx.id, ...audioLibraryIds, 'whoosh', 'pop']));
              const idx = ids.indexOf(currentSfx.id);
              const next = ids[(idx + 1) % ids.length];
              props.onUpsertSfx({ ...currentSfx, id: next });
            }}
          />
          <DrawerRow
            label="Time"
            value={formatTimecode(currentSfx.timeSec)}
            onClick={() =>
              props.onUpsertSfx({
                ...currentSfx,
                timeSec: Number(props.playheadSec.toFixed(2)),
              })
            }
          />
          <DrawerSlider
            label="Effect volume"
            valuePct={sfxVolPct ?? Math.round(currentSfx.volume * 100)}
            onChange={setSfxVolPct}
            onCommit={(v) => {
              props.onUpsertSfx({ ...currentSfx, volume: v / 100 });
              setSfxVolPct(null);
            }}
          />
          <DrawerSlider
            label="Voice volume"
            valuePct={Math.round(props.settings.voiceVolume * 100)}
            onChange={(v) => props.onSettingsChange({ voiceVolume: v / 100 })}
          />
          <DrawerRow
            label="Lower music on speech"
            value={props.settings.lowerMusicOnSpeech ? 'On' : 'Off'}
            onClick={() =>
              props.onSettingsChange({ lowerMusicOnSpeech: !props.settings.lowerMusicOnSpeech })
            }
          />
        </div>
      )}

      {/* Screen 13: Fix */}
      {activeTool === 'fix' && (
        <div className="space-y-2.5">
          <DrawerRow label="Fix plan" value="Choose file" onClick={props.onPickFixFile} />
          {props.fixError && <p className="text-xs text-[#EF4444] px-1">{props.fixError}</p>}

          {props.pendingFixDiff && (
            <div className="space-y-1.5">
              <div className="text-[11px] font-medium text-[#9895AD] px-1">Changes</div>
              <div className="max-h-36 overflow-auto space-y-1.5">
                {props.pendingFixDiff.replacing.map((label) => (
                  <DrawerRow key={`r_${label}`} label={label} value="Moved / Updated" />
                ))}
                {props.pendingFixDiff.adding.map((label) => (
                  <DrawerRow key={`a_${label}`} label={label} value="Added" />
                ))}
                {props.pendingFixDiff.removing.map((label) => (
                  <DrawerRow key={`d_${label}`} label={label} value="Removed" />
                ))}
              </div>
              <button
                type="button"
                onClick={props.onApplyFix}
                className="w-full min-h-[48px] mt-1 rounded-2xl director-cta text-sm font-semibold"
              >
                Apply changes
              </button>
            </div>
          )}

          <button
            type="button"
            disabled={!props.canUndo}
            onClick={props.onUndoLastFix}
            className="w-full min-h-[46px] rounded-2xl bg-[#0E0D19] border border-[#2C2845] disabled:opacity-40 text-xs font-semibold text-[#F4F3FA] hover:border-[#8B7BFF]/60"
          >
            Undo last fix
          </button>
        </div>
      )}

      {/* Screen 14: Plan */}
      {activeTool === 'plan' && (
        <div className="space-y-2.5">
          <div className="inline-flex items-center gap-1 p-1 rounded-full bg-[#0E0D19] border border-[#2C2845]">
            <button
              type="button"
              onClick={() => setPlanTab('items')}
              className={`px-3.5 py-1 rounded-full text-xs font-semibold transition-colors ${
                planTab === 'items'
                  ? 'bg-[#8B7BFF] text-white'
                  : 'text-[#9895AD] hover:text-[#F4F3FA]'
              }`}
            >
              Items
            </button>
            <button
              type="button"
              onClick={() => {
                setPlanDraft(planText);
                setPlanTab('text');
              }}
              className={`px-3.5 py-1 rounded-full text-xs font-semibold transition-colors ${
                planTab === 'text'
                  ? 'bg-[#8B7BFF] text-white'
                  : 'text-[#9895AD] hover:text-[#F4F3FA]'
              }`}
            >
              Text
            </button>
          </div>

          {planTab === 'items' ? (
            <div className="space-y-1.5 max-h-56 overflow-auto pr-0.5">
              {planEntries.map((entry) => (
                <DrawerRow
                  key={entry.key}
                  label={entry.label}
                  value="Edit"
                  onClick={() => {
                    setPlanDraft(planText);
                    setPlanTab('text');
                  }}
                />
              ))}
              <DrawerRow
                label="Plan check"
                value={
                  planCheck.hasErrors
                    ? `${planCheck.errorCount} error(s)`
                    : planCheck.warningCount > 0
                      ? `${planCheck.warningCount} warning(s)`
                      : 'No errors'
                }
                onClick={() => void handleCopyCheck()}
              />
              {copiedCheck && (
                <p className="text-[11px] text-[#3DD6B5] flex items-center gap-1 px-1">
                  <Check className="w-3.5 h-3.5" />
                  <span>Copied plan check report</span>
                </p>
              )}
              <DrawerRow
                label="Share or export plan"
                value=".ass"
                onClick={props.onExportPlanFile}
              />
            </div>
          ) : (
            <textarea
              value={planDraft}
              onChange={(e) => setPlanDraft(e.target.value)}
              rows={9}
              className="w-full rounded-xl bg-[#0B0A14] border border-[#2C2845] p-3 text-[11px] font-mono text-[#F4F3FA] focus:outline-none focus:border-[#8B7BFF]"
            />
          )}

          <button
            type="button"
            onClick={() => {
              if (planTab === 'text') {
                props.onSaveRawPlan(planDraft);
              }
              props.onClose();
            }}
            className="w-full min-h-[48px] rounded-2xl director-cta text-sm font-semibold flex items-center justify-center gap-1.5"
          >
            {planTab === 'items' && <Copy className="w-3.5 h-3.5 hidden" />}
            <span>Save plan</span>
          </button>
        </div>
      )}
    </div>
  );
}
