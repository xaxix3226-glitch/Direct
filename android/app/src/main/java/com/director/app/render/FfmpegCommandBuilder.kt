package com.director.app.render

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.director.app.model.AssetAnimation
import com.director.app.model.AssetPlacement
import com.director.app.model.AssetType
import com.director.app.model.CropKeyframe
import com.director.app.model.CropMode
import com.director.app.model.DirectorProject
import com.director.app.model.FlashEffect
import com.director.app.model.LibraryAsset
import com.director.app.model.ZoomEffect
import java.io.File
import java.io.IOException
import java.util.Locale

object FfmpegCommandBuilder {

    private val BUNDLED_FONTS = listOf(
        // Existing bundled fonts
        "Montserrat-Bold.ttf",
        "Montserrat-Black.ttf",
        "PlayfairDisplay-Italic.ttf",
        "PlayfairDisplay-BoldItalic.ttf",
        // Added free Google Fonts
        "Poppins-Bold.ttf",
        "Poppins-Black.ttf",
        "Anton-Regular.ttf",
        "BebasNeue-Regular.ttf",
        "ArchivoBlack-Regular.ttf",
        "Oswald-Bold.ttf",
        "Inter-Bold.ttf",
        "DMSerifDisplay-Regular.ttf",
        "DMSerifDisplay-Italic.ttf",
        "CormorantGaramond-BoldItalic.ttf",
        "Caveat-Bold.ttf",
        "PermanentMarker-Regular.ttf",
        "Bangers-Regular.ttf",
        "LuckiestGuy-Regular.ttf"
    )

    private val BUNDLED_FONT_MAP = mapOf(
        "Montserrat" to "Montserrat-Bold",
        "Montserrat Bold" to "Montserrat-Bold",
        "Montserrat-Bold" to "Montserrat-Bold",
        "Montserrat Black" to "Montserrat-Black",
        "Montserrat-Black" to "Montserrat-Black",
        "Playfair Display" to "PlayfairDisplay-Italic",
        "Playfair Display Italic" to "PlayfairDisplay-Italic",
        "PlayfairDisplay-Italic" to "PlayfairDisplay-Italic",
        "Playfair Display Bold Italic" to "PlayfairDisplay-BoldItalic",
        "PlayfairDisplay-BoldItalic" to "PlayfairDisplay-BoldItalic",
        "Poppins" to "Poppins-Bold",
        "Poppins Bold" to "Poppins-Bold",
        "Poppins-Bold" to "Poppins-Bold",
        "Poppins Black" to "Poppins-Black",
        "Poppins-Black" to "Poppins-Black",
        "Anton" to "Anton-Regular",
        "Anton-Regular" to "Anton-Regular",
        "Bebas Neue" to "BebasNeue-Regular",
        "BebasNeue-Regular" to "BebasNeue-Regular",
        "Archivo Black" to "ArchivoBlack-Regular",
        "ArchivoBlack-Regular" to "ArchivoBlack-Regular",
        "Oswald" to "Oswald-Bold",
        "Oswald Bold" to "Oswald-Bold",
        "Oswald-Bold" to "Oswald-Bold",
        "Inter" to "Inter-Bold",
        "Inter Bold" to "Inter-Bold",
        "Inter-Bold" to "Inter-Bold",
        "DM Serif Display" to "DMSerifDisplay-Regular",
        "DM Serif Display Regular" to "DMSerifDisplay-Regular",
        "DMSerifDisplay-Regular" to "DMSerifDisplay-Regular",
        "DM Serif Display Italic" to "DMSerifDisplay-Italic",
        "DMSerifDisplay-Italic" to "DMSerifDisplay-Italic",
        "Cormorant Garamond" to "CormorantGaramond-BoldItalic",
        "Cormorant Garamond Bold Italic" to "CormorantGaramond-BoldItalic",
        "CormorantGaramond-BoldItalic" to "CormorantGaramond-BoldItalic",
        "Caveat" to "Caveat-Bold",
        "Caveat Bold" to "Caveat-Bold",
        "Caveat-Bold" to "Caveat-Bold",
        "Permanent Marker" to "PermanentMarker-Regular",
        "PermanentMarker-Regular" to "PermanentMarker-Regular",
        "Bangers" to "Bangers-Regular",
        "Bangers-Regular" to "Bangers-Regular",
        "Luckiest Guy" to "LuckiestGuy-Regular",
        "LuckiestGuy-Regular" to "LuckiestGuy-Regular"
    )

    fun registerBundledFonts(context: Context) {
        val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }

        BUNDLED_FONTS.forEach { fileName ->
            val targetFont = File(fontsDir, fileName)
            if (!targetFont.exists()) {
                runCatching {
                    context.assets.open("fonts/$fileName").use { input ->
                        targetFont.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }

        // Merge bundled mappings with any user-imported .ttf / .otf files in filesDir/fonts.
        val fontMap = BUNDLED_FONT_MAP.toMutableMap()
        fontsDir.listFiles().orEmpty().forEach { file ->
            val ext = file.extension.lowercase()
            if (ext == "ttf" || ext == "otf") {
                val base = file.nameWithoutExtension
                fontMap.putIfAbsent(base, base)
                fontMap.putIfAbsent(base.replace("-", " ").replace("_", " "), base)
            }
        }

        FFmpegKitConfig.setFontDirectory(context, fontsDir.absolutePath, fontMap)
    }

    fun importCustomFont(context: Context, uri: Uri): Result<String> {
        return runCatching {
            val origName = resolveDisplayName(context, uri) ?: throw IOException("Unable to read font file name.")
            val ext = origName.substringAfterLast('.', "").lowercase()
            if (ext != "ttf" && ext != "otf") {
                throw IllegalArgumentException("Font file must be .ttf or .otf.")
            }
            val safeName = origName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
            val destFile = File(fontsDir, safeName)
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected font file.")
            input.use { stream ->
                destFile.outputStream().use { out ->
                    stream.copyTo(out)
                    out.flush()
                }
            }
            registerBundledFonts(context)
            safeName
        }
    }

    fun listImportedFonts(context: Context): List<String> {
        val fontsDir = File(context.filesDir, "fonts")
        if (!fontsDir.exists()) return emptyList()
        val bundledSet = BUNDLED_FONTS.toSet()
        return fontsDir.listFiles().orEmpty()
            .filter { (it.extension.equals("ttf", true) || it.extension.equals("otf", true)) && it.name !in bundledSet }
            .map { it.name }
            .sorted()
    }

    fun buildArguments(
        project: DirectorProject,
        mainVideoFile: File,
        assFile: File,
        outputFile: File,
        libraryMap: Map<String, LibraryAsset>,
        resolveAssetFile: (LibraryAsset) -> File
    ): List<String> {
        val args = mutableListOf<String>()

        // Input 0: Main video
        args.add("-i")
        args.add(mainVideoFile.absolutePath)

        val styleMap = project.styleOverrides.associateBy { it.id }

        // Resolve available visual assets; missing assets are skipped cleanly.
        val resolvedAssets = project.planAssets.mapNotNull { planAsset ->
            if (planAsset.type == AssetType.AUDIO) return@mapNotNull null
            val libAsset = libraryMap[planAsset.id] ?: return@mapNotNull null
            val file = resolveAssetFile(libAsset)
            if (!file.exists()) return@mapNotNull null
            planAsset to file
        }

        resolvedAssets.forEach { (planAsset, file) ->
            when (planAsset.type) {
                AssetType.IMAGE -> {
                    args.add("-loop")
                    args.add("1")
                    args.add("-i")
                    args.add(file.absolutePath)
                }

                AssetType.VIDEO -> {
                    val trimStart = (project.assetTrims[planAsset.id] ?: 0.0).coerceAtLeast(0.0)
                    args.add("-ss")
                    args.add(formatNum(trimStart))
                    args.add("-t")
                    args.add(formatNum(planAsset.durationSec))
                    args.add("-i")
                    args.add(file.absolutePath)
                }

                AssetType.AUDIO -> Unit
            }
        }

        // Resolve available SFX sound cues; missing sounds are skipped cleanly.
        val resolvedSfx = project.sfxEvents.mapNotNull { sfx ->
            val libAsset = libraryMap[sfx.id] ?: return@mapNotNull null
            val file = resolveAssetFile(libAsset)
            if (!file.exists()) return@mapNotNull null
            sfx to file
        }

        val sfxBaseInputIndex = 1 + resolvedAssets.size
        resolvedSfx.forEach { (_, file) ->
            args.add("-i")
            args.add(file.absolutePath)
        }

        val sourceFps = probeFrameRate(mainVideoFile)
        val mainHasAudio = hasAudioStream(mainVideoFile)
        val filterParts = mutableListOf<String>()

        // Step 1: Crop main video to 9:16 at full source height (supporting jump '=' and smooth eased glide '>').
        val cropXExpr = buildCropXExpression(project.cropKeyframes)
        if (project.zoomEffects.isNotEmpty()) {
            val zoomExpr = buildZoomExpression(project.zoomEffects, sourceFps)
            filterParts.add(
                "[0:v]crop=w=trunc(ih*9/16/2)*2:h=ih:x='$cropXExpr':y=0," +
                    "scale=2160:3840:flags=lanczos," +
                    "zoompan=z='$zoomExpr':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=1:s=1080x1920:fps=$sourceFps," +
                    "setsar=1,format=rgba[base0]"
            )
        } else {
            filterParts.add(
                "[0:v]crop=w=trunc(ih*9/16/2)*2:h=ih:x='$cropXExpr':y=0," +
                    "scale=1080:1920:flags=lanczos,setsar=1,format=rgba[base0]"
            )
        }

        var currentStream = "base0"

        // Step 2: Overlay assets with eased fades, optional animations, and ; style: opacity/intensity.
        resolvedAssets.forEachIndexed { index, (planAsset, assetFile) ->
            val inputIndex = index + 1
            val dur = planAsset.durationSec.coerceAtLeast(0.05)
            val fadeDur = minOf(0.2, dur / 2.0)
            val fadeOutStart = (dur - fadeDur).coerceAtLeast(0.0)
            val isFull = planAsset.placement is AssetPlacement.Full
            val styleOv = styleMap[planAsset.id]
            val opacity = (styleOv?.opacity ?: 1.0).coerceIn(0.0, 1.0)
            val intensity = (styleOv?.intensity ?: 1.0).coerceIn(0.0, 3.0)

            val scaleFilter = when (val placement = planAsset.placement) {
                AssetPlacement.Full ->
                    "scale=1080:1920:force_original_aspect_ratio=increase:flags=lanczos,crop=1080:1920"
                is AssetPlacement.Box ->
                    "scale=${placement.width}:-2:flags=lanczos"
            }

            val trimPrefix = if (planAsset.type == AssetType.IMAGE) {
                "trim=duration=${formatNum(dur)},"
            } else {
                ""
            }

            val opacityFilter = if (opacity < 0.999) {
                ",colorchannelmixer=aa=${formatNum(opacity)}"
            } else {
                ""
            }

            val baseOv = "ov_raw_$index"
            filterParts.add(
                "[$inputIndex:v]$scaleFilter,format=rgba$opacityFilter,${trimPrefix}setpts=PTS-STARTPTS[$baseOv]"
            )

            val animatedOv = when (planAsset.animation) {
                AssetAnimation.BLURIN -> {
                    val blurDur = formatNum(minOf(0.45, dur * 0.6).coerceAtLeast(0.1))
                    val sigma = formatNum((16.0 * intensity).coerceIn(2.0, 40.0))
                    val shLbl = "ov_sh_$index"
                    val blSrc = "ov_blsrc_$index"
                    val blLbl = "ov_bl_$index"
                    val outLbl = "ov_anim_$index"
                    filterParts.add("[$baseOv]split=2[$shLbl][$blSrc]")
                    filterParts.add("[$blSrc]gblur=sigma=$sigma[$blLbl]")
                    val u = "clip(T/$blurDur,0,1)"
                    val ease = "(1-pow(1-$u,3))"
                    filterParts.add(
                        "[$shLbl][$blLbl]blend=all_expr='A*$ease+B*(1-$ease)':enable='lt(T,$blurDur)'[$outLbl]"
                    )
                    outLbl
                }

                AssetAnimation.POP -> {
                    val popDur = formatNum(minOf(0.40, dur * 0.5).coerceAtLeast(0.12))
                    val outLbl = "ov_anim_$index"
                    val u = "clip((on/$sourceFps)/$popDur,0,1)"
                    val backOut = "(1+2.70158*pow($u-1,3)+1.70158*pow($u-1,2))"
                    val swing = (0.28 * intensity).coerceIn(0.05, 0.55)
                    val startScale = (1.0 - swing).coerceAtLeast(0.45)
                    val scaleExpr = if (isFull) {
                        val extra = formatNum(0.08 * intensity)
                        "if(lt(on/$sourceFps,$popDur),max(1.0,${formatNum(1.0 + 0.08 * intensity)}-$extra*$backOut),1.0)"
                    } else {
                        "if(lt(on/$sourceFps,$popDur),max(${formatNum(startScale)},${formatNum(startScale)}+${formatNum(swing)}*$backOut),1.0)"
                    }
                    val (targetW, targetH) = computeOverlaySize(assetFile, planAsset.type, planAsset.placement)
                    val rgbIn = "ov_rgb_$index"
                    val aIn = "ov_a_$index"
                    val rgbOut = "ov_rgbo_$index"
                    val aOut = "ov_ao_$index"
                    filterParts.add("[$baseOv]split=2[$rgbIn][$aIn]")
                    filterParts.add(
                        "[$rgbIn]zoompan=z='$scaleExpr':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=1:s=${targetW}x${targetH}:fps=$sourceFps[$rgbOut]"
                    )
                    filterParts.add(
                        "[$aIn]alphaextract,zoompan=z='$scaleExpr':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=1:s=${targetW}x${targetH}:fps=$sourceFps[$aOut]"
                    )
                    filterParts.add("[$rgbOut][$aOut]alphamerge,format=rgba[$outLbl]")
                    outLbl
                }

                else -> baseOv
            }

            val ovLabel = "ov$index"
            filterParts.add(
                "[$animatedOv]fade=t=in:st=0:d=${formatNum(fadeDur)}:alpha=1," +
                    "fade=t=out:st=${formatNum(fadeOutStart)}:d=${formatNum(fadeDur)}:alpha=1," +
                    "setpts=PTS+${formatNum(planAsset.startSec)}/TB[$ovLabel]"
            )

            val (baseOx, baseOy) = when (val placement = planAsset.placement) {
                AssetPlacement.Full -> 0 to 0
                is AssetPlacement.Box -> placement.x to placement.y
            }
            val startStr = formatNum(planAsset.startSec)
            val (oxExpr, oyExpr) = when (planAsset.animation) {
                AssetAnimation.FLOAT -> {
                    val elapsed = "(t-$startStr)"
                    val ampX = formatNum(4.0 * intensity)
                    val ampY = formatNum(10.0 * intensity)
                    "'$baseOx+$ampX*sin(2*PI*$elapsed/4.2)'" to "'$baseOy+$ampY*sin(2*PI*$elapsed/2.8)'"
                }

                AssetAnimation.SLIDE -> {
                    val slideDur = formatNum(minOf(0.42, dur * 0.5).coerceAtLeast(0.12))
                    val u = "clip((t-$startStr)/$slideDur,0,1)"
                    val invEase = "pow(1-$u,3)"
                    val dist = formatNum(120.0 * intensity)
                    "$baseOx" to "'$baseOy+$dist*$invEase'"
                }

                else -> "$baseOx" to "$baseOy"
            }

            val nextStream = "base${index + 1}"
            filterParts.add(
                "[$currentStream][$ovLabel]overlay=x=$oxExpr:y=$oyExpr:" +
                    "enable='between(t,${formatNum(planAsset.startSec)},${formatNum(planAsset.endSec)})':" +
                    "eof_action=pass:format=auto[$nextStream]"
            )
            currentStream = nextStream
        }

        // Step 2b: Apply 0.15s eased white flash overlays with configurable strength.
        if (project.flashEffects.isNotEmpty()) {
            val flashExpr = buildFlashIntensityExpression(project.flashEffects)
            val flashedStream = "base_flashed"
            val whiteLbl = "flash_white"
            filterParts.add("color=c=white:s=1080x1920:r=$sourceFps,format=rgba[$whiteLbl]")
            filterParts.add(
                "[$currentStream][$whiteLbl]blend=all_expr='A*(1-($flashExpr))+B*($flashExpr)':shortest=1[$flashedStream]"
            )
            currentStream = flashedStream
        }

        // Step 3: Apply ASS subtitle filter so graphics and captions render on top.
        val escapedAssPath = escapeFilterPath(assFile.absolutePath)
        filterParts.add("[$currentStream]ass='$escapedAssPath',format=yuv420p[vout]")

        // Step 4: Mix SFX with original audio without lowering the voice (normalize=0).
        val mixAudio = resolvedSfx.isNotEmpty()
        if (mixAudio) {
            val mixInputs = mutableListOf<String>()
            if (mainHasAudio) {
                filterParts.add("[0:a]aformat=sample_rates=48000:channel_layouts=stereo[voice_base]")
                mixInputs.add("[voice_base]")
            }
            resolvedSfx.forEachIndexed { idx, (sfx, _) ->
                val inIdx = sfxBaseInputIndex + idx
                val delayMs = (sfx.timeSec * 1000.0).toLong().coerceAtLeast(0L)
                val vol = formatNum(sfx.volume.coerceIn(0.0, 2.0))
                val label = "sfx_$idx"
                filterParts.add(
                    "[$inIdx:a]aformat=sample_rates=48000:channel_layouts=stereo," +
                        "volume=$vol,adelay=${delayMs}|${delayMs}[$label]"
                )
                mixInputs.add("[$label]")
            }
            val durationMode = if (mainHasAudio) "first" else "longest"
            filterParts.add(
                "${mixInputs.joinToString("")}amix=inputs=${mixInputs.size}:duration=$durationMode:" +
                    "dropout_transition=0:normalize=0[aout]"
            )
        }

        args.add("-filter_complex")
        args.add(filterParts.joinToString(";"))

        args.add("-map")
        args.add("[vout]")
        if (mixAudio) {
            args.add("-map")
            args.add("[aout]")
        } else {
            args.add("-map")
            args.add("0:a?")
        }

        args.add("-c:v")
        args.add("h264_mediacodec")
        args.add("-b:v")
        args.add("8M")
        args.add("-pix_fmt")
        args.add("yuv420p")
        if (mixAudio) {
            args.add("-c:a")
            args.add("aac")
            args.add("-b:a")
            args.add("192k")
        } else {
            args.add("-c:a")
            args.add("copy")
        }
        args.add("-movflags")
        args.add("+faststart")
        args.add("-y")
        args.add(outputFile.absolutePath)

        return args
    }

    private fun buildZoomExpression(effects: List<ZoomEffect>, fps: Int): String {
        val sorted = effects.sortedBy { it.startSec }
        val tExpr = "(on/$fps)"
        var expr = "1.0"
        for (i in sorted.size - 1 downTo 0) {
            val z = sorted[i]
            val dur = z.durationSec.coerceAtLeast(0.1)
            val ramp = minOf(0.35, dur * 0.32).coerceAtLeast(0.05)
            val start = formatNum(z.startSec)
            val end = formatNum(z.endSec)
            val rampEnd = formatNum(z.startSec + ramp)
            val holdEnd = formatNum(z.endSec - ramp)
            val rampStr = formatNum(ramp)
            val delta = formatNum(z.factor - 1.0)
            val uIn = "clip(($tExpr-$start)/$rampStr,0,1)"
            val easeIn = "($uIn*$uIn*(3-2*$uIn))"
            val uOut = "clip(($end-$tExpr)/$rampStr,0,1)"
            val easeOut = "($uOut*$uOut*(3-2*$uOut))"
            val segExpr = "if(lt($tExpr,$rampEnd),1.0+$delta*$easeIn,if(lt($tExpr,$holdEnd),${formatNum(z.factor)},1.0+$delta*$easeOut))"
            expr = "if(between($tExpr,$start,$end),$segExpr,$expr)"
        }
        return expr
    }

    private fun buildFlashIntensityExpression(flashes: List<FlashEffect>): String {
        return flashes.joinToString("+") { f ->
            val t0 = formatNum(f.timeSec)
            val dur = formatNum(f.durationSec.coerceAtLeast(0.05))
            val peak = formatNum(f.strength.coerceIn(0.0, 1.0))
            val u = "clip((T-$t0)/$dur,0,1)"
            "if(between(T,$t0,${formatNum(f.timeSec + f.durationSec)}),$peak*pow(1-$u,3),0)"
        }.let { "min(1.0,$it)" }
    }

    private fun buildCropXExpression(keyframes: List<CropKeyframe>): String {
        if (keyframes.isEmpty()) return "(iw-ow)/2"
        val sorted = keyframes.sortedBy { it.timeSec }
        if (sorted.size == 1) {
            return "clip(${formatNum(sorted.first().xPixels)},0,iw-ow)"
        }

        // Jump ('=') holds previous value until keyframe time, Glide ('>') eases smoothly from previous keyframe arriving at k1.timeSec.
        var expr = formatNum(sorted.last().xPixels)
        for (i in sorted.size - 2 downTo 0) {
            val k0 = sorted[i]
            val k1 = sorted[i + 1]
            val segExpr = if (k1.mode == CropMode.GLIDE) {
                val dt = (k1.timeSec - k0.timeSec).coerceAtLeast(0.0001)
                val dx = k1.xPixels - k0.xPixels
                val u = "clip((t-${formatNum(k0.timeSec)})/${formatNum(dt)},0,1)"
                val smooth = "($u*$u*(3-2*$u))"
                "${formatNum(k0.xPixels)}+${formatNum(dx)}*$smooth"
            } else {
                formatNum(k0.xPixels)
            }
            expr = "if(lt(t,${formatNum(k1.timeSec)}),$segExpr,$expr)"
        }
        val first = sorted.first()
        expr = "if(lt(t,${formatNum(first.timeSec)}),${formatNum(first.xPixels)},$expr)"
        return "clip($expr,0,iw-ow)"
    }

    private fun probeFrameRate(file: File): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    val fps = format.getInteger(MediaFormat.KEY_FRAME_RATE)
                    if (fps in 15..120) return fps
                }
            }
            30
        } catch (_: Throwable) {
            30
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun hasAudioStream(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) return true
            }
            false
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun computeOverlaySize(
        file: File,
        type: AssetType,
        placement: AssetPlacement
    ): Pair<Int, Int> {
        if (placement is AssetPlacement.Full) return 1080 to 1920
        val box = placement as AssetPlacement.Box
        val targetW = (box.width / 2) * 2
        val (srcW, srcH) = if (type == AssetType.IMAGE) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            opts.outWidth to opts.outHeight
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                w to h
            } catch (_: Throwable) {
                0 to 0
            } finally {
                runCatching { retriever.release() }
            }
        }
        val targetH = if (srcW > 0 && srcH > 0) {
            ((srcH.toDouble() * targetW / srcW) / 2.0).toInt().coerceAtLeast(1) * 2
        } else {
            targetW
        }
        return targetW.coerceAtLeast(2) to targetH.coerceAtLeast(2)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun escapeFilterPath(path: String): String {
        return path
            .replace("\\", "\\\\")
            .replace(":", "\\:")
            .replace("'", "\\'")
    }

    private fun formatNum(value: Double): String {
        return String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')
    }
}
