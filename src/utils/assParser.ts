import type {
  AssDialogueEvent,
  AssetAnimation,
  AssetPlacement,
  CropKeyframe,
  CropMode,
  EditableCaptionLine,
  EditablePlanItem,
  FixPlanDiff,
  FlashEffect,
  ParsedAssPlan,
  PlanAsset,
  PlanCheckReport,
  PlanIssue,
  PlanIssueSeverity,
  SfxEvent,
  StyleOverride,
  TimelineTrackCategory,
  ZoomEffect,
  ZoomType,
} from '../types/project';

export const CANVAS_WIDTH = 1080;
export const CANVAS_HEIGHT = 1920;

const POS_REGEX = /\\pos\(\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)\s*\)/;
const MOVE_REGEX =
  /\\move\(\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)\s*,\s*([-+]?\d+(?:\.\d+)?)(?:\s*,\s*[-+]?\d+(?:\.\d+)?\s*,\s*[-+]?\d+(?:\.\d+)?)?\s*\)/;
const ASS_TIMESTAMP_REGEX = /^(\d+):([0-5]?\d):([0-5]?\d(?:\.\d{1,3})?)$/;
const VALID_ZOOM_TYPES = new Set<string>(['punch', 'snap', 'push', 'pull']);
const VALID_ASSET_ANIMATIONS = new Set<string>([
  'float',
  'pop',
  'slide',
  'slideup',
  'slide_up',
  'blurin',
  'blur-in',
  'blur_in',
  'fade',
  'none',
]);
const HIDDEN_MG_PREFIX = '; hidden_mg_';

export const ASSET_ANIMATION_OPTIONS: { value: AssetAnimation; label: string }[] = [
  { value: 'none', label: 'Fade' },
  { value: 'pop', label: 'Pop' },
  { value: 'slide', label: 'Slide up' },
  { value: 'blurin', label: 'Blur-in' },
];

function parseAssTimestampStrict(raw: string): number | null {
  const m = raw.trim().match(ASS_TIMESTAMP_REGEX);
  if (!m) return null;
  const hours = Number(m[1]);
  const minutes = Number(m[2]);
  const seconds = Number(m[3]);
  if (Number.isNaN(hours) || Number.isNaN(minutes) || Number.isNaN(seconds)) return null;
  return hours * 3600 + minutes * 60 + seconds;
}

function parseTimeRangeStrict(raw: string): [number, number] | null {
  const parts = raw.trim().split('-');
  if (parts.length !== 2) return null;
  const s = Number(parts[0].trim());
  const e = Number(parts[1].trim());
  if (parts[0].trim() === '' || parts[1].trim() === '' || Number.isNaN(s) || Number.isNaN(e)) {
    return null;
  }
  return [s, e];
}

function parseAssTimestamp(raw: string): number {
  return parseAssTimestampStrict(raw) ?? 0;
}

function formatAssTimestamp(seconds: number): string {
  const clamped = Math.max(0, seconds);
  const totalCs = Math.round(clamped * 100);
  const cs = totalCs % 100;
  const totalSec = Math.floor(totalCs / 100);
  const s = totalSec % 60;
  const totalMin = Math.floor(totalSec / 60);
  const m = totalMin % 60;
  const h = Math.floor(totalMin / 60);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${h}:${pad(m)}:${pad(s)}.${pad(cs)}`;
}

function formatSec(seconds: number): string {
  return Number(seconds.toFixed(2)).toString();
}

function cleanAssDialogueText(raw: string): string {
  return raw
    .replace(/\{[^}]*\}/g, '')
    .replace(/\\N/gi, '\n')
    .replace(/\\n/gi, '\n')
    .replace(/\\h/gi, ' ')
    .trim();
}

function parseAssetDirective(payload: string): PlanAsset | null {
  const parts = payload.split('|').map((item) => item.trim());
  if (parts.length < 5) return null;

  const [id, rawType, rawDescription, rawTimes, rawPlacement] = parts;
  if (!id) return null;

  const typeLower = rawType.toLowerCase();
  if (typeLower !== 'image' && typeLower !== 'video') return null;

  const timeParts = rawTimes.split('-').map((t) => Number(t.trim()));
  if (timeParts.length !== 2 || Number.isNaN(timeParts[0]) || Number.isNaN(timeParts[1])) {
    return null;
  }
  const [startSec, endSec] = timeParts;
  if (endSec <= startSec) return null;

  let placement: AssetPlacement;
  if (rawPlacement.toLowerCase() === 'full') {
    placement = { kind: 'full' };
  } else {
    const coords = rawPlacement.split(',').map((n) => Number(n.trim()));
    if (coords.length !== 3 || coords.some((n) => Number.isNaN(n))) {
      return null;
    }
    placement = {
      kind: 'box',
      x: Math.round(coords[0]),
      y: Math.round(coords[1]),
      width: Math.max(2, Math.round(coords[2])),
    };
  }

  const rawAnimation = (parts[5] ?? '').toLowerCase();
  const animation: AssetAnimation =
    rawAnimation === 'float' ||
    rawAnimation === 'pop' ||
    rawAnimation === 'slide' ||
    rawAnimation === 'blurin'
      ? rawAnimation
      : 'none';

  return {
    id,
    type: typeLower,
    description: rawDescription || id,
    startSec,
    endSec,
    placement,
    animation,
  };
}

function parseCropDirective(payload: string): CropKeyframe[] {
  if (!payload.trim()) return [];
  const keyframes: CropKeyframe[] = [];
  for (const segment of payload.split(',')) {
    const trimmed = segment.trim();
    if (!trimmed) continue;
    const glideIdx = trimmed.indexOf('>');
    const jumpIdx = trimmed.indexOf('=');
    if (glideIdx > 0 && (jumpIdx === -1 || glideIdx < jumpIdx)) {
      const timeSec = Number(trimmed.slice(0, glideIdx).trim());
      const xPixels = Number(trimmed.slice(glideIdx + 1).trim());
      if (!Number.isNaN(timeSec) && !Number.isNaN(xPixels)) {
        keyframes.push({ timeSec, xPixels, mode: 'glide' });
      }
    } else if (jumpIdx > 0) {
      const timeSec = Number(trimmed.slice(0, jumpIdx).trim());
      const xPixels = Number(trimmed.slice(jumpIdx + 1).trim());
      if (!Number.isNaN(timeSec) && !Number.isNaN(xPixels)) {
        keyframes.push({ timeSec, xPixels, mode: 'jump' });
      }
    }
  }
  return keyframes;
}

function parseStyleDirective(payload: string): StyleOverride | null {
  const parts = payload.split('|').map((s) => s.trim()).filter(Boolean);
  if (parts.length < 2) return null;
  const id = parts[0];
  if (!id) return null;
  let opacity: number | undefined;
  let intensity: number | undefined;
  for (let i = 1; i < parts.length; i++) {
    const [rawK, rawV] = parts[i].split('=').map((s) => s.trim());
    const key = (rawK || '').toLowerCase();
    const num = Number(rawV);
    if (Number.isNaN(num)) continue;
    if (key === 'opacity') {
      opacity = Math.max(0, Math.min(1, num));
    } else if (key === 'intensity') {
      intensity = Math.max(0, Math.min(3, num));
    }
  }
  if (opacity === undefined && intensity === undefined) return null;
  return { id, opacity, intensity };
}

function parseZoomDirective(payload: string): ZoomEffect[] {
  if (!payload.trim()) return [];
  if (payload.includes('|')) {
    const parts = payload.split('|').map((s) => s.trim());
    if (parts.length < 3) return [];
    const typeLower = parts[0].toLowerCase();
    if (!VALID_ZOOM_TYPES.has(typeLower)) return [];
    const range = parseTimeRangeStrict(parts[1]);
    const factor = Number(parts[2]);
    if (!range || Number.isNaN(factor)) return [];
    const [startSec, endSec] = range;
    if (startSec < 0 || endSec <= startSec || factor <= 1.0) return [];
    let focusX = CANVAS_WIDTH / 2;
    let focusY = CANVAS_HEIGHT / 2;
    if (parts[3]) {
      const coords = parts[3].split(',').map((n) => Number(n.trim()));
      if (coords.length === 2 && !Number.isNaN(coords[0]) && !Number.isNaN(coords[1])) {
        focusX = Math.round(coords[0]);
        focusY = Math.round(coords[1]);
      }
    }
    return [
      {
        startSec,
        endSec,
        factor: Math.min(4.0, Math.max(1.01, factor)),
        type: typeLower as ZoomType,
        focusX,
        focusY,
      },
    ];
  }
  const effects: ZoomEffect[] = [];
  for (const entry of payload.split(',')) {
    const [rangeRaw, factorRaw] = entry.split('=').map((s) => s.trim());
    if (!rangeRaw || !factorRaw) continue;
    const range = parseTimeRangeStrict(rangeRaw);
    const factor = Number(factorRaw);
    if (range && !Number.isNaN(factor) && range[0] >= 0 && range[1] > range[0] && factor > 1.0) {
      effects.push({
        startSec: range[0],
        endSec: range[1],
        factor: Math.min(4.0, Math.max(1.01, factor)),
        type: 'punch',
        focusX: CANVAS_WIDTH / 2,
        focusY: CANVAS_HEIGHT / 2,
      });
    }
  }
  return effects;
}

function parseFlashDirective(payload: string): FlashEffect[] {
  if (!payload.trim()) return [];
  const flashes: FlashEffect[] = [];
  for (const token of payload.split(',')) {
    const parts = token.trim().split('|').map((s) => s.trim());
    const t = Number(parts[0]);
    if (!Number.isNaN(t) && t >= 0) {
      let strength = 0.92;
      if (parts[1] !== undefined && parts[1] !== '') {
        const parsedStrength = Number(parts[1]);
        if (!Number.isNaN(parsedStrength)) {
          strength = Math.max(0.05, Math.min(1.0, parsedStrength));
        }
      }
      flashes.push({ timeSec: t, durationSec: 0.15, strength });
    }
  }
  return flashes;
}

function parseSfxDirective(payload: string): SfxEvent | null {
  const parts = payload.split('|').map((s) => s.trim());
  const id = parts[0];
  if (!id) return null;
  const timeSec = Number(parts[1]);
  if (parts[1] === undefined || Number.isNaN(timeSec) || timeSec < 0) return null;
  let volume = 1.0;
  if (parts[2] !== undefined && parts[2] !== '') {
    const parsedVol = Number(parts[2]);
    if (!Number.isNaN(parsedVol)) {
      volume = Math.max(0, Math.min(2, parsedVol));
    }
  }
  return { id, timeSec, volume };
}

function splitDialogueFields(payload: string): string[] | null {
  const fields: string[] = [];
  let start = 0;
  for (let i = 0; i < 9; i++) {
    const idx = payload.indexOf(',', start);
    if (idx === -1) return null;
    fields.push(payload.slice(start, idx));
    start = idx + 1;
  }
  fields.push(payload.slice(start));
  return fields;
}

function extractCoords(text: string, fallbackY: number): { x: number; y: number } {
  const posMatch = text.match(POS_REGEX);
  if (posMatch) {
    return {
      x: Math.round(Number(posMatch[1]) || 540),
      y: Math.round(Number(posMatch[2]) || fallbackY),
    };
  }
  const moveMatch = text.match(MOVE_REGEX);
  if (moveMatch) {
    return {
      x: Math.round(Number(moveMatch[1]) || 540),
      y: Math.round(Number(moveMatch[2]) || fallbackY),
    };
  }
  return { x: 540, y: fallbackY };
}

function translateCoords(
  text: string,
  dx: number,
  dy: number,
  fallbackX: number,
  fallbackY: number
): string {
  if (MOVE_REGEX.test(text)) {
    return text.replace(MOVE_REGEX, (full, gx1, gy1, gx2, gy2) => {
      const x1 = Math.round((Number(gx1) || 540) + dx);
      const y1 = Math.round((Number(gy1) || 960) + dy);
      const x2 = Math.round((Number(gx2) || 540) + dx);
      const y2 = Math.round((Number(gy2) || 960) + dy);
      const idx = full.indexOf(gx2 + ',' + gy2);
      const tail = idx >= 0 ? full.slice(idx + String(gx2).length + 1 + String(gy2).length, -1) : '';
      return `\\move(${x1},${y1},${x2},${y2}${tail})`;
    });
  }
  if (POS_REGEX.test(text)) {
    return text.replace(POS_REGEX, (_full, gx, gy) => {
      const px = Math.round((Number(gx) || 540) + dx);
      const py = Math.round((Number(gy) || 960) + dy);
      return `\\pos(${px},${py})`;
    });
  }
  if (text.startsWith('{')) {
    return `{\\pos(${fallbackX},${fallbackY})${text.slice(1)}`;
  }
  return `{\\pos(${fallbackX},${fallbackY})}${text}`;
}

function detectAssAnimation(rawText: string): AssetAnimation {
  const lower = rawText.toLowerCase();
  if (lower.includes('\\blur')) return 'blurin';
  if (lower.includes('\\move(')) return 'slide';
  if (lower.includes('\\fscx') && lower.includes('\\t(')) return 'pop';
  return 'none';
}

function stripAnimationTags(tagBlock: string): string {
  let out = tagBlock;
  out = out.replace(/\\fad\([^)]*\)/gi, '');
  out = out.replace(/\\fade\([^)]*\)/gi, '');
  out = out.replace(/\\blur[-+]?\d*(?:\.\d+)?/gi, '');
  out = out.replace(/\\be[-+]?\d*(?:\.\d+)?/gi, '');
  out = out.replace(/\\fscx[-+]?\d*(?:\.\d+)?/gi, '');
  out = out.replace(/\\fscy[-+]?\d*(?:\.\d+)?/gi, '');
  out = out.replace(/\\t\([^)]*\)/gi, '');
  return out;
}

function rewriteDialogueAnimationTags(
  rawText: string,
  animation: AssetAnimation,
  fallbackX: number,
  fallbackY: number
): string {
  const existingCoords = extractCoords(rawText, fallbackY);
  const cx = Math.round(existingCoords.x || fallbackX);
  const cy = Math.round(existingCoords.y || fallbackY);

  let animTags = '\\fad(200,200)';
  if (animation === 'pop') {
    animTags = '\\fad(120,180)\\fscx76\\fscy76\\t(0,220,0.6,\\fscx106\\fscy106)\\t(220,340,\\fscx100\\fscy100)';
  } else if (animation === 'slide') {
    animTags = `\\fad(150,180)\\move(${cx},${cy + 90},${cx},${cy},0,320)`;
  } else if (animation === 'blurin') {
    animTags = '\\fad(120,180)\\blur14\\t(0,320,0.6,\\blur0)';
  }

  const tagMatch = rawText.match(/^\{([^}]*)\}([\s\S]*)$/);
  if (tagMatch) {
    let cleanedTags = stripAnimationTags(tagMatch[1]);
    if (animation === 'slide') {
      cleanedTags = cleanedTags.replace(POS_REGEX, '').replace(MOVE_REGEX, '');
    } else if (!POS_REGEX.test(cleanedTags) && !MOVE_REGEX.test(cleanedTags)) {
      cleanedTags = `\\pos(${cx},${cy})${cleanedTags}`;
    } else if (MOVE_REGEX.test(cleanedTags)) {
      cleanedTags = cleanedTags.replace(MOVE_REGEX, `\\pos(${cx},${cy})`);
    }
    return `{${cleanedTags}${animTags}}${tagMatch[2]}`;
  }

  const posPart = animation === 'slide' ? '' : `\\pos(${cx},${cy})`;
  return `{${posPart}${animTags}}${rawText}`;
}

interface AssStyleDef {
  fontName: string;
  fontSize: number;
  bold: boolean;
  italic: boolean;
}

export function parseAssPlan(content: string): ParsedAssPlan {
  const assets: PlanAsset[] = [];
  const cropKeyframes: CropKeyframe[] = [];
  const styleMapOverrides = new Map<string, StyleOverride>();
  const zoomEffects: ZoomEffect[] = [];
  const flashEffects: FlashEffect[] = [];
  const sfxEvents: SfxEvent[] = [];
  const removeTargets: string[] = [];
  const dialogues: AssDialogueEvent[] = [];
  const styleMap = new Map<string, AssStyleDef>();

  for (const rawLine of content.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line) continue;

    if (line.toLowerCase().startsWith('style:')) {
      const fields = line
        .slice('style:'.length)
        .split(',')
        .map((f) => f.trim());
      if (fields.length >= 9) {
        const name = fields[0];
        styleMap.set(name.toLowerCase(), {
          fontName: fields[1] || 'Montserrat',
          fontSize: Number(fields[2]) || 54,
          bold: Number(fields[7]) !== 0,
          italic: Number(fields[8]) !== 0,
        });
      }
      continue;
    }

    if (line.toLowerCase().startsWith('dialogue:')) {
      const body = line.slice('dialogue:'.length).trim();
      const fields = splitDialogueFields(body);
      if (fields) {
        const startSec = parseAssTimestamp(fields[1]);
        const endSec = parseAssTimestamp(fields[2]);
        const styleName = fields[3].trim();
        const name = fields[4].trim();
        const rawText = fields[9];
        const styleDef = styleMap.get(styleName.toLowerCase());
        const fontOverride = rawText.match(/\\fn([^\\}]+)/)?.[1]?.trim();
        const boldOverride = rawText.match(/\\b([01])/);
        const italicOverride = rawText.match(/\\i([01])/);
        const posMatch = rawText.match(POS_REGEX);
        const moveMatch = rawText.match(MOVE_REGEX);
        const text = cleanAssDialogueText(rawText);

        dialogues.push({
          startSec,
          endSec,
          text,
          style: styleName,
          name: name || undefined,
          fontName: fontOverride || styleDef?.fontName || 'Montserrat',
          fontSize: styleDef?.fontSize || 54,
          bold: boldOverride ? boldOverride[1] === '1' : (styleDef?.bold ?? true),
          italic: italicOverride ? italicOverride[1] === '1' : (styleDef?.italic ?? false),
          posX: posMatch
            ? Math.round(Number(posMatch[1]) || 540)
            : moveMatch
              ? Math.round(Number(moveMatch[1]) || 540)
              : undefined,
          posY: posMatch
            ? Math.round(Number(posMatch[2]) || 1660)
            : moveMatch
              ? Math.round(Number(moveMatch[2]) || 1660)
              : undefined,
        });
      } else {
        dialogues.push({ startSec: 0, endSec: 0, text: '' });
      }
      continue;
    }

    if (line.startsWith(';')) {
      const commentBody = line.slice(1).trim();
      const lower = commentBody.toLowerCase();

      if (lower.startsWith('asset:')) {
        const parsed = parseAssetDirective(commentBody.slice('asset:'.length).trim());
        if (parsed) assets.push(parsed);
      } else if (lower.startsWith('crop:')) {
        cropKeyframes.push(...parseCropDirective(commentBody.slice('crop:'.length).trim()));
      } else if (lower.startsWith('style:')) {
        const override = parseStyleDirective(commentBody.slice('style:'.length).trim());
        if (override) {
          const prev = styleMapOverrides.get(override.id.toLowerCase());
          styleMapOverrides.set(override.id.toLowerCase(), {
            id: override.id,
            opacity: override.opacity ?? prev?.opacity,
            intensity: override.intensity ?? prev?.intensity,
          });
        }
      } else if (lower.startsWith('zoom:')) {
        zoomEffects.push(...parseZoomDirective(commentBody.slice('zoom:'.length).trim()));
      } else if (lower.startsWith('flash:')) {
        flashEffects.push(...parseFlashDirective(commentBody.slice('flash:'.length).trim()));
      } else if (lower.startsWith('sfx:')) {
        const sfx = parseSfxDirective(commentBody.slice('sfx:'.length).trim());
        if (sfx) sfxEvents.push(sfx);
      } else if (lower.startsWith('remove:')) {
        const target = commentBody.slice('remove:'.length).trim();
        if (target) removeTargets.push(target);
      }
    }
  }

  cropKeyframes.sort((a, b) => a.timeSec - b.timeSec);
  zoomEffects.sort((a, b) => a.startSec - b.startSec);
  flashEffects.sort((a, b) => a.timeSec - b.timeSec);
  sfxEvents.sort((a, b) => a.timeSec - b.timeSec);

  return {
    assets,
    cropKeyframes,
    styleOverrides: Array.from(styleMapOverrides.values()),
    zoomEffects,
    flashEffects,
    sfxEvents,
    removeTargets,
    dialogues,
    dialogueCount: dialogues.length,
  };
}

export interface CheckAssPlanOptions {
  isFixPlan?: boolean;
  videoDurationSec?: number | null;
  existingPlanTargets?: string[];
}

export function checkAssPlan(content: string, options: CheckAssPlanOptions = {}): PlanCheckReport {
  const { isFixPlan = false, videoDurationSec = null, existingPlanTargets } = options;
  const lines = content.split(/\r?\n/);
  const issues: PlanIssue[] = [];

  let playResX: number | null = null;
  let playResY: number | null = null;
  let currentSection = '';
  const declaredStyles = new Set<string>();
  const seenAssetIds = new Map<string, number>();
  const knownDialogueNames = new Set<string>();
  const styleDirectives: { lineNumber: number; payload: string; rawLine: string }[] = [];
  const removeDirectives: { lineNumber: number; target: string; rawLine: string }[] = [];

  const addIssue = (
    lineNumber: number,
    severity: PlanIssueSeverity,
    message: string,
    rawLine: string
  ) => {
    issues.push({
      lineNumber,
      severity,
      message,
      rawLine: rawLine.trim(),
    });
  };

  const checkDurationBound = (
    lineNumber: number,
    timeSec: number,
    label: string,
    rawLine: string
  ) => {
    if (videoDurationSec !== null && videoDurationSec > 0 && timeSec > videoDurationSec + 0.05) {
      addIssue(
        lineNumber,
        'warning',
        `${label} (${formatSec(timeSec)}s) is past video end (${formatSec(videoDurationSec)}s).`,
        rawLine
      );
    }
  };

  lines.forEach((rawLine, idx) => {
    const lineNumber = idx + 1;
    const trimmed = rawLine.trim();
    if (!trimmed) return;

    if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
      currentSection = trimmed.toLowerCase();
      return;
    }

    if (currentSection === '[script info]' && !trimmed.startsWith(';')) {
      const lower = trimmed.toLowerCase();
      if (lower.startsWith('playresx:')) {
        const val = Number(trimmed.slice('playresx:'.length).trim());
        if (!Number.isFinite(val) || val <= 0) {
          addIssue(lineNumber, 'error', 'Invalid PlayResX value.', rawLine);
        } else {
          playResX = Math.round(val);
        }
      } else if (lower.startsWith('playresy:')) {
        const val = Number(trimmed.slice('playresy:'.length).trim());
        if (!Number.isFinite(val) || val <= 0) {
          addIssue(lineNumber, 'error', 'Invalid PlayResY value.', rawLine);
        } else {
          playResY = Math.round(val);
        }
      }
      return;
    }

    if (
      (currentSection === '[v4+ styles]' || currentSection === '[v4 styles]') &&
      trimmed.toLowerCase().startsWith('style:')
    ) {
      const styleName = trimmed.slice('style:'.length).trim().split(',')[0]?.trim();
      if (styleName) declaredStyles.add(styleName.toLowerCase());
      return;
    }

    if (currentSection === '[events]' && trimmed.toLowerCase().startsWith('format:')) {
      const cols = trimmed
        .slice('format:'.length)
        .split(',')
        .map((c) => c.trim().toLowerCase());
      if (!cols.includes('name')) {
        addIssue(
          lineNumber,
          'warning',
          'Events Format line is missing the Name field used to group items.',
          rawLine
        );
      }
      return;
    }

    if (trimmed.toLowerCase().startsWith('dialogue:')) {
      const body = trimmed.slice('dialogue:'.length).trimStart();
      const fields = splitDialogueFields(body);
      if (!fields) {
        const count = body.split(',').length;
        addIssue(
          lineNumber,
          'error',
          `Malformed Dialogue line: expected 10 comma-separated fields, found ${count}.`,
          rawLine
        );
        return;
      }

      const startSec = parseAssTimestampStrict(fields[1]);
      const endSec = parseAssTimestampStrict(fields[2]);
      if (startSec === null) {
        addIssue(
          lineNumber,
          'error',
          `Invalid Dialogue start time "${fields[1].trim()}" (expected H:MM:SS.cc).`,
          rawLine
        );
      }
      if (endSec === null) {
        addIssue(
          lineNumber,
          'error',
          `Invalid Dialogue end time "${fields[2].trim()}" (expected H:MM:SS.cc).`,
          rawLine
        );
      }
      if (startSec !== null && endSec !== null) {
        if (endSec <= startSec) {
          addIssue(
            lineNumber,
            'error',
            `Dialogue end time (${formatSec(endSec)}s) must be after start time (${formatSec(startSec)}s).`,
            rawLine
          );
        } else {
          checkDurationBound(lineNumber, endSec, 'Dialogue end', rawLine);
        }
      }

      const styleName = fields[3].trim();
      if (!styleName) {
        addIssue(lineNumber, 'warning', 'Dialogue line has an empty Style field.', rawLine);
      } else if (declaredStyles.size > 0 && !declaredStyles.has(styleName.toLowerCase())) {
        addIssue(
          lineNumber,
          'warning',
          `Unknown Dialogue style "${styleName}" (not listed in V4+ Styles).`,
          rawLine
        );
      }

      const name = fields[4].trim();
      if (name) knownDialogueNames.add(name.toLowerCase());
      return;
    }

    if (!trimmed.startsWith(';')) return;
    const commentBody = trimmed.slice(1).trim();
    const lower = commentBody.toLowerCase();

    if (lower.startsWith('asset:')) {
      const payload = commentBody.slice('asset:'.length).trim();
      const parts = payload.split('|').map((p) => p.trim());
      if (parts.length < 5) {
        addIssue(
          lineNumber,
          'error',
          'Malformed ; asset: line. Expected id|image or video|description|start-end|full or x,y,width|animation.',
          rawLine
        );
        return;
      }

      const id = parts[0];
      if (!id) {
        addIssue(lineNumber, 'error', 'Asset id cannot be empty.', rawLine);
      } else {
        const lowerId = id.toLowerCase();
        const prevLine = seenAssetIds.get(lowerId);
        if (prevLine !== undefined) {
          addIssue(
            lineNumber,
            'error',
            `Duplicate asset id "${id}" (already defined on line ${prevLine}).`,
            rawLine
          );
        } else {
          seenAssetIds.set(lowerId, lineNumber);
        }
      }

      const assetType = parts[1].toLowerCase();
      if (assetType !== 'image' && assetType !== 'video') {
        addIssue(
          lineNumber,
          'error',
          `Invalid asset type "${parts[1]}" (expected "image" or "video").`,
          rawLine
        );
      }

      const range = parseTimeRangeStrict(parts[3]);
      if (!range) {
        addIssue(
          lineNumber,
          'error',
          `Invalid asset time range "${parts[3]}" (expected start-end in seconds).`,
          rawLine
        );
      } else {
        const [s, e] = range;
        if (s < 0) {
          addIssue(lineNumber, 'error', 'Asset start time cannot be negative.', rawLine);
        } else if (e <= s) {
          addIssue(
            lineNumber,
            'error',
            `Asset end time (${formatSec(e)}s) must be after start time (${formatSec(s)}s).`,
            rawLine
          );
        } else {
          checkDurationBound(lineNumber, e, `Asset "${id}" end`, rawLine);
        }
      }

      const placement = parts[4];
      if (placement.toLowerCase() !== 'full') {
        const rawCoords = placement.split(',').map((c) => c.trim());
        const coords = rawCoords.map((c) => (c === '' ? Number.NaN : Number(c)));
        if (coords.length !== 3 || coords.some((n) => !Number.isFinite(n))) {
          addIssue(
            lineNumber,
            'error',
            `Invalid asset placement "${placement}" (expected "full" or "x,y,width").`,
            rawLine
          );
        } else {
          const [x, y, w] = coords;
          if (w <= 0) {
            addIssue(lineNumber, 'error', 'Asset width must be greater than 0.', rawLine);
          } else if (x > CANVAS_WIDTH || y > CANVAS_HEIGHT || x + w < 0) {
            addIssue(
              lineNumber,
              'warning',
              `Asset "${id}" is placed outside the ${CANVAS_WIDTH}x${CANVAS_HEIGHT} canvas.`,
              rawLine
            );
          }
        }
      }

      const animRaw = (parts[5] ?? '').trim();
      if (animRaw && !VALID_ASSET_ANIMATIONS.has(animRaw.toLowerCase())) {
        addIssue(
          lineNumber,
          'error',
          `Unknown asset animation "${animRaw}" (expected float, pop, slide, blurin, or fade).`,
          rawLine
        );
      }
    } else if (lower.startsWith('crop:')) {
      const payload = commentBody.slice('crop:'.length).trim();
      if (!payload) {
        addIssue(lineNumber, 'error', 'Empty ; crop: line.', rawLine);
        return;
      }
      for (const rawEntry of payload.split(',')) {
        const entry = rawEntry.trim();
        if (!entry) continue;
        const sep = entry.includes('>') ? '>' : entry.includes('=') ? '=' : null;
        if (!sep) {
          addIssue(
            lineNumber,
            'error',
            `Invalid crop entry "${entry}" (expected seconds=x or seconds>x).`,
            rawLine
          );
          continue;
        }
        const pieces = entry.split(sep).map((p) => p.trim());
        if (pieces.length !== 2 || !pieces[0] || !pieces[1]) {
          addIssue(lineNumber, 'error', `Malformed crop entry "${entry}".`, rawLine);
          continue;
        }
        const t = Number(pieces[0]);
        const x = Number(pieces[1]);
        if (!Number.isFinite(t) || t < 0) {
          addIssue(
            lineNumber,
            'error',
            `Invalid crop time "${pieces[0]}" (must be 0 or greater).`,
            rawLine
          );
        } else {
          checkDurationBound(lineNumber, t, 'Crop keyframe', rawLine);
        }
        if (!Number.isFinite(x) || x < 0) {
          addIssue(
            lineNumber,
            'error',
            `Invalid crop x position "${pieces[1]}" (must be 0 or greater in source pixels).`,
            rawLine
          );
        }
      }
    } else if (lower.startsWith('zoom:')) {
      const payload = commentBody.slice('zoom:'.length).trim();
      if (!payload) {
        addIssue(lineNumber, 'error', 'Empty ; zoom: line.', rawLine);
        return;
      }
      if (payload.includes('|')) {
        const parts = payload.split('|').map((p) => p.trim());
        if (parts.length < 3) {
          addIssue(
            lineNumber,
            'error',
            'Malformed ; zoom: line. Expected type|start-end|amount|x,y.',
            rawLine
          );
          return;
        }
        if (!VALID_ZOOM_TYPES.has(parts[0].toLowerCase())) {
          addIssue(
            lineNumber,
            'error',
            `Unknown zoom type "${parts[0]}" (expected punch, snap, push, or pull).`,
            rawLine
          );
        }
        const range = parseTimeRangeStrict(parts[1]);
        if (!range) {
          addIssue(
            lineNumber,
            'error',
            `Invalid zoom time range "${parts[1]}" (expected start-end in seconds).`,
            rawLine
          );
        } else {
          const [s, e] = range;
          if (s < 0) {
            addIssue(lineNumber, 'error', 'Zoom start time cannot be negative.', rawLine);
          } else if (e <= s) {
            addIssue(
              lineNumber,
              'error',
              `Zoom end time (${formatSec(e)}s) must be after start time (${formatSec(s)}s).`,
              rawLine
            );
          } else {
            checkDurationBound(lineNumber, e, 'Zoom end', rawLine);
          }
        }
        const amount = Number(parts[2]);
        if (!parts[2] || !Number.isFinite(amount) || amount <= 1.0 || amount > 4.0) {
          addIssue(
            lineNumber,
            'error',
            `Invalid zoom amount "${parts[2]}" (expected a number between 1.01 and 4.0).`,
            rawLine
          );
        }
        if (parts[3]) {
          const rawCoords = parts[3].split(',').map((c) => c.trim());
          const coords = rawCoords.map((c) => (c === '' ? Number.NaN : Number(c)));
          if (coords.length !== 2 || coords.some((n) => !Number.isFinite(n))) {
            addIssue(
              lineNumber,
              'error',
              `Invalid zoom focus point "${parts[3]}" (expected x,y on ${CANVAS_WIDTH}x${CANVAS_HEIGHT}).`,
              rawLine
            );
          } else if (
            coords[0] < 0 ||
            coords[0] > CANVAS_WIDTH ||
            coords[1] < 0 ||
            coords[1] > CANVAS_HEIGHT
          ) {
            addIssue(
              lineNumber,
              'warning',
              `Zoom focus point (${parts[3]}) is outside the ${CANVAS_WIDTH}x${CANVAS_HEIGHT} canvas.`,
              rawLine
            );
          }
        }
      } else {
        // Legacy start-end=factor format
        for (const rawEntry of payload.split(',')) {
          const entry = rawEntry.trim();
          const pieces = entry.split('=').map((p) => p.trim());
          if (pieces.length !== 2) {
            addIssue(
              lineNumber,
              'error',
              `Invalid ; zoom: entry "${entry}" (expected type|start-end|amount|x,y).`,
              rawLine
            );
            continue;
          }
          const range = parseTimeRangeStrict(pieces[0]);
          const amount = Number(pieces[1]);
          if (!range || range[0] < 0 || range[1] <= range[0]) {
            addIssue(lineNumber, 'error', `Invalid zoom time range "${pieces[0]}".`, rawLine);
          } else {
            checkDurationBound(lineNumber, range[1], 'Zoom end', rawLine);
          }
          if (!pieces[1] || !Number.isFinite(amount) || amount <= 1.0 || amount > 4.0) {
            addIssue(
              lineNumber,
              'error',
              `Invalid zoom amount "${pieces[1]}" (expected 1.01 to 4.0).`,
              rawLine
            );
          }
        }
      }
    } else if (lower.startsWith('flash:')) {
      const payload = commentBody.slice('flash:'.length).trim();
      if (!payload) {
        addIssue(lineNumber, 'error', 'Empty ; flash: line.', rawLine);
        return;
      }
      for (const rawToken of payload.split(',')) {
        const token = rawToken.trim();
        if (!token) continue;
        const parts = token.split('|').map((p) => p.trim());
        const t = Number(parts[0]);
        if (!parts[0] || !Number.isFinite(t) || t < 0) {
          addIssue(
            lineNumber,
            'error',
            `Invalid flash time "${parts[0] ?? ''}" (expected seconds >= 0).`,
            rawLine
          );
        } else {
          checkDurationBound(lineNumber, t, 'Flash', rawLine);
        }
        if (parts[1] !== undefined && parts[1] !== '') {
          const strength = Number(parts[1]);
          if (!Number.isFinite(strength) || strength < 0 || strength > 1) {
            addIssue(
              lineNumber,
              'error',
              `Invalid flash strength "${parts[1]}" (expected 0.0 to 1.0).`,
              rawLine
            );
          }
        }
      }
    } else if (lower.startsWith('sfx:')) {
      const payload = commentBody.slice('sfx:'.length).trim();
      const parts = payload.split('|').map((p) => p.trim());
      if (parts.length < 2) {
        addIssue(
          lineNumber,
          'error',
          'Malformed ; sfx: line. Expected id|seconds|volume.',
          rawLine
        );
        return;
      }
      const id = parts[0];
      if (!id) {
        addIssue(lineNumber, 'error', 'Sound effect id cannot be empty.', rawLine);
      }
      const t = Number(parts[1]);
      if (!parts[1] || !Number.isFinite(t) || t < 0) {
        addIssue(
          lineNumber,
          'error',
          `Invalid sound time "${parts[1]}" (expected seconds >= 0).`,
          rawLine
        );
      } else {
        checkDurationBound(lineNumber, t, `Sound "${id}"`, rawLine);
      }
      if (parts[2] !== undefined && parts[2] !== '') {
        const vol = Number(parts[2]);
        if (!Number.isFinite(vol) || vol < 0 || vol > 2) {
          addIssue(
            lineNumber,
            'error',
            `Invalid sound volume "${parts[2]}" (expected 0.0 to 2.0).`,
            rawLine
          );
        }
      }
    } else if (lower.startsWith('style:')) {
      styleDirectives.push({
        lineNumber,
        payload: commentBody.slice('style:'.length).trim(),
        rawLine,
      });
    } else if (lower.startsWith('remove:')) {
      removeDirectives.push({
        lineNumber,
        target: commentBody.slice('remove:'.length).trim(),
        rawLine,
      });
    }
  });

  if (
    playResX !== null &&
    playResY !== null &&
    (playResX !== CANVAS_WIDTH || playResY !== CANVAS_HEIGHT)
  ) {
    addIssue(
      0,
      'warning',
      `Plan canvas is ${playResX}x${playResY}; Director renders at ${CANVAS_WIDTH}x${CANVAS_HEIGHT}.`,
      `PlayResX: ${playResX}, PlayResY: ${playResY}`
    );
  }

  const knownNames = new Set<string>([
    ...seenAssetIds.keys(),
    ...knownDialogueNames,
    ...(existingPlanTargets ?? []).map((t) => t.toLowerCase()),
  ]);

  for (const { lineNumber, payload, rawLine } of styleDirectives) {
    const parts = payload.split('|').map((p) => p.trim());
    const target = parts[0] ?? '';
    if (!target || parts.length < 2) {
      addIssue(
        lineNumber,
        'error',
        'Malformed ; style: line. Expected id or Name|opacity=0.8|intensity=1.0.',
        rawLine
      );
      continue;
    }

    let hasValidProp = false;
    for (const token of parts.slice(1)) {
      if (!token) continue;
      const kv = token.split('=').map((s) => s.trim());
      if (kv.length !== 2 || !kv[1]) {
        addIssue(
          lineNumber,
          'error',
          `Invalid style option "${token}" (expected opacity=... or intensity=...).`,
          rawLine
        );
        continue;
      }
      const num = Number(kv[1]);
      const key = kv[0].toLowerCase();
      if (key === 'opacity') {
        if (!Number.isFinite(num) || num < 0 || num > 1) {
          addIssue(
            lineNumber,
            'error',
            `Invalid opacity "${kv[1]}" (expected 0.0 to 1.0).`,
            rawLine
          );
        } else {
          hasValidProp = true;
        }
      } else if (key === 'intensity') {
        if (!Number.isFinite(num) || num < 0 || num > 3) {
          addIssue(
            lineNumber,
            'error',
            `Invalid intensity "${kv[1]}" (expected 0.0 to 3.0).`,
            rawLine
          );
        } else {
          hasValidProp = true;
        }
      } else {
        addIssue(
          lineNumber,
          'error',
          `Unknown style property "${kv[0]}" (expected opacity or intensity).`,
          rawLine
        );
      }
    }

    if (!hasValidProp) {
      addIssue(
        lineNumber,
        'error',
        `Style line for "${target}" has no valid opacity or intensity setting.`,
        rawLine
      );
    }

    if (!knownNames.has(target.toLowerCase())) {
      addIssue(
        lineNumber,
        'error',
        `Unknown name "${target}" in ; style: (no asset id or Dialogue Name matches it).`,
        rawLine
      );
    }
  }

  const existingTargetsLower = existingPlanTargets
    ? new Set(existingPlanTargets.map((t) => t.toLowerCase()))
    : null;

  for (const { lineNumber, target, rawLine } of removeDirectives) {
    if (!isFixPlan) {
      addIssue(lineNumber, 'error', '"; remove:" is only allowed in fix plans.', rawLine);
    } else if (!target) {
      addIssue(lineNumber, 'error', 'Empty ; remove: target (expected Name or id).', rawLine);
    } else if (existingTargetsLower && !existingTargetsLower.has(target.toLowerCase())) {
      addIssue(
        lineNumber,
        'warning',
        `Unknown name "${target}" in ; remove: (not found in current plan).`,
        rawLine
      );
    }
  }

  issues.sort((a, b) => {
    if (a.lineNumber !== b.lineNumber) return a.lineNumber - b.lineNumber;
    if (a.severity === b.severity) return 0;
    return a.severity === 'error' ? -1 : 1;
  });

  const errorCount = issues.filter((i) => i.severity === 'error').length;
  const warningCount = issues.length - errorCount;

  return {
    issues,
    errorCount,
    warningCount,
    hasErrors: errorCount > 0,
    playResX,
    playResY,
  };
}

export function formatPlanCheckForCopy(report: PlanCheckReport): string {
  return report.issues
    .map((issue) => {
      const level = issue.severity === 'error' ? 'ERROR' : 'WARNING';
      const prefix = issue.lineNumber > 0 ? `Line ${issue.lineNumber}` : 'Plan';
      return issue.rawLine
        ? `[${level}] ${prefix}: ${issue.message}\n  ${issue.rawLine}`
        : `[${level}] ${prefix}: ${issue.message}`;
    })
    .join('\n');
}

export function extractEditableItems(content: string): EditablePlanItem[] {
  const lines = content.split(/\r?\n/);
  const items: EditablePlanItem[] = [];

  const styleLookup = new Map<string, StyleOverride>();
  const hiddenAssetIds = new Set<string>();

  for (const rawLine of lines) {
    const trimmed = rawLine.trim();
    if (trimmed.toLowerCase().startsWith(HIDDEN_MG_PREFIX)) {
      const rest = trimmed.slice(HIDDEN_MG_PREFIX.length);
      const colonIdx = rest.indexOf(':');
      if (colonIdx > 0) {
        hiddenAssetIds.add(rest.slice(0, colonIdx).trim());
      }
    } else if (trimmed.startsWith(';')) {
      const comment = trimmed.slice(1).trim();
      if (comment.toLowerCase().startsWith('style:')) {
        const parsed = parseStyleDirective(comment.slice('style:'.length).trim());
        if (parsed) styleLookup.set(parsed.id.toLowerCase(), parsed);
      }
    }
  }

  interface DialogueEntry {
    lineIndex: number;
    startSec: number;
    endSec: number;
    style: string;
    name: string;
    textField: string;
  }

  const motionGroups = new Map<string, DialogueEntry[]>();
  const captionGroups = new Map<string, DialogueEntry[]>();

  lines.forEach((rawLine, idx) => {
    const trimmed = rawLine.trim();
    if (trimmed.startsWith(';')) {
      const comment = trimmed.slice(1).trim();
      if (comment.toLowerCase().startsWith('asset:')) {
        const asset = parseAssetDirective(comment.slice('asset:'.length).trim());
        if (asset) {
          const isFull = asset.placement.kind === 'full';
          const st = styleLookup.get(asset.id.toLowerCase());
          items.push({
            key: `asset_${asset.id}_${idx}`,
            category: 'b_roll',
            label: asset.description,
            groupName: asset.id,
            startSec: asset.startSec,
            endSec: asset.endSec,
            posX: asset.placement.kind === 'box' ? asset.placement.x : 0,
            posY: asset.placement.kind === 'box' ? asset.placement.y : 0,
            widthPx: asset.placement.kind === 'box' ? asset.placement.width : 1080,
            isDurationLocked: asset.type === 'video',
            isFullScreen: isFull,
            lineIndices: [idx],
            assetId: asset.id,
            animation: asset.animation ?? 'none',
            opacity: st?.opacity ?? 1,
            intensity: st?.intensity ?? 1,
            isReplacedGraphic: hiddenAssetIds.has(asset.id),
          });
        }
      }
      return;
    }

    if (trimmed.toLowerCase().startsWith('dialogue:')) {
      const fields = splitDialogueFields(trimmed.slice('dialogue:'.length).trimStart());
      if (!fields) return;
      const startSec = parseAssTimestamp(fields[1]);
      const endSec = parseAssTimestamp(fields[2]);
      const style = fields[3].trim();
      const name = fields[4].trim();
      const textField = fields[9];

      const isCaption = style.toUpperCase() === 'C';
      const prefix = isCaption ? 'cap' : 'mg';
      const groupKey = name ? `${prefix}_${name}` : `${prefix}_line_${idx}`;
      const bucket = isCaption ? captionGroups : motionGroups;
      const list = bucket.get(groupKey) ?? [];
      list.push({ lineIndex: idx, startSec, endSec, style, name, textField });
      bucket.set(groupKey, list);
    }
  });

  const pushDialogueGroups = (
    groups: Map<string, DialogueEntry[]>,
    category: TimelineTrackCategory
  ) => {
    groups.forEach((entries, key) => {
      const minStart = Math.min(...entries.map((e) => e.startSec));
      const maxEnd = Math.max(...entries.map((e) => e.endSec));
      const first = entries[0];
      const fallbackLabel =
        cleanAssDialogueText(first.textField).replace(/\n/g, ' ') ||
        (category === 'captions' ? 'Caption' : 'Motion graphic');
      const coords = extractCoords(
        first.textField,
        category === 'captions' ? 1620 : 960
      );
      const idForStyle = first.name || key;
      const st = styleLookup.get(idForStyle.toLowerCase());

      items.push({
        key,
        category,
        label: first.name || fallbackLabel,
        groupName: first.name || undefined,
        startSec: minStart,
        endSec: maxEnd,
        posX: coords.x,
        posY: coords.y,
        widthPx: 360,
        isDurationLocked: false,
        isFullScreen: false,
        lineIndices: entries.map((e) => e.lineIndex),
        animation: detectAssAnimation(first.textField),
        opacity: st?.opacity ?? 1,
        intensity: st?.intensity ?? 1,
      });
    });
  };

  pushDialogueGroups(motionGroups, 'motion_graphics');
  pushDialogueGroups(captionGroups, 'captions');

  return items.sort((a, b) => a.startSec - b.startSec);
}

export function extractCaptionLines(content: string): EditableCaptionLine[] {
  const result: EditableCaptionLine[] = [];
  content.split(/\r?\n/).forEach((rawLine, idx) => {
    const trimmed = rawLine.trim();
    if (!trimmed.toLowerCase().startsWith('dialogue:')) return;
    const fields = splitDialogueFields(trimmed.slice('dialogue:'.length).trimStart());
    if (!fields) return;
    if (fields[3].trim().toUpperCase() !== 'C') return;
    const rawText = fields[9];
    result.push({
      lineIndex: idx,
      startSec: parseAssTimestamp(fields[1]),
      endSec: parseAssTimestamp(fields[2]),
      plainText: cleanAssDialogueText(rawText),
      rawText,
      name: fields[4].trim(),
    });
  });
  return result.sort((a, b) => a.startSec - b.startSec);
}

export function updateCaptionLine(
  content: string,
  lineIndex: number,
  newPlainText: string,
  newStartSec: number,
  newEndSec: number
): string {
  const lines = content.split(/\r?\n/);
  const raw = lines[lineIndex];
  if (!raw) return content;
  const trimmed = raw.trim();
  if (!trimmed.toLowerCase().startsWith('dialogue:')) return content;

  const prefix = `${raw.slice(0, raw.indexOf(':') + 1)} `;
  const fields = splitDialogueFields(trimmed.slice(trimmed.indexOf(':') + 1).trimStart());
  if (!fields) return content;

  const safeStart = Math.max(0, newStartSec);
  const safeEnd = Math.max(safeStart + 0.05, newEndSec);
  fields[1] = formatAssTimestamp(safeStart);
  fields[2] = formatAssTimestamp(safeEnd);

  // Preserve every {...} override tag block in order while replacing the spoken words.
  const originalText = fields[9];
  const tagBlocks = originalText.match(/\{[^}]*\}/g) ?? [];
  const assWords = newPlainText.trim().replace(/\r?\n/g, '\\N');

  if (tagBlocks.length === 0) {
    fields[9] = assWords;
  } else if (tagBlocks.length === 1 && originalText.startsWith('{')) {
    fields[9] = `${tagBlocks[0]}${assWords}`;
  } else {
    // Keep all leading tags before the words and any inline/trailing tags intact.
    const leading = originalText.match(/^(\{[^}]*\})+/)?.[0] ?? '';
    const remainder = originalText.slice(leading.length);
    const trailingTags = remainder.match(/\{[^}]*\}/g)?.join('') ?? '';
    fields[9] = `${leading}${assWords}${trailingTags}`;
  }

  lines[lineIndex] = prefix + fields.join(',');
  return lines.join('\n');
}

export function updateStyleOverride(
  content: string,
  id: string,
  opacity?: number,
  intensity?: number
): string {
  const cleanId = id.trim();
  if (!cleanId) return content;
  const lines = content.split(/\r?\n/);

  let existingIdx = -1;
  let prevOpacity: number | undefined;
  let prevIntensity: number | undefined;

  for (let i = 0; i < lines.length; i++) {
    const trimmed = lines[i].trim();
    if (!trimmed.startsWith(';')) continue;
    const comment = trimmed.slice(1).trim();
    if (!comment.toLowerCase().startsWith('style:')) continue;
    const parsed = parseStyleDirective(comment.slice('style:'.length).trim());
    if (parsed && parsed.id.toLowerCase() === cleanId.toLowerCase()) {
      existingIdx = i;
      prevOpacity = parsed.opacity;
      prevIntensity = parsed.intensity;
      break;
    }
  }

  const nextOpacity = opacity !== undefined ? Math.max(0, Math.min(1, opacity)) : prevOpacity;
  const nextIntensity = intensity !== undefined ? Math.max(0, Math.min(3, intensity)) : prevIntensity;

  const parts = [cleanId];
  if (nextOpacity !== undefined) {
    parts.push(`opacity=${Number(nextOpacity.toFixed(2))}`);
  }
  if (nextIntensity !== undefined) {
    parts.push(`intensity=${Number(nextIntensity.toFixed(2))}`);
  }
  if (parts.length === 1) return content;

  const directive = `; style: ${parts.join('|')}`;
  if (existingIdx >= 0) {
    lines[existingIdx] = directive;
    return lines.join('\n');
  }

  const insertIdx = lines.findIndex((l) => l.trim().toLowerCase().startsWith('[events]'));
  if (insertIdx >= 0) {
    lines.splice(insertIdx + 1, 0, directive);
  } else {
    lines.push(directive);
  }
  return lines.join('\n');
}

export function updateCropKeyframe(
  content: string,
  timeSec: number,
  xPixels: number,
  mode: CropMode
): string {
  const lines = content.split(/\r?\n/);
  const existing = parseAssPlan(content).cropKeyframes;
  const roundedTime = Number(Math.max(0, timeSec).toFixed(3));
  const roundedX = Math.max(0, Math.round(xPixels));

  const updatedList: CropKeyframe[] = [...existing];
  const matchIdx = updatedList.findIndex((kf) => Math.abs(kf.timeSec - roundedTime) < 0.08);
  if (matchIdx >= 0) {
    updatedList[matchIdx] = { timeSec: updatedList[matchIdx].timeSec, xPixels: roundedX, mode };
  } else {
    updatedList.push({ timeSec: roundedTime, xPixels: roundedX, mode });
  }
  updatedList.sort((a, b) => a.timeSec - b.timeSec);

  const formatted = updatedList
    .map((kf) => `${formatSec(kf.timeSec)}${kf.mode === 'glide' ? '>' : '='}${Math.round(kf.xPixels)}`)
    .join(', ');
  const directive = `; crop: ${formatted}`;

  let replaced = false;
  const nextLines: string[] = [];
  for (const line of lines) {
    const trimmed = line.trim();
    if (trimmed.startsWith(';') && trimmed.slice(1).trim().toLowerCase().startsWith('crop:')) {
      if (!replaced) {
        nextLines.push(directive);
        replaced = true;
      }
      continue;
    }
    nextLines.push(line);
  }

  if (!replaced) {
    const insertIdx = nextLines.findIndex((l) => l.trim().toLowerCase().startsWith('[events]'));
    if (insertIdx >= 0) {
      nextLines.splice(insertIdx + 1, 0, directive);
    } else {
      nextLines.push(directive);
    }
  }

  return nextLines.join('\n');
}

export function changeItemAnimation(
  content: string,
  item: EditablePlanItem,
  animation: AssetAnimation
): string {
  const lines = content.split(/\r?\n/);

  if (item.category === 'b_roll') {
    const idx = item.lineIndices[0];
    if (idx === undefined || !lines[idx]) return content;
    const comment = lines[idx].trim().slice(1).trim();
    if (!comment.toLowerCase().startsWith('asset:')) return content;
    const payload = comment.slice('asset:'.length).trim();
    const parts = payload.split('|').map((p) => p.trim());
    if (parts.length < 5) return content;
    const base = parts.slice(0, 5);
    if (animation !== 'none') {
      base.push(animation);
    }
    lines[idx] = `; asset: ${base.join('|')}`;
    return lines.join('\n');
  }

  for (const idx of item.lineIndices) {
    const raw = lines[idx];
    if (!raw) continue;
    const trimmed = raw.trim();
    if (!trimmed.toLowerCase().startsWith('dialogue:')) continue;
    const prefix = `${raw.slice(0, raw.indexOf(':') + 1)} `;
    const fields = splitDialogueFields(trimmed.slice(trimmed.indexOf(':') + 1).trimStart());
    if (!fields) continue;
    fields[9] = rewriteDialogueAnimationTags(fields[9], animation, item.posX, item.posY);
    lines[idx] = prefix + fields.join(',');
  }
  return lines.join('\n');
}

export function replaceMotionGraphicWithAsset(
  content: string,
  item: EditablePlanItem,
  assetId: string,
  assetType: 'image' | 'video',
  description: string
): string {
  const lines = content.split(/\r?\n/);
  const targetIndices = new Set(item.lineIndices);
  const nextLines: string[] = [];
  let insertedAsset = false;

  const boxSize = Math.max(200, Math.min(920, item.widthPx || 420));
  const boxX = Math.max(0, Math.min(1080 - boxSize, Math.round(item.posX - boxSize / 2)));
  const boxY = Math.max(0, Math.min(1920 - boxSize, Math.round(item.posY - boxSize / 2)));
  const animSuffix = item.animation && item.animation !== 'none' ? `|${item.animation}` : '';
  const assetDirective = `; asset: ${assetId}|${assetType}|${description}|${formatSec(item.startSec)}-${formatSec(item.endSec)}|${boxX},${boxY},${boxSize}${animSuffix}`;

  lines.forEach((raw, idx) => {
    if (targetIndices.has(idx)) {
      nextLines.push(`${HIDDEN_MG_PREFIX}${assetId}: ${raw}`);
      if (!insertedAsset) {
        nextLines.push(assetDirective);
        insertedAsset = true;
      }
    } else {
      nextLines.push(raw);
    }
  });

  if (!insertedAsset) {
    nextLines.push(assetDirective);
  }
  return nextLines.join('\n');
}

export function restoreHiddenMotionGraphic(content: string, assetId: string): string {
  const marker = `${HIDDEN_MG_PREFIX}${assetId}: `;
  const lines = content.split(/\r?\n/);
  const nextLines: string[] = [];

  for (const raw of lines) {
    const trimmed = raw.trim();
    if (trimmed.startsWith(marker)) {
      nextLines.push(trimmed.slice(marker.length));
      continue;
    }
    if (trimmed.startsWith(';')) {
      const comment = trimmed.slice(1).trim();
      if (comment.toLowerCase().startsWith('asset:')) {
        const asset = parseAssetDirective(comment.slice('asset:'.length).trim());
        if (asset && asset.id === assetId) {
          continue;
        }
      }
    }
    nextLines.push(raw);
  }
  return nextLines.join('\n');
}

export function applyTimingChange(
  content: string,
  item: EditablePlanItem,
  newStartSec: number,
  newEndSec: number
): string {
  const lines = content.split(/\r?\n/);
  const oldDuration = Math.max(0.05, item.endSec - item.startSec);
  const clampedStart = Math.max(0, newStartSec);
  const clampedEnd = Math.max(clampedStart + 0.1, newEndSec);
  const newDuration = clampedEnd - clampedStart;
  const deltaStart = clampedStart - item.startSec;

  if (item.category === 'b_roll') {
    const idx = item.lineIndices[0];
    if (idx === undefined || !lines[idx]) return content;
    const comment = lines[idx].trim().slice(1).trim();
    const payload = comment.slice('asset:'.length).trim();
    const parts = payload.split('|').map((p) => p.trim());
    if (parts.length >= 5) {
      parts[3] = `${formatSec(clampedStart)}-${formatSec(clampedEnd)}`;
      lines[idx] = `; asset: ${parts.join('|')}`;
    }
  } else {
    const isPureShift = Math.abs(newDuration - oldDuration) < 0.02;
    const scale = oldDuration > 0.05 ? newDuration / oldDuration : 1;

    for (const idx of item.lineIndices) {
      const raw = lines[idx];
      if (!raw) continue;
      const trimmed = raw.trim();
      if (!trimmed.toLowerCase().startsWith('dialogue:')) continue;
      const prefix = `${raw.slice(0, raw.indexOf(':') + 1)} `;
      const fields = splitDialogueFields(trimmed.slice(trimmed.indexOf(':') + 1).trimStart());
      if (!fields) continue;

      const s = parseAssTimestamp(fields[1]);
      const e = parseAssTimestamp(fields[2]);
      const updatedS = isPureShift
        ? Math.max(0, s + deltaStart)
        : Math.max(0, clampedStart + (s - item.startSec) * scale);
      const updatedE = isPureShift
        ? Math.max(updatedS + 0.05, e + deltaStart)
        : Math.max(updatedS + 0.05, clampedStart + (e - item.startSec) * scale);

      fields[1] = formatAssTimestamp(updatedS);
      fields[2] = formatAssTimestamp(updatedE);
      lines[idx] = prefix + fields.join(',');
    }
  }

  return lines.join('\n');
}

export function applyPositionChange(
  content: string,
  item: EditablePlanItem,
  newX: number,
  newY: number
): string {
  const lines = content.split(/\r?\n/);
  const dx = newX - item.posX;
  const dy = newY - item.posY;

  if (item.category === 'b_roll') {
    const idx = item.lineIndices[0];
    if (idx === undefined || !lines[idx]) return content;
    const comment = lines[idx].trim().slice(1).trim();
    const payload = comment.slice('asset:'.length).trim();
    const parts = payload.split('|').map((p) => p.trim());
    if (parts.length >= 5 && parts[4].toLowerCase() !== 'full') {
      const clampedX = Math.max(0, Math.min(1080, Math.round(newX)));
      const clampedY = Math.max(0, Math.min(1920, Math.round(newY)));
      parts[4] = `${clampedX},${clampedY},${item.widthPx}`;
      lines[idx] = `; asset: ${parts.join('|')}`;
    }
  } else {
    for (const idx of item.lineIndices) {
      const raw = lines[idx];
      if (!raw) continue;
      const trimmed = raw.trim();
      if (!trimmed.toLowerCase().startsWith('dialogue:')) continue;
      const prefix = `${raw.slice(0, raw.indexOf(':') + 1)} `;
      const fields = splitDialogueFields(trimmed.slice(trimmed.indexOf(':') + 1).trimStart());
      if (!fields) continue;

      fields[9] = translateCoords(fields[9], dx, dy, Math.round(newX), Math.round(newY));
      lines[idx] = prefix + fields.join(',');
    }
  }

  return lines.join('\n');
}

export function deletePlanItem(content: string, item: EditablePlanItem): string {
  const toRemove = new Set(item.lineIndices);
  return content
    .split(/\r?\n/)
    .filter((_, idx) => !toRemove.has(idx))
    .join('\n');
}

export function previewAndMergeFixPlan(currentContent: string, fixContent: string): FixPlanDiff {
  const fixLines = fixContent.split(/\r?\n/);

  const removeNames = new Set<string>();
  const fixDialoguesByName = new Map<string, string[]>();
  const fixAssetsById = new Map<string, string>();
  const fixStylesById = new Map<string, string>();
  let fixCropLine: string | null = null;
  let fixZoomLine: string | null = null;
  let fixFlashLine: string | null = null;

  for (const raw of fixLines) {
    const trimmed = raw.trim();
    if (!trimmed) continue;
    if (trimmed.startsWith(';')) {
      const comment = trimmed.slice(1).trim();
      const lower = comment.toLowerCase();
      if (lower.startsWith('remove:')) {
        const name = comment.slice('remove:'.length).trim();
        if (name) removeNames.add(name);
      } else if (lower.startsWith('asset:')) {
        const asset = parseAssetDirective(comment.slice('asset:'.length).trim());
        if (asset) fixAssetsById.set(asset.id, raw);
      } else if (lower.startsWith('style:')) {
        const st = parseStyleDirective(comment.slice('style:'.length).trim());
        if (st) fixStylesById.set(st.id.toLowerCase(), raw);
      } else if (lower.startsWith('crop:')) {
        fixCropLine = raw;
      } else if (lower.startsWith('zoom:')) {
        fixZoomLine = raw;
      } else if (lower.startsWith('flash:')) {
        fixFlashLine = raw;
      }
      continue;
    }
    if (trimmed.toLowerCase().startsWith('dialogue:')) {
      const fields = splitDialogueFields(trimmed.slice('dialogue:'.length).trimStart());
      const name = fields?.[4].trim();
      if (name) {
        const bucket = fixDialoguesByName.get(name) ?? [];
        bucket.push(raw);
        fixDialoguesByName.set(name, bucket);
      }
    }
  }

  const replacing: string[] = [];
  const adding: string[] = [];
  const removing: string[] = [];

  const seenDialogues = new Set<string>();
  const seenAssets = new Set<string>();
  const seenStyles = new Set<string>();
  const insertedDialogues = new Set<string>();
  const insertedAssets = new Set<string>();
  const insertedStyles = new Set<string>();

  const existingDialogueNames = new Set<string>();
  const existingAssetIds = new Set<string>();

  const currentLines = currentContent.split(/\r?\n/);
  for (const raw of currentLines) {
    const trimmed = raw.trim();
    if (trimmed.toLowerCase().startsWith('dialogue:')) {
      const fields = splitDialogueFields(trimmed.slice('dialogue:'.length).trimStart());
      const name = fields?.[4].trim();
      if (name) existingDialogueNames.add(name);
    } else if (trimmed.startsWith(';') && trimmed.slice(1).trim().toLowerCase().startsWith('asset:')) {
      const asset = parseAssetDirective(trimmed.slice(1).trim().slice('asset:'.length).trim());
      if (asset) existingAssetIds.add(asset.id);
    }
  }

  const outputLines: string[] = [];

  for (const raw of currentLines) {
    const trimmed = raw.trim();
    if (trimmed.toLowerCase().startsWith('dialogue:')) {
      const fields = splitDialogueFields(trimmed.slice('dialogue:'.length).trimStart());
      const name = fields?.[4].trim();
      if (name && removeNames.has(name)) {
        if (!seenDialogues.has(name)) {
          removing.push(`Graphic / caption: ${name}`);
          seenDialogues.add(name);
        }
        continue;
      }
      if (name && fixDialoguesByName.has(name)) {
        if (!insertedDialogues.has(name)) {
          replacing.push(`Graphic / caption: ${name}`);
          outputLines.push(...(fixDialoguesByName.get(name) ?? []));
          insertedDialogues.add(name);
        }
        continue;
      }
      outputLines.push(raw);
      continue;
    }

    if (trimmed.startsWith(';')) {
      const comment = trimmed.slice(1).trim();
      const lower = comment.toLowerCase();
      if (lower.startsWith('asset:')) {
        const asset = parseAssetDirective(comment.slice('asset:'.length).trim());
        if (asset) {
          if (removeNames.has(asset.id)) {
            if (!seenAssets.has(asset.id)) {
              removing.push(`Asset: ${asset.id}`);
              seenAssets.add(asset.id);
            }
            continue;
          }
          if (fixAssetsById.has(asset.id)) {
            if (!insertedAssets.has(asset.id)) {
              replacing.push(`Asset: ${asset.id}`);
              outputLines.push(fixAssetsById.get(asset.id)!);
              insertedAssets.add(asset.id);
            }
            continue;
          }
        }
      } else if (lower.startsWith('sfx:')) {
        const sfx = parseSfxDirective(comment.slice('sfx:'.length).trim());
        if (sfx && removeNames.has(sfx.id)) {
          if (!seenAssets.has(`sfx_${sfx.id}`)) {
            removing.push(`Sound: ${sfx.id}`);
            seenAssets.add(`sfx_${sfx.id}`);
          }
          continue;
        }
      } else if (lower.startsWith('style:')) {
        const st = parseStyleDirective(comment.slice('style:'.length).trim());
        if (st && fixStylesById.has(st.id.toLowerCase())) {
          if (!insertedStyles.has(st.id.toLowerCase())) {
            replacing.push(`Style: ${st.id}`);
            outputLines.push(fixStylesById.get(st.id.toLowerCase())!);
            insertedStyles.add(st.id.toLowerCase());
          }
          seenStyles.add(st.id.toLowerCase());
          continue;
        }
      } else if (lower.startsWith('crop:') && fixCropLine) {
        replacing.push('Crop keyframes');
        outputLines.push(fixCropLine);
        fixCropLine = null;
        continue;
      } else if (lower.startsWith('zoom:') && fixZoomLine) {
        replacing.push('Zoom effects');
        outputLines.push(fixZoomLine);
        fixZoomLine = null;
        continue;
      } else if (lower.startsWith('flash:') && fixFlashLine) {
        replacing.push('Flash effects');
        outputLines.push(fixFlashLine);
        fixFlashLine = null;
        continue;
      }
    }

    outputLines.push(raw);
  }

  // Append newly added items from the fix plan.
  fixAssetsById.forEach((line, id) => {
    if (!insertedAssets.has(id)) {
      if (!existingAssetIds.has(id)) adding.push(`Asset: ${id}`);
      outputLines.push(line);
    }
  });
  fixStylesById.forEach((line, idLower) => {
    if (!insertedStyles.has(idLower)) {
      if (!seenStyles.has(idLower)) adding.push(`Style: ${idLower}`);
      outputLines.push(line);
    }
  });
  if (fixCropLine) {
    adding.push('Crop keyframes');
    outputLines.push(fixCropLine);
  }
  if (fixZoomLine) {
    adding.push('Zoom effects');
    outputLines.push(fixZoomLine);
  }
  if (fixFlashLine) {
    adding.push('Flash effects');
    outputLines.push(fixFlashLine);
  }
  fixDialoguesByName.forEach((groupLines, name) => {
    if (!insertedDialogues.has(name)) {
      if (!existingDialogueNames.has(name)) adding.push(`Graphic / caption: ${name}`);
      outputLines.push(...groupLines);
    }
  });

  return {
    replacing,
    adding,
    removing,
    mergedPlanText: outputLines.join('\n'),
  };
}
