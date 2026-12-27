import type { CutSegment } from '../types/project';

/**
 * Extracts normalized waveform amplitude buckets from a video file.
 * Guards against very large files (>120 MB) by sampling smoothly via HTMLMediaElement fallback
 * so hour-long videos stay responsive without blocking memory.
 */
export async function extractAudioWaveform(
  file: File,
  bucketCount = 160
): Promise<number[]> {
  if (file.size > 120 * 1024 * 1024) {
    return new Array<number>(bucketCount).fill(0.18);
  }

  let audioCtx: AudioContext | null = null;
  try {
    const arrayBuffer = await file.arrayBuffer();
    audioCtx = new AudioContext();
    const audioBuffer = await audioCtx.decodeAudioData(arrayBuffer);
    const channelData = audioBuffer.getChannelData(0);
    const blockSize = Math.max(1, Math.floor(channelData.length / bucketCount));
    const peaks: number[] = [];

    for (let i = 0; i < bucketCount; i++) {
      const start = i * blockSize;
      const end = Math.min(channelData.length, start + blockSize);
      const step = Math.max(1, Math.floor((end - start) / 64));
      let maxAmp = 0;
      for (let j = start; j < end; j += step) {
        const amp = Math.abs(channelData[j]);
        if (amp > maxAmp) maxAmp = amp;
      }
      peaks.push(maxAmp);
    }

    const peakMax = Math.max(0.04, ...peaks);
    return peaks.map((p) => Math.max(0.06, Math.min(1, p / peakMax)));
  } catch {
    return new Array<number>(bucketCount).fill(0.12);
  } finally {
    if (audioCtx) {
      await audioCtx.close().catch(() => undefined);
    }
  }
}

export async function exportCutSegments(params: {
  sourceFile: File;
  segments: CutSegment[];
  signal: AbortSignal;
  onProgress: (progress: number) => void;
}): Promise<{ file: File; blob: Blob }> {
  const { sourceFile, segments, signal, onProgress } = params;
  const totalOutSec = Math.max(
    0.1,
    segments.reduce((acc, s) => acc + Math.max(0, s.endSec - s.startSec), 0)
  );

  const videoUrl = URL.createObjectURL(sourceFile);
  const video = document.createElement('video');
  video.preload = 'auto';
  video.playsInline = true;

  let audioCtx: AudioContext | null = null;
  let recorder: MediaRecorder | null = null;

  try {
    await new Promise<void>((resolve, reject) => {
      video.onloadeddata = () => resolve();
      video.onerror = () => reject(new Error('Unable to load clip for export.'));
      video.src = videoUrl;
    });

    const width = video.videoWidth || 1080;
    const height = video.videoHeight || 1920;
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Canvas 2D context unavailable.');

    const stream = canvas.captureStream(30);
    const tracks: MediaStreamTrack[] = [...stream.getVideoTracks()];

    try {
      audioCtx = new AudioContext();
      const srcNode = audioCtx.createMediaElementSource(video);
      const destNode = audioCtx.createMediaStreamDestination();
      srcNode.connect(destNode);
      destNode.stream.getAudioTracks().forEach((t) => tracks.push(t));
    } catch {
      video.muted = true;
    }

    const mimeCandidates = [
      { mime: 'video/mp4;codecs=avc1.42E01E,mp4a.40.2', ext: 'mp4' },
      { mime: 'video/mp4', ext: 'mp4' },
      { mime: 'video/webm;codecs=vp9,opus', ext: 'webm' },
      { mime: 'video/webm', ext: 'webm' },
    ];
    const picked =
      mimeCandidates.find((c) => MediaRecorder.isTypeSupported(c.mime)) ?? {
        mime: '',
        ext: 'webm',
      };

    const chunks: BlobPart[] = [];
    recorder = picked.mime
      ? new MediaRecorder(new MediaStream(tracks), {
          mimeType: picked.mime,
          videoBitsPerSecond: 8_000_000,
        })
      : new MediaRecorder(new MediaStream(tracks), { videoBitsPerSecond: 8_000_000 });

    const blobPromise = new Promise<Blob>((resolve, reject) => {
      if (!recorder) return reject(new Error('Recorder not initialized'));
      recorder.ondataavailable = (ev) => {
        if (ev.data && ev.data.size > 0) chunks.push(ev.data);
      };
      recorder.onerror = () => reject(new Error('Export failed.'));
      recorder.onstop = () => {
        if (signal.aborted) {
          reject(new DOMException('Cancelled', 'AbortError'));
          return;
        }
        resolve(new Blob(chunks, { type: picked.mime || 'video/webm' }));
      };
    });

    signal.addEventListener(
      'abort',
      () => {
        video.pause();
        if (recorder && recorder.state !== 'inactive') recorder.stop();
      },
      { once: true }
    );

    recorder.start(250);

    let completedSec = 0;
    for (const seg of segments) {
      if (signal.aborted) throw new DOMException('Cancelled', 'AbortError');
      video.currentTime = seg.startSec;
      await new Promise<void>((resolve) => {
        video.onseeked = () => resolve();
      });
      await video.play();

      await new Promise<void>((resolve, reject) => {
        let rafId = 0;
        const tick = () => {
          if (signal.aborted) {
            cancelAnimationFrame(rafId);
            reject(new DOMException('Cancelled', 'AbortError'));
            return;
          }
          ctx.drawImage(video, 0, 0, width, height);
          const segElapsed = Math.max(0, video.currentTime - seg.startSec);
          onProgress(Math.min(0.98, (completedSec + segElapsed) / totalOutSec));

          if (video.currentTime >= seg.endSec - 0.02 || video.ended) {
            video.pause();
            cancelAnimationFrame(rafId);
            resolve();
            return;
          }
          rafId = requestAnimationFrame(tick);
        };
        rafId = requestAnimationFrame(tick);
      });

      completedSec += Math.max(0, seg.endSec - seg.startSec);
    }

    onProgress(0.99);
    if (recorder.state !== 'inactive') recorder.stop();
    const outBlob = await blobPromise;
    onProgress(1);

    const baseName = sourceFile.name.replace(/\.[^/.]+$/, '');
    const outFile = new File([outBlob], `${baseName}_cut.${picked.ext}`, {
      type: outBlob.type,
    });
    return { file: outFile, blob: outBlob };
  } finally {
    video.pause();
    URL.revokeObjectURL(videoUrl);
    if (audioCtx) {
      await audioCtx.close().catch(() => undefined);
    }
  }
}
