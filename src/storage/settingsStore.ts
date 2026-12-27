export type ExportQuality = '720p' | '1080p' | '4K';
export type FrameRateOption = 24 | 30 | 60;
export type BitrateOption = 6 | 8 | 12 | 16;

export interface DirectorSettings {
  exportQuality: ExportQuality;
  frameRate: FrameRateOption;
  bitrateMbps: BitrateOption;
  notificationsEnabled: boolean;
  lowerMusicOnSpeech: boolean;
  voiceVolume: number;
}

const SETTINGS_KEY = 'director_settings_v1';

const DEFAULT_SETTINGS: DirectorSettings = {
  exportQuality: '1080p',
  frameRate: 30,
  bitrateMbps: 8,
  notificationsEnabled: true,
  lowerMusicOnSpeech: true,
  voiceVolume: 1,
};

export function loadDirectorSettings(): DirectorSettings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return { ...DEFAULT_SETTINGS };
    const parsed = JSON.parse(raw) as Partial<DirectorSettings>;
    return {
      exportQuality:
        parsed.exportQuality === '720p' || parsed.exportQuality === '1080p' || parsed.exportQuality === '4K'
          ? parsed.exportQuality
          : DEFAULT_SETTINGS.exportQuality,
      frameRate:
        parsed.frameRate === 24 || parsed.frameRate === 30 || parsed.frameRate === 60
          ? parsed.frameRate
          : DEFAULT_SETTINGS.frameRate,
      bitrateMbps:
        parsed.bitrateMbps === 6 ||
        parsed.bitrateMbps === 8 ||
        parsed.bitrateMbps === 12 ||
        parsed.bitrateMbps === 16
          ? parsed.bitrateMbps
          : DEFAULT_SETTINGS.bitrateMbps,
      notificationsEnabled:
        typeof parsed.notificationsEnabled === 'boolean'
          ? parsed.notificationsEnabled
          : DEFAULT_SETTINGS.notificationsEnabled,
      lowerMusicOnSpeech:
        typeof parsed.lowerMusicOnSpeech === 'boolean'
          ? parsed.lowerMusicOnSpeech
          : DEFAULT_SETTINGS.lowerMusicOnSpeech,
      voiceVolume:
        typeof parsed.voiceVolume === 'number' && parsed.voiceVolume >= 0 && parsed.voiceVolume <= 1
          ? parsed.voiceVolume
          : DEFAULT_SETTINGS.voiceVolume,
    };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

export function saveDirectorSettings(next: DirectorSettings): DirectorSettings {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(next));
  } catch {
    // Ignore storage quota errors
  }
  return next;
}

export function updateDirectorSetting<K extends keyof DirectorSettings>(
  key: K,
  value: DirectorSettings[K]
): DirectorSettings {
  const current = loadDirectorSettings();
  const next = { ...current, [key]: value };
  return saveDirectorSettings(next);
}

export function cycleExportQuality(current: ExportQuality): ExportQuality {
  if (current === '720p') return '1080p';
  if (current === '1080p') return '4K';
  return '720p';
}

export function cycleFrameRate(current: FrameRateOption): FrameRateOption {
  if (current === 24) return 30;
  if (current === 30) return 60;
  return 24;
}

export function cycleBitrate(current: BitrateOption): BitrateOption {
  if (current === 6) return 8;
  if (current === 8) return 12;
  if (current === 12) return 16;
  return 6;
}
