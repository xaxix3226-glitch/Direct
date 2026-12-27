import type {
  AssDialogueEvent,
  AssetAnimation,
  CropKeyframe,
  FlashEffect,
  LibraryAssetRecord,
  PlanAsset,
  StoredProjectRecord,
  StyleOverride,
  ZoomEffect,
} from '../types/project';
import { parseAssPlan } from './assParser';

export interface RenderOutput {
  blob: Blob;
  fileName: string;
  log: string;
}

export class RenderCancelledError extends Error {
  constructor() {
    super('Render cancelled.');
    this.name = 'RenderCancelledError';
  }
}

export class RenderFailureError extends Error {
  fullLog: string;
  constructor(message: string, fullLog: string) {
    super(message);
    this.name = 'RenderFailureError';
    this.fullLog = fullLog;
  }
}

function interpolateCropX(
  keyframes: CropKeyframe[],
  t: number,
  sourceWidth: number,
  cropWidth: number
): number {
  const maxX = Math.max(0, sourceWidth - cropWidth);
  if (keyframes.length === 0) {
    return maxX / 2;
  }
  const sorted = [...keyframes].sort((a, b) => a.timeSec - b.timeSec);
  if (t <= sorted[0].timeSec) {
    return Math.min(maxX, Math.max(0, sorted[0].xPixels));
  }
  for (let i = 0; i < sorted.length - 1; i++) {
    const a = sorted[i];
    const b = sorted[i + 1];
    if (t <= b.timeSec) {
      if (b.mode === 'glide') {
        const dt = Math.max(0.0001, b.timeSec - a.timeSec);
        const u = easeInOutSmoothstep((t - a.timeSec) / dt);
        const x = a.xPixels + (b.xPixels - a.xPixels) * u;
        return Math.min(maxX, Math.max(0, x));
      }
      return Math.min(maxX, Math.max(0, a.xPixels));
    }
  }
  return Math.min(maxX, Math.max(0, sorted[sorted.length - 1].xPixels));
}

function clamp01(value: number): number {
  return Math.max(0, Math.min(1, value));
}

function easeOutCubic(u: number): number {
  const t = clamp01(u);
  return 1 - Math.pow(1 - t, 3);
}

function easeInOutSmoothstep(u: number): number {
  const t = clamp01(u);
  return t * t * (3 - 2 * t);
}

function easeOutBack(u: number): number {
  const t = clamp01(u);
  const c1 = 1.70158;
  const c3 = c1 + 1;
  return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2);
}

function computeAssetAlpha(t: number, startSec: number, endSec: number): number {
  const dur = Math.max(0.05, endSec - startSec);
  const fade = Math.min(0.2, dur / 2);
  const elapsed = t - startSec;
  const remaining = endSec - t;
  if (elapsed < 0 || remaining < 0) return 0;
  if (elapsed < fade) return easeInOutSmoothstep(elapsed / fade);
  if (remaining < fade) return easeInOutSmoothstep(remaining / fade);
  return 1;
}

function computeZoomFactor(zoomEffects: ZoomEffect[], t: number): number {
  for (const z of zoomEffects) {
    if (t < z.startSec || t > z.endSec) continue;
    const dur = Math.max(0.1, z.endSec - z.startSec);
    const ramp = Math.max(0.05, Math.min(0.35, dur * 0.32));
    if (t < z.startSec + ramp) {
      return 1 + (z.factor - 1) * easeInOutSmoothstep((t - z.startSec) / ramp);
    }
    if (t > z.endSec - ramp) {
      return 1 + (z.factor - 1) * easeInOutSmoothstep((z.endSec - t) / ramp);
    }
    return z.factor;
  }
  return 1;
}

function computeFlashIntensity(flashEffects: FlashEffect[], t: number): number {
  let intensity = 0;
  for (const f of flashEffects) {
    const dur = Math.max(0.05, f.durationSec || 0.15);
    const peak = Math.max(0.05, Math.min(1, f.strength ?? 0.92));
    if (t >= f.timeSec && t <= f.timeSec + dur) {
      const u = (t - f.timeSec) / dur;
      intensity += peak * Math.pow(1 - clamp01(u), 3);
    }
  }
  return Math.min(1, intensity);
}

function resolveCanvasFont(dialogue: AssDialogueEvent): string {
  const familyRaw = (dialogue.fontName || 'Montserrat').trim();
  const lower = familyRaw.toLowerCase();
  const size = Math.max(24, Math.min(140, Math.round(dialogue.fontSize || 54)));

  if (lower.includes('playfair')) {
    const weight = dialogue.bold ? '700' : '400';
    return `italic ${weight} ${size}px "Playfair Display", Georgia, serif`;
  }
  if (lower.includes('poppins')) {
    const weight = lower.includes('black') ? '900' : '700';
    return `${weight} ${size}px "Poppins", sans-serif`;
  }
  if (lower.includes('anton')) return `400 ${size}px "Anton", sans-serif`;
  if (lower.includes('bebas')) return `400 ${size}px "Bebas Neue", sans-serif`;
  if (lower.includes('archivo')) return `400 ${size}px "Archivo Black", sans-serif`;
  if (lower.includes('oswald')) return `700 ${size}px "Oswald", sans-serif`;
  if (lower.includes('inter')) return `700 ${size}px "Inter", sans-serif`;
  if (lower.includes('dm serif')) {
    const style = dialogue.italic || lower.includes('italic') ? 'italic' : 'normal';
    return `${style} 400 ${size}px "DM Serif Display", Georgia, serif`;
  }
  if (lower.includes('cormorant')) {
    return `italic 700 ${size}px "Cormorant Garamond", Georgia, serif`;
  }
  if (lower.includes('caveat')) return `700 ${size}px "Caveat", cursive`;
  if (lower.includes('permanent marker')) return `400 ${size}px "Permanent Marker", cursive`;
  if (lower.includes('bangers')) return `400 ${size}px "Bangers", display, sans-serif`;
  if (lower.includes('luckiest')) return `400 ${size}px "Luckiest Guy", display, sans-serif`;
  if (lower.includes('montserrat')) {
    const weight = lower.includes('black') ? '900' : '700';
    return `${weight} ${size}px "Montserrat", sans-serif`;
  }

  // Fallback keeps any user-imported custom font family name intact.
  const style = dialogue.italic ? 'italic' : 'normal';
  const weight = dialogue.bold ? '700' : '400';
  return `${style} ${weight} ${size}px "${familyRaw}", "Montserrat", sans-serif`;
}

function findStyleOverride(styles: StyleOverride[], id: string | undefined): StyleOverride | undefined {
  if (!id) return undefined;
  const key = id.toLowerCase();
  return styles.find((s) => s.id.toLowerCase() === key);
}

function getAnimationTransform(
  animation: AssetAnimation | undefined,
  elapsed: number,
  duration: number,
  intensity = 1
): { offsetX: number; offsetY: number; scale: number; blurPx: number } {
  const k = Math.max(0, Math.min(3, intensity));
  switch (animation) {
    case 'float':
      return {
        offsetX: 4 * k * Math.sin((2 * Math.PI * elapsed) / 4.2),
        offsetY: 10 * k * Math.sin((2 * Math.PI * elapsed) / 2.8),
        scale: 1,
        blurPx: 0,
      };
    case 'pop': {
      const popDur = Math.max(0.12, Math.min(0.4, duration * 0.5));
      const amp = Math.min(0.45, 0.28 * k);
      const scale =
        elapsed < popDur ? Math.max(0.55, 1 - amp + amp * easeOutBack(elapsed / popDur)) : 1;
      return { offsetX: 0, offsetY: 0, scale, blurPx: 0 };
    }
    case 'slide': {
      const slideDur = Math.max(0.12, Math.min(0.42, duration * 0.5));
      const inv = 1 - easeOutCubic(elapsed / slideDur);
      return { offsetX: 0, offsetY: 120 * k * inv, scale: 1, blurPx: 0 };
    }
    case 'blurin': {
      const blurDur = Math.max(0.1, Math.min(0.45, duration * 0.6));
      const inv = 1 - easeOutCubic(elapsed / blurDur);
      return { offsetX: 0, offsetY: 0, scale: 1, blurPx: 18 * k * inv };
    }
    default:
      return { offsetX: 0, offsetY: 0, scale: 1, blurPx: 0 };
  }
}

function drawCover(
  ctx: CanvasRenderingContext2D,
  source: HTMLVideoElement | HTMLImageElement,
  srcW: number,
  srcH: number,
  dstW: number,
  dstH: number
) {
  if (!srcW || !srcH) return;
  const srcRatio = srcW / srcH;
  const dstRatio = dstW / dstH;
  let sx = 0;
  let sy = 0;
  let sw = srcW;
  let sh = srcH;
  if (srcRatio > dstRatio) {
    sw = srcH * dstRatio;
    sx = (srcW - sw) / 2;
  } else {
    sh = srcW / dstRatio;
    sy = (srcH - sh) / 2;
  }
  ctx.drawImage(source, sx, sy, sw, sh, 0, 0, dstW, dstH);
}

function loadImage(blob: Blob): Promise<{ element: HTMLImageElement; url: string }> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(blob);
    const img = new Image();
    img.onload = () => resolve({ element: img, url });
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('Failed to decode image asset.'));
    };
    img.src = url;
  });
}

function loadVideo(blob: Blob, muted: boolean): Promise<{ element: HTMLVideoElement; url: string }> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(blob);
    const video = document.createElement('video');
    video.preload = 'auto';
    video.muted = muted;
    video.playsInline = true;
    video.onloadeddata = () => resolve({ element: video, url });
    video.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('Failed to load video stream.'));
    };
    video.src = url;
  });
}

function pickRecorderMimeType(): { mimeType: string; ext: string } {
  const candidates = [
    { mimeType: 'video/mp4;codecs=avc1.42E01E,mp4a.40.2', ext: 'mp4' },
    { mimeType: 'video/mp4', ext: 'mp4' },
    { mimeType: 'video/webm;codecs=vp9,opus', ext: 'webm' },
    { mimeType: 'video/webm;codecs=vp8,opus', ext: 'webm' },
    { mimeType: 'video/webm', ext: 'webm' },
  ];
  for (const item of candidates) {
    if (typeof MediaRecorder !== 'undefined' && MediaRecorder.isTypeSupported(item.mimeType)) {
      return item;
    }
  }
  return { mimeType: '', ext: 'webm' };
}

export function buildEquivalentFfmpegCommand(
  project: StoredProjectRecord,
  libraryMap: Record<string, LibraryAssetRecord>
): string {
  const present = project.planAssets.filter((a) => Boolean(libraryMap[a.id]));
  const presentSfx = (project.sfxEvents ?? []).filter((s) => Boolean(libraryMap[s.id]));
  const inputs = [`-i "${project.videoFileName}"`];
  present.forEach((asset) => {
    const lib = libraryMap[asset.id];
    if (asset.type === 'image') {
      inputs.push(`-loop 1 -i "${lib.originalFileName}"`);
    } else if (asset.type === 'video') {
      const trim = (project.assetTrims[asset.id] ?? 0).toFixed(2);
      const dur = Math.max(0.05, asset.endSec - asset.startSec).toFixed(2);
      inputs.push(`-ss ${trim} -t ${dur} -i "${lib.originalFileName}"`);
    }
  });
  presentSfx.forEach((sfx) => {
    inputs.push(`-i "${libraryMap[sfx.id].originalFileName}"`);
  });
  const audioArgs =
    presentSfx.length > 0
      ? `-c:a aac -b:a 192k (amix normalize=0)`
      : `-c:a copy`;
  return `ffmpeg ${inputs.join(' ')} -c:v h264_mediacodec -b:v 8M ${audioArgs} "${project.title}.mp4"`;
}

export async function renderProjectVideo(params: {
  project: StoredProjectRecord;
  libraryMap: Record<string, LibraryAssetRecord>;
  signal: AbortSignal;
  onProgress: (progress: number) => void;
}): Promise<RenderOutput> {
  const { project, libraryMap, signal, onProgress } = params;
  const logs: string[] = [];
  const urlsToRevoke: string[] = [];

  const log = (line: string) => {
    logs.push(`[${new Date().toISOString()}] ${line}`);
  };

  log(`Starting render for "${project.title}"`);
  log(`Equivalent Android FFmpegKit command: ${buildEquivalentFfmpegCommand(project, libraryMap)}`);

  let audioCtx: AudioContext | null = null;
  let mainVideo: HTMLVideoElement | null = null;
  let recorder: MediaRecorder | null = null;

  try {
    if (signal.aborted) throw new RenderCancelledError();

    const parsed = parseAssPlan(project.planText);
    const loadedMain = await loadVideo(project.videoBlob, false);
    mainVideo = loadedMain.element;
    urlsToRevoke.push(loadedMain.url);

    const totalDuration = Math.max(0.1, mainVideo.duration || project.videoDurationSeconds || 1);
    log(`Main clip loaded: ${mainVideo.videoWidth}x${mainVideo.videoHeight}, ${totalDuration.toFixed(2)}s`);

    interface PreparedAsset {
      plan: PlanAsset;
      kind: 'image' | 'video';
      img?: HTMLImageElement;
      vid?: HTMLVideoElement;
      trimStart: number;
    }

    const preparedAssets: PreparedAsset[] = [];
    for (const planAsset of parsed.assets) {
      const lib = libraryMap[planAsset.id];
      if (!lib) {
        log(`Skipping missing asset "${planAsset.id}" (${planAsset.description})`);
        continue;
      }
      if (planAsset.type === 'image') {
        const loaded = await loadImage(lib.blob);
        urlsToRevoke.push(loaded.url);
        preparedAssets.push({
          plan: planAsset,
          kind: 'image',
          img: loaded.element,
          trimStart: 0,
        });
        log(`Loaded image asset "${planAsset.id}": ${lib.originalFileName}`);
      } else {
        const loaded = await loadVideo(lib.blob, true);
        urlsToRevoke.push(loaded.url);
        const trimStart = Math.max(0, project.assetTrims[planAsset.id] ?? 0);
        preparedAssets.push({
          plan: planAsset,
          kind: 'video',
          vid: loaded.element,
          trimStart,
        });
        log(`Loaded muted video asset "${planAsset.id}": ${lib.originalFileName} (trim=${trimStart.toFixed(2)}s)`);
      }
    }

    const canvas = document.createElement('canvas');
    canvas.width = 1080;
    canvas.height = 1920;
    const ctx = canvas.getContext('2d');
    if (!ctx) {
      throw new RenderFailureError('Canvas 2D context unavailable.', logs.join('\n'));
    }

    const canvasStream = canvas.captureStream(30);
    const tracks: MediaStreamTrack[] = [...canvasStream.getVideoTracks()];
    const scheduledSfx: { buffer: AudioBuffer; timeSec: number; volume: number; id: string }[] = [];
    let audioDestNode: MediaStreamAudioDestinationNode | null = null;

    try {
      audioCtx = new AudioContext();
      audioDestNode = audioCtx.createMediaStreamDestination();
      const sourceNode = audioCtx.createMediaElementSource(mainVideo);
      // Keep original voice at full 1.0 unity gain.
      sourceNode.connect(audioDestNode);
      audioDestNode.stream.getAudioTracks().forEach((t) => tracks.push(t));
      log('Attached original audio track from main video at unity gain.');

      // Decode available SFX sound cues for sample-accurate additive mixing (normalize=0 behavior).
      const decodedCache = new Map<string, AudioBuffer>();
      for (const sfx of parsed.sfxEvents) {
        const lib = libraryMap[sfx.id];
        if (!lib) {
          log(`Skipping missing sound "${sfx.id}" at ${sfx.timeSec.toFixed(2)}s`);
          continue;
        }
        try {
          let buf = decodedCache.get(sfx.id);
          if (!buf) {
            const arr = await lib.blob.arrayBuffer();
            buf = await audioCtx.decodeAudioData(arr);
            decodedCache.set(sfx.id, buf);
          }
          scheduledSfx.push({
            buffer: buf,
            timeSec: sfx.timeSec,
            volume: sfx.volume,
            id: sfx.id,
          });
          log(`Loaded sound "${sfx.id}" at ${sfx.timeSec.toFixed(2)}s (vol=${sfx.volume.toFixed(2)})`);
        } catch (decodeErr) {
          log(`Skipping undecodable sound "${sfx.id}": ${String(decodeErr)}`);
        }
      }
    } catch (audioErr) {
      mainVideo.muted = true;
      log(`Audio capture fallback (video-only stream): ${String(audioErr)}`);
    }

    const combinedStream = new MediaStream(tracks);
    const { mimeType, ext } = pickRecorderMimeType();
    log(`Using MediaRecorder format: ${mimeType || 'default'} (.${ext})`);

    const chunks: BlobPart[] = [];
    recorder = mimeType
      ? new MediaRecorder(combinedStream, { mimeType, videoBitsPerSecond: 8_000_000 })
      : new MediaRecorder(combinedStream, { videoBitsPerSecond: 8_000_000 });

    const recordedPromise = new Promise<Blob>((resolve, reject) => {
      if (!recorder) return reject(new Error('Recorder not initialized'));
      recorder.ondataavailable = (ev) => {
        if (ev.data && ev.data.size > 0) chunks.push(ev.data);
      };
      recorder.onerror = () => {
        reject(new Error('MediaRecorder encoding failed.'));
      };
      recorder.onstop = () => {
        if (signal.aborted) {
          reject(new RenderCancelledError());
          return;
        }
        resolve(new Blob(chunks, { type: mimeType || 'video/webm' }));
      };
    });

    const drawFrame = () => {
      if (!mainVideo) return;
      const t = mainVideo.currentTime;
      const srcW = mainVideo.videoWidth || 1080;
      const srcH = mainVideo.videoHeight || 1920;

      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = 'high';

      // 1. Crop main video to 9:16 at full height, apply smooth eased ; zoom: punch-in, scale sharply to 1080x1920.
      const cropH = srcH;
      const cropW = Math.min(srcW, Math.round((cropH * 9) / 16));
      const cropX = interpolateCropX(parsed.cropKeyframes, t, srcW, cropW);
      const zoom = computeZoomFactor(parsed.zoomEffects, t);
      const zoomedW = cropW / zoom;
      const zoomedH = cropH / zoom;
      const zoomedX = cropX + (cropW - zoomedW) / 2;
      const zoomedY = (cropH - zoomedH) / 2;

      ctx.clearRect(0, 0, 1080, 1920);
      ctx.drawImage(mainVideo, zoomedX, zoomedY, zoomedW, zoomedH, 0, 0, 1080, 1920);

      // 2. Overlay active assets with eased fades and optional float/pop/slide/blurin animation.
      for (const item of preparedAssets) {
        if (t < item.plan.startSec || t > item.plan.endSec) {
          if (item.vid && !item.vid.paused) {
            item.vid.pause();
          }
          continue;
        }

        const styleOverride = findStyleOverride(parsed.styleOverrides, item.plan.id);
        const alpha = computeAssetAlpha(t, item.plan.startSec, item.plan.endSec) * (styleOverride?.opacity ?? 1);
        if (alpha <= 0) continue;

        const elapsed = t - item.plan.startSec;
        const duration = Math.max(0.05, item.plan.endSec - item.plan.startSec);
        const anim = getAnimationTransform(
          item.plan.animation,
          elapsed,
          duration,
          styleOverride?.intensity ?? 1
        );

        ctx.save();
        ctx.globalAlpha = alpha;
        if (anim.blurPx > 0.1) {
          ctx.filter = `blur(${anim.blurPx.toFixed(1)}px)`;
        }

        if (item.kind === 'image' && item.img) {
          const img = item.img;
          if (item.plan.placement.kind === 'full') {
            ctx.translate(540 + anim.offsetX, 960 + anim.offsetY);
            ctx.scale(anim.scale, anim.scale);
            ctx.translate(-540, -960);
            drawCover(ctx, img, img.naturalWidth, img.naturalHeight, 1080, 1920);
          } else {
            const { x, y, width } = item.plan.placement;
            const aspect = img.naturalHeight / Math.max(1, img.naturalWidth);
            const drawH = Math.round(width * aspect);
            const cx = x + width / 2 + anim.offsetX;
            const cy = y + drawH / 2 + anim.offsetY;
            ctx.translate(cx, cy);
            ctx.scale(anim.scale, anim.scale);
            ctx.drawImage(img, -width / 2, -drawH / 2, width, drawH);
          }
        } else if (item.kind === 'video' && item.vid) {
          const vid = item.vid;
          const desiredTime = item.trimStart + elapsed;
          if (Math.abs(vid.currentTime - desiredTime) > 0.25) {
            vid.currentTime = desiredTime;
          }
          if (vid.paused) {
            void vid.play().catch(() => undefined);
          }
          if (item.plan.placement.kind === 'full') {
            ctx.translate(540 + anim.offsetX, 960 + anim.offsetY);
            ctx.scale(anim.scale, anim.scale);
            ctx.translate(-540, -960);
            drawCover(ctx, vid, vid.videoWidth, vid.videoHeight, 1080, 1920);
          } else {
            const { x, y, width } = item.plan.placement;
            const aspect = vid.videoHeight / Math.max(1, vid.videoWidth);
            const drawH = Math.round(width * aspect);
            const cx = x + width / 2 + anim.offsetX;
            const cy = y + drawH / 2 + anim.offsetY;
            ctx.translate(cx, cy);
            ctx.scale(anim.scale, anim.scale);
            ctx.drawImage(vid, -width / 2, -drawH / 2, width, drawH);
          }
        }

        ctx.restore();
      }

      // 2b. Apply 0.15s eased white flash overlay before captions so text remains crisp.
      const flashAlpha = computeFlashIntensity(parsed.flashEffects, t);
      if (flashAlpha > 0.005) {
        ctx.save();
        ctx.globalAlpha = flashAlpha;
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, 1080, 1920);
        ctx.restore();
      }

      // 3. Render ASS captions and graphics on top using Montserrat / Playfair Display.
      const activeCaptions = parsed.dialogues.filter(
        (d) => d.text && t >= d.startSec && t <= d.endSec
      );
      if (activeCaptions.length > 0) {
        ctx.save();
        ctx.textAlign = 'center';
        ctx.textBaseline = 'bottom';
        ctx.lineJoin = 'round';
        ctx.lineWidth = 10;
        ctx.strokeStyle = '#06080B';
        ctx.fillStyle = '#FFFFFF';

        let defaultBaseY = 1660;
        for (const caption of activeCaptions) {
          const styleOverride = findStyleOverride(parsed.styleOverrides, caption.name);
          const groupOpacity = styleOverride?.opacity ?? 1;
          ctx.globalAlpha = groupOpacity;
          ctx.font = resolveCanvasFont(caption);
          const lines = caption.text.split('\n');
          const x = caption.posX ?? 540;
          let y = caption.posY ?? defaultBaseY;
          for (let i = lines.length - 1; i >= 0; i--) {
            ctx.strokeText(lines[i], x, y, 960);
            ctx.fillText(lines[i], x, y, 960);
            y -= Math.round((caption.fontSize || 54) * 1.25);
          }
          if (caption.posY === undefined) {
            defaultBaseY = y;
          }
        }
        ctx.restore();
      }
    };

    const onAbort = () => {
      mainVideo?.pause();
      preparedAssets.forEach((a) => a.vid?.pause());
      if (recorder && recorder.state !== 'inactive') {
        recorder.stop();
      }
    };
    signal.addEventListener('abort', onAbort, { once: true });

    recorder.start(250);
    mainVideo.currentTime = 0;
    if (audioCtx && audioDestNode && scheduledSfx.length > 0) {
      const baseAudioTime = audioCtx.currentTime;
      for (const sfx of scheduledSfx) {
        const src = audioCtx.createBufferSource();
        src.buffer = sfx.buffer;
        const gain = audioCtx.createGain();
        gain.gain.value = Math.max(0, Math.min(2, sfx.volume));
        src.connect(gain);
        gain.connect(audioDestNode);
        src.start(baseAudioTime + Math.max(0, sfx.timeSec));
      }
    }
    await mainVideo.play();

    const activeMainVideo = mainVideo;
    await new Promise<void>((resolve, reject) => {
      let rafId = 0;

      const tick = () => {
        if (signal.aborted) {
          cancelAnimationFrame(rafId);
          reject(new RenderCancelledError());
          return;
        }

        drawFrame();
        onProgress(Math.min(0.98, activeMainVideo.currentTime / totalDuration));

        if (activeMainVideo.ended || activeMainVideo.currentTime >= totalDuration - 0.02) {
          cancelAnimationFrame(rafId);
          resolve();
          return;
        }
        rafId = requestAnimationFrame(tick);
      };

      activeMainVideo.onended = () => {
        cancelAnimationFrame(rafId);
        resolve();
      };
      activeMainVideo.onerror = () => {
        cancelAnimationFrame(rafId);
        reject(new Error('Playback interrupted during render.'));
      };

      rafId = requestAnimationFrame(tick);
    });

    if (signal.aborted) {
      throw new RenderCancelledError();
    }

    drawFrame();
    onProgress(0.99);
    if (recorder.state !== 'inactive') {
      recorder.stop();
    }
    const outputBlob = await recordedPromise;
    onProgress(1);
    log(`Render completed: ${outputBlob.size} bytes (.${ext})`);

    const safeBase = project.title.replace(/[^A-Za-z0-9._-]/g, '_') || 'Director_Export';
    return {
      blob: outputBlob,
      fileName: `${safeBase}.${ext}`,
      log: logs.join('\n'),
    };
  } catch (err) {
    if (err instanceof RenderCancelledError) {
      throw err;
    }
    const message = err instanceof Error ? err.message : 'Rendering failed.';
    log(`ERROR: ${message}`);
    throw new RenderFailureError(message, logs.join('\n'));
  } finally {
    mainVideo?.pause();
    urlsToRevoke.forEach((u) => URL.revokeObjectURL(u));
    if (audioCtx) {
      await audioCtx.close().catch(() => undefined);
    }
  }
}
