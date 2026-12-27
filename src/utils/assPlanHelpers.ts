import type {
  AssetPlacement,
  EditablePlanItem,
  FlashEffect,
  SfxEvent,
  ZoomEffect,
} from '../types/project';

function formatAssTime(sec: number): string {
  const clamped = Math.max(0, sec);
  const csTotal = Math.round(clamped * 100);
  const cs = csTotal % 100;
  const totalSec = Math.floor(csTotal / 100);
  const s = totalSec % 60;
  const totalMin = Math.floor(totalSec / 60);
  const m = totalMin % 60;
  const h = Math.floor(totalMin / 60);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${h}:${pad(m)}:${pad(s)}.${pad(cs)}`;
}

function parseAssTime(value: string): number {
  const parts = value.trim().split(':');
  if (parts.length !== 3) return 0;
  const h = Number(parts[0]) || 0;
  const m = Number(parts[1]) || 0;
  const s = Number(parts[2]) || 0;
  return h * 3600 + m * 60 + s;
}

function findAssetLineIndex(lines: string[], assetId: string): number {
  const prefix = `; asset:`;
  return lines.findIndex((raw) => {
    const t = raw.trim();
    if (!t.toLowerCase().startsWith(prefix)) return false;
    const parts = t.slice(prefix.length).split('|');
    return parts[0]?.trim() === assetId;
  });
}

function ensureEventsSection(lines: string[]): number {
  const eventsIdx = lines.findIndex((l) => l.trim().toLowerCase() === '[events]');
  if (eventsIdx >= 0) return eventsIdx;
  lines.push('', '[Events]');
  return lines.length - 1;
}

export function updateAssetPlacement(
  content: string,
  assetId: string,
  placement: AssetPlacement
): string {
  const lines = content.split(/\r?\n/);
  const idx = findAssetLineIndex(lines, assetId);
  if (idx < 0) return content;

  const trimmed = lines[idx].trim();
  const parts = trimmed.slice('; asset:'.length).split('|').map((p) => p.trim());
  while (parts.length < 5) parts.push('');
  parts[4] =
    placement.kind === 'full'
      ? 'full'
      : `${Math.round(placement.x)},${Math.round(placement.y)},${Math.round(placement.width)}`;
  lines[idx] = `; asset: ${parts.join('|')}`;
  return lines.join('\n');
}

export function duplicatePlanItem(content: string, item: EditablePlanItem): string {
  const lines = content.split(/\r?\n/);

  if (item.assetId) {
    const idx = findAssetLineIndex(lines, item.assetId);
    if (idx < 0) return content;
    const trimmed = lines[idx].trim();
    const parts = trimmed.slice('; asset:'.length).split('|').map((p) => p.trim());
    const dur = Math.max(0.5, item.endSec - item.startSec);
    const nextStart = item.endSec;
    const nextEnd = nextStart + dur;
    parts[0] = `${parts[0]}_copy`;
    parts[3] = `${nextStart.toFixed(2)}-${nextEnd.toFixed(2)}`;
    lines.splice(idx + 1, 0, `; asset: ${parts.join('|')}`);
    return lines.join('\n');
  }

  if (item.lineIndices.length === 0) return content;
  const dur = Math.max(0.2, item.endSec - item.startSec);
  const newLines: string[] = [];
  for (const lineIdx of item.lineIndices) {
    const line = lines[lineIdx];
    if (!line || !line.trim().startsWith('Dialogue:')) continue;
    const body = line.slice(line.indexOf(':') + 1);
    const parts = body.split(',');
    if (parts.length < 10) continue;
    const origStart = parseAssTime(parts[1]);
    const origEnd = parseAssTime(parts[2]);
    parts[1] = formatAssTime(origStart + dur);
    parts[2] = formatAssTime(origEnd + dur);
    if (parts[4]?.trim()) {
      parts[4] = `${parts[4].trim()} Copy`;
    }
    newLines.push(`Dialogue: ${parts.join(',')}`);
  }
  if (newLines.length === 0) return content;
  const insertAt = Math.max(...item.lineIndices) + 1;
  lines.splice(insertAt, 0, ...newLines);
  return lines.join('\n');
}

export function splitPlanItemAtTime(
  content: string,
  item: EditablePlanItem,
  splitSec: number
): string {
  if (item.isDurationLocked) return content;
  const clamped = Math.max(item.startSec + 0.15, Math.min(item.endSec - 0.15, splitSec));
  if (clamped <= item.startSec + 0.12 || clamped >= item.endSec - 0.12) return content;

  const lines = content.split(/\r?\n/);

  if (item.assetId) {
    const idx = findAssetLineIndex(lines, item.assetId);
    if (idx < 0) return content;
    const parts = lines[idx].trim().slice('; asset:'.length).split('|').map((p) => p.trim());
    if (parts.length < 5) return content;
    const first = [...parts];
    const second = [...parts];
    first[3] = `${item.startSec.toFixed(2)}-${clamped.toFixed(2)}`;
    second[0] = `${parts[0]}_2`;
    second[3] = `${clamped.toFixed(2)}-${item.endSec.toFixed(2)}`;
    lines.splice(idx, 1, `; asset: ${first.join('|')}`, `; asset: ${second.join('|')}`);
    return lines.join('\n');
  }

  const additions: { after: number; text: string }[] = [];
  for (const lineIdx of item.lineIndices) {
    const raw = lines[lineIdx];
    if (!raw || !raw.trim().startsWith('Dialogue:')) continue;
    const body = raw.slice(raw.indexOf(':') + 1);
    const parts = body.split(',');
    if (parts.length < 10) continue;
    const s = parseAssTime(parts[1]);
    const e = parseAssTime(parts[2]);
    if (clamped > s + 0.1 && clamped < e - 0.1) {
      const firstParts = [...parts];
      const secondParts = [...parts];
      firstParts[2] = formatAssTime(clamped);
      secondParts[1] = formatAssTime(clamped);
      lines[lineIdx] = `Dialogue: ${firstParts.join(',')}`;
      additions.push({ after: lineIdx, text: `Dialogue: ${secondParts.join(',')}` });
    }
  }
  for (const add of additions.reverse()) {
    lines.splice(add.after + 1, 0, add.text);
  }
  return lines.join('\n');
}

export function upsertZoomEffect(content: string, zoom: ZoomEffect, replaceIndex?: number): string {
  const lines = content.split(/\r?\n/);
  const zoomType = zoom.type ?? 'punch';
  const focusX = Math.round(zoom.focusX ?? 540);
  const focusY = Math.round(zoom.focusY ?? 960);
  const formatted = `; zoom: ${zoomType}|${zoom.startSec.toFixed(2)}-${zoom.endSec.toFixed(2)}|${zoom.factor.toFixed(2)}|${focusX},${focusY}`;

  let foundCount = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].trim().toLowerCase().startsWith('; zoom:')) {
      if (replaceIndex === undefined && foundCount === 0) {
        lines[i] = formatted;
        return lines.join('\n');
      }
      if (replaceIndex !== undefined && foundCount === replaceIndex) {
        lines[i] = formatted;
        return lines.join('\n');
      }
      foundCount++;
    }
  }
  const eventsIdx = ensureEventsSection(lines);
  lines.splice(eventsIdx, 0, formatted);
  return lines.join('\n');
}

export function upsertFlashEffect(content: string, flash: FlashEffect, replaceIndex?: number): string {
  const lines = content.split(/\r?\n/);
  const strength = Math.max(0.1, Math.min(1, flash.strength ?? 0.8));
  const formatted = `; flash: ${flash.timeSec.toFixed(2)}|${strength.toFixed(2)}`;

  let foundCount = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].trim().toLowerCase().startsWith('; flash:')) {
      if (replaceIndex === undefined && foundCount === 0) {
        lines[i] = formatted;
        return lines.join('\n');
      }
      if (replaceIndex !== undefined && foundCount === replaceIndex) {
        lines[i] = formatted;
        return lines.join('\n');
      }
      foundCount++;
    }
  }
  const eventsIdx = ensureEventsSection(lines);
  lines.splice(eventsIdx, 0, formatted);
  return lines.join('\n');
}

export function upsertSfxEvent(content: string, sfx: SfxEvent, replaceIndex?: number): string {
  const lines = content.split(/\r?\n/);
  const vol = Math.max(0, Math.min(1, sfx.volume));
  const formatted = `; sfx: ${sfx.id}|${sfx.timeSec.toFixed(2)}|${vol.toFixed(2)}`;

  let foundCount = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].trim().toLowerCase().startsWith('; sfx:')) {
      if (replaceIndex === undefined && foundCount === 0) {
        lines[i] = formatted;
        return lines.join('\n');
      }
      if (replaceIndex !== undefined && foundCount === replaceIndex) {
        lines[i] = formatted;
        return lines.join('\n');
      }
      foundCount++;
    }
  }
  const eventsIdx = ensureEventsSection(lines);
  lines.splice(eventsIdx, 0, formatted);
  return lines.join('\n');
}

export function updateCaptionOverrideTags(
  content: string,
  lineIndex: number,
  updates: {
    fontName?: string;
    assColor?: string; // e.g. "&H0048C8F5&" for Gold, "&H00FFFFFF&" for White
    fontSizePx?: number;
  }
): string {
  const lines = content.split(/\r?\n/);
  const raw = lines[lineIndex];
  if (!raw || !raw.trim().startsWith('Dialogue:')) return content;

  const colonIdx = raw.indexOf(':');
  const body = raw.slice(colonIdx + 1);
  const parts = body.split(',');
  if (parts.length < 10) return content;

  let text = parts.slice(9).join(',');
  const leadMatch = text.match(/^(\{[^}]*\})/);
  let tagBlock = leadMatch ? leadMatch[1].slice(1, -1) : '';
  const rest = leadMatch ? text.slice(leadMatch[1].length) : text;

  if (updates.fontName !== undefined) {
    tagBlock = tagBlock.replace(/\\fn[^\\}]*/g, '');
    tagBlock = `${tagBlock}\\fn${updates.fontName}`;
  }
  if (updates.assColor !== undefined) {
    tagBlock = tagBlock.replace(/\\(?:1)?c&H[0-9A-Fa-f]+&?/g, '');
    tagBlock = `${tagBlock}\\c${updates.assColor}`;
  }
  if (updates.fontSizePx !== undefined) {
    tagBlock = tagBlock.replace(/\\fs\d+(?:\.\d+)?/g, '');
    tagBlock = `${tagBlock}\\fs${Math.round(updates.fontSizePx)}`;
  }

  text = tagBlock ? `{${tagBlock}}${rest}` : rest;
  parts.splice(9, parts.length - 9, text);
  lines[lineIndex] = `Dialogue:${parts.join(',')}`;
  return lines.join('\n');
}

export interface PlanListEntry {
  key: string;
  lineIndex: number;
  kind: 'crop' | 'zoom' | 'flash' | 'asset' | 'sfx' | 'style' | 'dialogue';
  label: string;
  summary: string;
  rawLine: string;
}

export function listPlanEntries(content: string): PlanListEntry[] {
  const entries: PlanListEntry[] = [];
  const lines = content.split(/\r?\n/);
  lines.forEach((raw, idx) => {
    const t = raw.trim();
    const low = t.toLowerCase();
    if (low.startsWith('; crop:')) {
      entries.push({ key: `crop_${idx}`, lineIndex: idx, kind: 'crop', label: t, summary: 'Crop', rawLine: t });
    } else if (low.startsWith('; zoom:')) {
      entries.push({ key: `zoom_${idx}`, lineIndex: idx, kind: 'zoom', label: t, summary: 'Zoom', rawLine: t });
    } else if (low.startsWith('; flash:')) {
      entries.push({ key: `flash_${idx}`, lineIndex: idx, kind: 'flash', label: t, summary: 'Flash', rawLine: t });
    } else if (low.startsWith('; asset:')) {
      const parts = t.slice('; asset:'.length).split('|');
      entries.push({
        key: `asset_${idx}`,
        lineIndex: idx,
        kind: 'asset',
        label: `; asset: ${(parts[0] ?? '').trim()}|${(parts[1] ?? '').trim()}`,
        summary: (parts[3] ?? '').trim(),
        rawLine: t,
      });
    } else if (low.startsWith('; sfx:')) {
      entries.push({ key: `sfx_${idx}`, lineIndex: idx, kind: 'sfx', label: t, summary: 'SFX', rawLine: t });
    } else if (low.startsWith('; style:')) {
      entries.push({ key: `style_${idx}`, lineIndex: idx, kind: 'style', label: t, summary: 'Style', rawLine: t });
    } else if (t.startsWith('Dialogue:')) {
      const parts = t.slice('Dialogue:'.length).split(',');
      const name = (parts[4] ?? '').trim() || (parts[3] ?? '').trim() || 'Caption';
      entries.push({
        key: `dlg_${idx}`,
        lineIndex: idx,
        kind: 'dialogue',
        label: `Dialogue · ${name}`,
        summary: `${(parts[1] ?? '').trim()}–${(parts[2] ?? '').trim()}`,
        rawLine: t,
      });
    }
  });
  return entries;
}
