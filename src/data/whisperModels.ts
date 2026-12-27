import type { WhisperModelId, WhisperModelSpec } from '../types/project';

const HF_BASE_URL = 'https://huggingface.co/ggerganov/whisper.cpp/resolve/main';

export const WHISPER_MODELS: WhisperModelSpec[] = [
  {
    id: 'tiny.en',
    displayName: 'tiny.en',
    fileName: 'ggml-tiny.en.bin',
    downloadUrl: `${HF_BASE_URL}/ggml-tiny.en.bin`,
    approxSizeLabel: '75 MB',
    expectedBytes: 77_704_715,
    description: 'Fastest transcription, smallest download',
  },
  {
    id: 'base.en',
    displayName: 'base.en',
    fileName: 'ggml-base.en.bin',
    downloadUrl: `${HF_BASE_URL}/ggml-base.en.bin`,
    approxSizeLabel: '142 MB',
    expectedBytes: 147_964_211,
    description: 'Balanced speed and accuracy (default)',
    isDefault: true,
  },
  {
    id: 'small.en-q5_1',
    displayName: 'small.en-q5_1',
    fileName: 'ggml-small.en-q5_1.bin',
    downloadUrl: `${HF_BASE_URL}/ggml-small.en-q5_1.bin`,
    approxSizeLabel: '190 MB',
    expectedBytes: 190_085_487,
    description: 'More accurate, quantized for smaller size',
  },
  {
    id: 'small.en',
    displayName: 'small.en',
    fileName: 'ggml-small.en.bin',
    downloadUrl: `${HF_BASE_URL}/ggml-small.en.bin`,
    approxSizeLabel: '470 MB',
    expectedBytes: 487_614_201,
    description: 'Most accurate, slowest',
  },
];

export const DEFAULT_WHISPER_MODEL_ID: WhisperModelId = 'base.en';
