import mainActivityRaw from '../../android/app/src/main/java/com/director/app/MainActivity.kt?raw';
import directorProjectRaw from '../../android/app/src/main/java/com/director/app/model/DirectorProject.kt?raw';
import whisperModelRaw from '../../android/app/src/main/java/com/director/app/model/WhisperModel.kt?raw';
import assPlanParserRaw from '../../android/app/src/main/java/com/director/app/data/AssPlanParser.kt?raw';
import assetLibraryRepoRaw from '../../android/app/src/main/java/com/director/app/data/AssetLibraryRepository.kt?raw';
import projectRepositoryRaw from '../../android/app/src/main/java/com/director/app/data/ProjectRepository.kt?raw';
import gallerySaverRaw from '../../android/app/src/main/java/com/director/app/data/GallerySaver.kt?raw';
import waveformExtractorRaw from '../../android/app/src/main/java/com/director/app/data/WaveformExtractor.kt?raw';
import whisperModelManagerRaw from '../../android/app/src/main/java/com/director/app/data/WhisperModelManager.kt?raw';
import ffmpegBuilderRaw from '../../android/app/src/main/java/com/director/app/render/FfmpegCommandBuilder.kt?raw';
import ffmpegCutExporterRaw from '../../android/app/src/main/java/com/director/app/render/FfmpegCutExporter.kt?raw';
import renderServiceRaw from '../../android/app/src/main/java/com/director/app/render/RenderForegroundService.kt?raw';
import renderWorkerRaw from '../../android/app/src/main/java/com/director/app/render/RenderScheduleWorker.kt?raw';
import renderStateRaw from '../../android/app/src/main/java/com/director/app/render/RenderStateHolder.kt?raw';
import directorThemeRaw from '../../android/app/src/main/java/com/director/app/ui/theme/DirectorTheme.kt?raw';
import directorViewModelRaw from '../../android/app/src/main/java/com/director/app/ui/DirectorViewModel.kt?raw';
import homeScreenRaw from '../../android/app/src/main/java/com/director/app/ui/HomeScreen.kt?raw';
import cutScreenRaw from '../../android/app/src/main/java/com/director/app/ui/CutScreen.kt?raw';
import finishedScreenRaw from '../../android/app/src/main/java/com/director/app/ui/FinishedScreen.kt?raw';
import modelsScreenRaw from '../../android/app/src/main/java/com/director/app/ui/ModelsScreen.kt?raw';
import newVideoScreenRaw from '../../android/app/src/main/java/com/director/app/ui/NewVideoScreen.kt?raw';
import assetsScreenRaw from '../../android/app/src/main/java/com/director/app/ui/AssetsScreen.kt?raw';
import videoTrimmerRaw from '../../android/app/src/main/java/com/director/app/ui/VideoTrimmerDialog.kt?raw';
import projectDetailScreenRaw from '../../android/app/src/main/java/com/director/app/ui/ProjectDetailScreen.kt?raw';
import appBuildGradleRaw from '../../android/app/build.gradle.kts?raw';
import libsVersionsRaw from '../../android/gradle/libs.versions.toml?raw';
import manifestRaw from '../../android/app/src/main/AndroidManifest.xml?raw';

export interface AndroidSourceFile {
  path: string;
  label: string;
  content: string;
}

export const ANDROID_SOURCE_FILES: AndroidSourceFile[] = [
  {
    path: 'app/src/main/java/com/director/app/MainActivity.kt',
    label: 'MainActivity.kt',
    content: mainActivityRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/HomeScreen.kt',
    label: 'HomeScreen.kt',
    content: homeScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/CutScreen.kt',
    label: 'CutScreen.kt',
    content: cutScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/FinishedScreen.kt',
    label: 'FinishedScreen.kt',
    content: finishedScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/NewVideoScreen.kt',
    label: 'NewVideoScreen.kt',
    content: newVideoScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/ModelsScreen.kt',
    label: 'ModelsScreen.kt',
    content: modelsScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/AssetsScreen.kt',
    label: 'AssetsScreen.kt',
    content: assetsScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/VideoTrimmerDialog.kt',
    label: 'VideoTrimmerDialog.kt',
    content: videoTrimmerRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/ProjectDetailScreen.kt',
    label: 'ProjectDetailScreen.kt',
    content: projectDetailScreenRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/DirectorViewModel.kt',
    label: 'DirectorViewModel.kt',
    content: directorViewModelRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/render/FfmpegCutExporter.kt',
    label: 'FfmpegCutExporter.kt',
    content: ffmpegCutExporterRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/render/FfmpegCommandBuilder.kt',
    label: 'FfmpegCommandBuilder.kt',
    content: ffmpegBuilderRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/render/RenderForegroundService.kt',
    label: 'RenderForegroundService.kt',
    content: renderServiceRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/render/RenderScheduleWorker.kt',
    label: 'RenderScheduleWorker.kt',
    content: renderWorkerRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/render/RenderStateHolder.kt',
    label: 'RenderStateHolder.kt',
    content: renderStateRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/data/WaveformExtractor.kt',
    label: 'WaveformExtractor.kt',
    content: waveformExtractorRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/data/AssPlanParser.kt',
    label: 'AssPlanParser.kt',
    content: assPlanParserRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/data/AssetLibraryRepository.kt',
    label: 'AssetLibraryRepository.kt',
    content: assetLibraryRepoRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/data/ProjectRepository.kt',
    label: 'ProjectRepository.kt',
    content: projectRepositoryRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/data/GallerySaver.kt',
    label: 'GallerySaver.kt',
    content: gallerySaverRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/data/WhisperModelManager.kt',
    label: 'WhisperModelManager.kt',
    content: whisperModelManagerRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/model/DirectorProject.kt',
    label: 'DirectorProject.kt',
    content: directorProjectRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/model/WhisperModel.kt',
    label: 'WhisperModel.kt',
    content: whisperModelRaw,
  },
  {
    path: 'app/src/main/java/com/director/app/ui/theme/DirectorTheme.kt',
    label: 'DirectorTheme.kt',
    content: directorThemeRaw,
  },
  {
    path: 'app/build.gradle.kts',
    label: 'app/build.gradle.kts',
    content: appBuildGradleRaw,
  },
  {
    path: 'gradle/libs.versions.toml',
    label: 'libs.versions.toml',
    content: libsVersionsRaw,
  },
  {
    path: 'app/src/main/AndroidManifest.xml',
    label: 'AndroidManifest.xml',
    content: manifestRaw,
  },
];
