export type AssetType = 'image' | 'video' | 'audio';

export type AssetAnimation = 'none' | 'float' | 'pop' | 'slide' | 'blurin';

export type AssetPlacement =
  | { kind: 'full' }
  | { kind: 'box'; x: number; y: number; width: number };

export interface PlanAsset {
  id: string;
  type: AssetType;
  description: string;
  startSec: number;
  endSec: number;
  placement: AssetPlacement;
  animation?: AssetAnimation;
}

export type CropMode = 'jump' | 'glide';

export interface CropKeyframe {
  timeSec: number;
  xPixels: number;
  mode?: CropMode;
}

export interface StyleOverride {
  id: string;
  opacity?: number;
  intensity?: number;
}

export type ZoomType = 'punch' | 'snap' | 'push' | 'pull';

export interface ZoomEffect {
  startSec: number;
  endSec: number;
  factor: number;
  type?: ZoomType;
  focusX?: number;
  focusY?: number;
}

export interface FlashEffect {
  timeSec: number;
  durationSec: number;
  strength?: number;
}

export interface AssDialogueEvent {
  startSec: number;
  endSec: number;
  text: string;
  style?: string;
  name?: string;
  fontName?: string;
  fontSize?: number;
  bold?: boolean;
  italic?: boolean;
  posX?: number;
  posY?: number;
}

export interface SfxEvent {
  id: string;
  timeSec: number;
  volume: number;
}

export type PlanIssueSeverity = 'error' | 'warning';

export interface PlanIssue {
  lineNumber: number;
  severity: PlanIssueSeverity;
  message: string;
  rawLine: string;
}

export interface PlanCheckReport {
  issues: PlanIssue[];
  errorCount: number;
  warningCount: number;
  hasErrors: boolean;
  playResX: number | null;
  playResY: number | null;
}

export interface ParsedAssPlan {
  assets: PlanAsset[];
  cropKeyframes: CropKeyframe[];
  styleOverrides: StyleOverride[];
  zoomEffects: ZoomEffect[];
  flashEffects: FlashEffect[];
  sfxEvents: SfxEvent[];
  removeTargets: string[];
  dialogues: AssDialogueEvent[];
  dialogueCount: number;
}

export type TimelineTrackCategory = 'motion_graphics' | 'b_roll' | 'captions' | 'crop';

export interface EditablePlanItem {
  key: string;
  category: TimelineTrackCategory;
  label: string;
  groupName?: string;
  startSec: number;
  endSec: number;
  posX: number;
  posY: number;
  widthPx: number;
  isDurationLocked: boolean;
  isFullScreen: boolean;
  lineIndices: number[];
  assetId?: string;
  animation?: AssetAnimation;
  opacity?: number;
  intensity?: number;
  isReplacedGraphic?: boolean;
}

export interface EditableCaptionLine {
  lineIndex: number;
  startSec: number;
  endSec: number;
  plainText: string;
  rawText: string;
  name: string;
}

export interface FixPlanDiff {
  replacing: string[];
  adding: string[];
  removing: string[];
  mergedPlanText: string;
}

export interface CustomFontRecord {
  id: string;
  fileName: string;
  familyName: string;
  sizeBytes: number;
  addedAtMillis: number;
  blob: Blob;
}

export interface CutSegment {
  id: string;
  startSec: number;
  endSec: number;
}

export type ProjectReviewState = 'draft' | 'ready_to_review' | 'exported';

export interface LibraryAssetRecord {
  id: string;
  type: AssetType;
  originalFileName: string;
  mimeType: string;
  sizeBytes: number;
  durationSeconds: number;
  blob: Blob;
}

export interface DirectorProject {
  id: string;
  title: string;
  createdAtMillis: number;
  videoFileName: string;
  videoMimeType: string;
  videoSizeBytes: number;
  videoDurationSeconds: number;
  videoWidth: number;
  videoHeight: number;
  planFileName: string;
  planSizeBytes: number;
  planEventCount: number;
  planAssets: PlanAsset[];
  cropKeyframes: CropKeyframe[];
  styleOverrides: StyleOverride[];
  zoomEffects: ZoomEffect[];
  flashEffects: FlashEffect[];
  sfxEvents: SfxEvent[];
  assetTrims: Record<string, number>;
  hasExportedVideo: boolean;
  exportedFileName?: string;
  scheduledAtMillis?: number | null;
  reviewState: ProjectReviewState;
}

export interface StoredProjectRecord extends DirectorProject {
  videoBlob: Blob;
  planBlob: Blob;
  planText: string;
  exportedVideoBlob?: Blob | null;
}

export type WhisperModelId = 'tiny.en' | 'base.en' | 'small.en-q5_1' | 'small.en';

export interface WhisperModelSpec {
  id: WhisperModelId;
  displayName: string;
  fileName: string;
  downloadUrl: string;
  approxSizeLabel: string;
  expectedBytes: number;
  description: string;
  isDefault?: boolean;
}

export type WhisperModelState =
  | 'not_downloaded'
  | 'downloading'
  | 'paused'
  | 'verifying'
  | 'ready'
  | 'error';

export interface WhisperModelStatus {
  spec: WhisperModelSpec;
  state: WhisperModelState;
  downloadedBytes: number;
  totalBytes: number;
  verifiedCheck: boolean;
  isImported: boolean;
  errorMessage?: string;
}
