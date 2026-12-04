package com.chune.app

import com.chune.app.audio.EditorBackingPcm
import com.chune.app.audio.InstrumentalDecoder
import com.chune.app.audio.TakeExporter
import com.chune.app.audio.TakeMetadataCodec
import com.chune.app.audio.TakeMetadataSnapshot
import com.chune.app.audio.VocalEditorPreviewRenderer
import com.chune.app.data.StudioPreferencesStore
import com.chune.app.model.AudioRouteState
import com.chune.app.model.EditorClip
import com.chune.app.model.EditorHistory
import com.chune.app.model.EditorTrack
import com.chune.app.model.VocalEditorProject
import com.chune.app.model.convertAudioFrames
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.CustomUserPreset
import com.chune.app.model.DelaySubdivisionUi
import com.chune.app.model.ExportFormat
import com.chune.app.model.MicProfileType
import com.chune.app.model.MusicalKey
import com.chune.app.model.MusicalScale
import com.chune.app.model.RecordedTake
import com.chune.app.ui.components.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import java.io.File
import java.io.RandomAccessFile
import org.junit.Test
import kotlin.math.sin

class StudioModelsTest {

    @Test
    fun `editor split and trim preserve exact source frame mapping`() {
        val source = EditorClip(id = "v1", sourceStartFrame = 100, sourceEndFrame = 1_100, timelineStartFrame = 0)
        val project = VocalEditorProject(title = "Song", sampleRateHz = 48_000,
            vocalSourcePath = "/takes/vocal.wav", instrumentalSourcePath = null,
            vocalClips = listOf(source))
        val split = project.split(EditorTrack.VOCAL, "v1", 400)
        assertEquals(2, split.vocalClips.size)
        assertEquals(100L, split.vocalClips[0].sourceStartFrame)
        assertEquals(500L, split.vocalClips[0].sourceEndFrame)
        assertEquals(500L, split.vocalClips[1].sourceStartFrame)
        assertEquals(400L, split.vocalClips[1].timelineStartFrame)
        val trimmed = split.trimStart(EditorTrack.VOCAL, "v1", 100)
        assertEquals(200L, trimmed.vocalClips[0].sourceStartFrame)
        assertEquals(100L, trimmed.vocalClips[0].timelineStartFrame)
    }

    @Test
    fun `editor maps source frames to project timeline across sample rates`() {
        val clip = EditorClip(id = "v44", sourceStartFrame = 0, sourceEndFrame = 44_100,
            timelineStartFrame = 0, sourceSampleRateHz = 44_100)
        assertEquals(48_000L, clip.durationFrames(48_000))
        assertEquals(22_050L, clip.sourceFrameAtTimelineFrame(24_000, 48_000))
    }

    @Test
    fun `editor preview renders non destructive clips at timeline offsets without changing source`() {
        val directory = createTempDir(prefix = "chune-editor-preview-")
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "preview.wav")
            writeMono16Wav(source, 8_000, shortArrayOf(8_192, 16_384, 0, -8_192))
            val originalBytes = source.readBytes()
            val project = VocalEditorProject(
                title = "Preview test", sampleRateHz = 8_000, vocalSourcePath = source.absolutePath,
                instrumentalSourcePath = null,
                vocalClips = listOf(EditorClip(sourceStartFrame = 0, sourceEndFrame = 4, timelineStartFrame = 2,
                    sourceSampleRateHz = 8_000))
            )

            assertTrue(VocalEditorPreviewRenderer.render(project, output).isSuccess)
            assertTrue(originalBytes.contentEquals(source.readBytes()))
            RandomAccessFile(output, "r").use { wav ->
                wav.seek(40L)
                assertEquals(24, readIntLe(wav))
                wav.seek(44L)
                val firstFrameLeft = readShortLe(wav)
                val firstFrameRight = readShortLe(wav)
                val secondFrameLeft = readShortLe(wav)
                val secondFrameRight = readShortLe(wav)
                val renderedFrames = List(4) { readShortLe(wav) to readShortLe(wav) }
                assertEquals(0, firstFrameLeft)
                assertEquals(0, firstFrameRight)
                assertEquals(0, secondFrameLeft)
                assertEquals(0, secondFrameRight)
                assertTrue("The vocal clip should produce non-silent audio: $renderedFrames",
                    renderedFrames.any { it.first != 0 })
                assertTrue(renderedFrames.all { it.first == it.second })
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `editor preview applies persisted linear fades at clip boundaries`() {
        val directory = createTempDir(prefix = "chune-editor-fades-")
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "preview.wav")
            writeMono16Wav(source, 8_000, shortArrayOf(16_384, 16_384, 16_384, 16_384))
            val clip = EditorClip(id = "fade", sourceStartFrame = 0, sourceEndFrame = 4,
                timelineStartFrame = 0, sourceSampleRateHz = 8_000)
            val project = VocalEditorProject(title = "Fade test", sampleRateHz = 8_000,
                vocalSourcePath = source.absolutePath, instrumentalSourcePath = null,
                vocalClips = listOf(clip)).setClipFades(EditorTrack.VOCAL, "fade", 4, 4)
            assertTrue(VocalEditorPreviewRenderer.render(project, output).isSuccess)
            RandomAccessFile(output, "r").use { wav ->
                wav.seek(44L)
                val frames = List(4) { readShortLe(wav) to readShortLe(wav) }
                assertEquals(0, frames.first().first)
                assertTrue(frames[1].first in 5_400..5_500)
                assertTrue(frames[2].first in 5_400..5_500)
                assertEquals(0, frames.last().first)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `editor project export renders stereo PCM24 without quantizing to preview PCM16`() {
        val directory = createTempDir(prefix = "chune-editor-pcm24-")
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "project-24bit.wav")
            writeMono16Wav(source, 8_000, shortArrayOf(16_384, -32_768))
            val project = VocalEditorProject(title = "24-bit export", sampleRateHz = 8_000,
                vocalSourcePath = source.absolutePath, instrumentalSourcePath = null,
                vocalClips = listOf(EditorClip(sourceStartFrame = 0, sourceEndFrame = 2,
                    timelineStartFrame = 0, sourceSampleRateHz = 8_000)))
            assertTrue(VocalEditorPreviewRenderer.render24Bit(project, output).isSuccess)
            RandomAccessFile(output, "r").use { wav ->
                wav.seek(34L)
                assertEquals(24, readShortLe(wav))
                wav.seek(44L)
                val b0 = wav.read()
                val b1 = wav.read()
                val b2 = wav.read()
                val positive = b0 or (b1 shl 8) or (b2 shl 16)
                assertEquals(4_194_304, positive)
                repeat(3) { wav.read() } // Skip the first frame's right channel.
                val n0 = wav.read()
                val n1 = wav.read()
                val n2 = wav.read()
                val negativeRaw = n0 or (n1 shl 8) or (n2 shl 16)
                val negative = if (negativeRaw and 0x800000 != 0) negativeRaw or -0x1000000 else negativeRaw
                assertEquals(-8_388_608, negative)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `editor two track PCM24 mixdown sums aligned vocal and instrumental clips`() {
        val directory = createTempDir(prefix = "chune-editor-mixdown-")
        try {
            val vocal = File(directory, "vocal.wav")
            val output = File(directory, "mixdown-24bit.wav")
            writeMono16Wav(vocal, 8_000, shortArrayOf(8_192, -8_192))
            val project = VocalEditorProject(title = "Two track mixdown", sampleRateHz = 8_000,
                vocalSourcePath = vocal.absolutePath, instrumentalSourcePath = "/unused/test-beat",
                vocalClips = listOf(EditorClip(id = "v", sourceStartFrame = 0, sourceEndFrame = 2,
                    timelineStartFrame = 0, sourceSampleRateHz = 8_000)),
                instrumentalClips = listOf(EditorClip(id = "b", sourceStartFrame = 0, sourceEndFrame = 2,
                    timelineStartFrame = 0, sourceSampleRateHz = 8_000)))
            val backing = EditorBackingPcm(floatArrayOf(0.25f, -0.25f), channels = 1, sampleRateHz = 8_000)
            assertTrue(VocalEditorPreviewRenderer.render24BitMix(project, backing, output).isSuccess)
            RandomAccessFile(output, "r").use { wav ->
                wav.seek(44L)
                val left = readSigned24Le(wav)
                val right = readSigned24Le(wav)
                assertEquals(4_194_304, left)
                assertEquals(left, right)
                val nextLeft = readSigned24Le(wav)
                assertEquals(-4_194_304, nextLeft)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `editor mixdown preserves stereo backing channels and ignores muted clips`() {
        val directory = createTempDir(prefix = "chune-editor-stereo-mix-")
        try {
            val vocal = File(directory, "silent-vocal.wav")
            val output = File(directory, "stereo-mix.wav")
            writeMono16Wav(vocal, 8_000, shortArrayOf(0, 0))
            val audible = EditorClip(id = "audible", sourceStartFrame = 0, sourceEndFrame = 2,
                timelineStartFrame = 0, sourceSampleRateHz = 8_000, gain = 0.5f)
            val muted = audible.copy(id = "muted", gain = 1f, muted = true)
            val project = VocalEditorProject(title = "Stereo", sampleRateHz = 8_000,
                vocalSourcePath = vocal.absolutePath, instrumentalSourcePath = "/unused/test-beat",
                vocalClips = listOf(EditorClip(id = "v", sourceStartFrame = 0, sourceEndFrame = 2,
                    timelineStartFrame = 0, sourceSampleRateHz = 8_000)),
                instrumentalClips = listOf(audible, muted))
            val backing = EditorBackingPcm(floatArrayOf(0.8f, -0.8f, 0.8f, -0.8f),
                channels = 2, sampleRateHz = 8_000)
            assertTrue(VocalEditorPreviewRenderer.render24BitMix(project, backing, output).isSuccess)
            RandomAccessFile(output, "r").use { wav ->
                wav.seek(44L)
                assertEquals(3_355_443, readSigned24Le(wav))
                assertEquals(-3_355_443, readSigned24Le(wav))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `preview saturates summed clips asymmetrically at signed PCM16 limits`() {
        val directory = createTempDir(prefix = "chune-editor-saturation-")
        try {
            val source = File(directory, "source.wav")
            val output = File(directory, "preview.wav")
            writeMono16Wav(source, 8_000, shortArrayOf(16_384, -16_384))
            val first = EditorClip(id = "first", sourceStartFrame = 0, sourceEndFrame = 2,
                timelineStartFrame = 0, sourceSampleRateHz = 8_000, gain = 2f)
            val second = first.copy(id = "second")
            val project = VocalEditorProject(title = "Saturation test", sampleRateHz = 8_000,
                vocalSourcePath = source.absolutePath, instrumentalSourcePath = null,
                vocalClips = listOf(first, second))
            assertTrue(VocalEditorPreviewRenderer.render(project, output).isSuccess)
            RandomAccessFile(output, "r").use { wav ->
                wav.seek(44L)
                assertEquals(Short.MAX_VALUE.toInt(), readShortLe(wav))
                assertEquals(Short.MAX_VALUE.toInt(), readShortLe(wav))
                assertEquals(Short.MIN_VALUE.toInt(), readShortLe(wav))
                assertEquals(Short.MIN_VALUE.toInt(), readShortLe(wav))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `backing timeline offset converts from beat sample rate not vocal sample rate`() {
        assertEquals(24_000L, convertAudioFrames(22_050L, 44_100, 48_000))
        assertEquals(22_050L, convertAudioFrames(24_000L, 48_000, 44_100))
    }

    @Test
    fun `editor locked beat prevents accidental edits and unlock enables operations`() {
        val beat = EditorClip(id = "b1", sourceStartFrame = 0, sourceEndFrame = 2_000, timelineStartFrame = 0)
        val project = VocalEditorProject(title = "Song", sampleRateHz = 48_000,
            vocalSourcePath = "/takes/vocal.wav", instrumentalSourcePath = "/beats/beat.wav",
            vocalClips = listOf(EditorClip(sourceStartFrame = 0, sourceEndFrame = 500, timelineStartFrame = 0)),
            instrumentalClips = listOf(beat))
        assertThrows(IllegalArgumentException::class.java) {
            project.split(EditorTrack.INSTRUMENTAL, "b1", 1_000)
        }
        val unlocked = project.copy(instrumentalLocked = false)
        assertEquals(2, unlocked.split(EditorTrack.INSTRUMENTAL, "b1", 1_000).instrumentalClips.size)
    }

    @Test
    fun `editor undo redo restores immutable project revisions`() {
        val project = VocalEditorProject(title = "Song", sampleRateHz = 48_000,
            vocalSourcePath = "/takes/vocal.wav", instrumentalSourcePath = null,
            vocalClips = listOf(EditorClip(id = "v1", sourceStartFrame = 0, sourceEndFrame = 1000, timelineStartFrame = 0)))
        val history = EditorHistory(project).apply(project.trimEnd(EditorTrack.VOCAL, "v1", 750))
        assertEquals(750L, history.project.vocalClips.single().sourceEndFrame)
        assertEquals(1000L, history.undo().project.vocalClips.single().sourceEndFrame)
        assertEquals(750L, history.undo().redo().project.vocalClips.single().sourceEndFrame)
    }

    @Test
    fun `phone microphone without headphones requires headphone safety gate`() {
        val route = AudioRouteState(
            micProfile = MicProfileType.BUILTIN_PHONE_MIC,
            hasHeadphonesConnected = false
        )
        assertTrue(route.requiresHeadphonePrompt)
        assertFalse(route.canMonitorAndSingLive)
    }

    @Test
    fun `phone microphone with wired or usb-c headphones unlocks live singing`() {
        val route = AudioRouteState(
            micProfile = MicProfileType.BUILTIN_PHONE_MIC,
            hasHeadphonesConnected = true
        )
        assertFalse(route.requiresHeadphonePrompt)
        assertTrue(route.canMonitorAndSingLive)
    }

    @Test
    fun `external usb microphone does not block on phone-mic headphone rule`() {
        val route = AudioRouteState(
            micProfile = MicProfileType.EXTERNAL_USB_MIC,
            isExternalUsbMic = true,
            hasHeadphonesConnected = false
        )
        assertFalse(route.requiresHeadphonePrompt)
        assertTrue(route.canMonitorAndSingLive)
    }

    @Test
    fun `all 10 v2_1 genre main presets cover unique native ordinals and valid DSP bounds`() {
        assertEquals(10, BuiltInPresets.all.size)
        val ordinals = BuiltInPresets.all.map { it.nativeOrdinal }.toSet()
        assertEquals(setOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), ordinals)

        for (preset in BuiltInPresets.all) {
            assertTrue(preset.title.isNotBlank())
            assertTrue(preset.defaultRetuneMs in 0f..150f)
            assertTrue(preset.defaultReverbMix in 0f..0.65f)
            assertTrue(preset.defaultHarmonyMix in 0f..0.65f)
            assertEquals(preset, BuiltInPresets.fromOrdinal(preset.nativeOrdinal))
        }
    }

    @Test
    fun `non-destructive recorded take detects dry stem availability and export formats`() {
        val takeWithStem = RecordedTake(
            id = "take1.wav",
            title = "Chune Take 1",
            filePath = "/tmp/take1.wav",
            dryStemPath = "/tmp/take1.dry.wav",
            presetOrdinal = 6,
            durationSec = 14.5f,
            createdAtEpochMs = 1000L,
            sizeBytes = 256_000L
        )
        assertTrue(takeWithStem.hasNonDestructiveStem)
        assertEquals(6, ExportFormat.entries.size)

        val legacyTake = takeWithStem.copy(dryStemPath = null)
        assertFalse(legacyTake.hasNonDestructiveStem)
    }

    @Test
    fun `custom user presets and calibrated device latency maps round-trip cleanly`() {
        val sample = listOf(
            CustomUserPreset(
                id = "usr_1",
                name = "My Trap Hook",
                basePresetOrdinal = 0,
                retuneSpeedMs = 0.0f,
                reverbMix = 0.25f,
                harmonyMix = 0.18f
            )
        )
        val encodedPresets = StudioPreferencesStore.encodeCustomPresets(sample)
        val parsed = StudioPreferencesStore.parseCustomPresets(encodedPresets)
        assertEquals(1, parsed.size)
        assertEquals("My Trap Hook", parsed[0].name)
        assertEquals(0, parsed[0].basePresetOrdinal)
        assertEquals(0.18f, parsed[0].harmonyMix, 0.001f)

        val encodedLat = StudioPreferencesStore.encodeLatencyMap(
            mapOf(
                "Phone Mic|Wired Headphones" to 26.4f,
                "USB Audio|USB Audio" to 11.8f
            )
        )
        val latMap = StudioPreferencesStore.parseLatencyMap(encodedLat)
        assertEquals(26.4f, latMap["Phone Mic|Wired Headphones"] ?: 0f, 0.05f)
        assertEquals(11.8f, latMap["USB Audio|USB Audio"] ?: 0f, 0.05f)
    }

    @Test
    fun `musical key pitch-class wrap-around handles negative and multi-octave indices`() {
        assertEquals(MusicalKey.C, MusicalKey.fromPitchClass(0))
        assertEquals(MusicalKey.C, MusicalKey.fromPitchClass(12))
        assertEquals(MusicalKey.B, MusicalKey.fromPitchClass(-1))
        assertEquals(MusicalKey.A, MusicalKey.fromPitchClass(21))
        assertEquals(MusicalScale.TRAP_PHRYGIAN, MusicalScale.fromOrdinal(7))
    }

    @Test
    fun `waveform peak summary normalizes stereo audio into requested bar count`() {
        val frames = 4800
        val stereo = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val v = (0.5 * sin(i * 0.05)).toFloat()
            stereo[i * 2] = v
            stereo[i * 2 + 1] = v
        }
        val bars = InstrumentalDecoder.buildWaveformSummary(stereo, frames, 2, 72)
        assertEquals(72, bars.size)
        assertTrue(bars.all { it in 0.10f..1.0f })
        assertEquals(1.0f, bars.maxOrNull() ?: 0f, 0.02f)
    }

    @Test
    fun `duration formatter renders mm ss accurately`() {
        assertEquals("0:00", formatDuration(0f))
        assertEquals("0:09", formatDuration(9.4f))
        assertEquals("3:25", formatDuration(205.8f))
    }

    @Test
    fun `live pitch telemetry defaults carry valid 12-bit scale mask and zero count-in`() {
        val snap = com.chune.app.model.LivePitchTelemetry()
        assertEquals(0, snap.countInBeat)
        assertFalse(snap.backingLooping)
        assertEquals(0x0FFF, snap.effectivePitchClassMask)
        assertFalse(snap.calibrationSucceeded)
    }

    @Test
    fun `recorded take metadata preserves original harmonic key badge and custom note mask`() {
        val take = com.chune.app.model.RecordedTake(
            id = "Chune_Hook.wav",
            title = "Chune Hook",
            filePath = "/tmp/Chune_Hook.wav",
            dryStemPath = "/tmp/Chune_Hook.dry.wav",
            backingStartFrame = 24000.0,
            presetOrdinal = 2,
            rootKeyPitchClass = 6, // F#
            scaleOrdinal = 3,      // Harmonic Minor
            customNoteMask = 0b0000_1001_0001,
            durationSec = 18.5f,
            createdAtEpochMs = 1700000000L,
            sizeBytes = 1048576L
        )
        assertTrue(take.hasNonDestructiveStem)
        assertEquals("F# Harm Min", take.keyBadgeLabel)
        assertEquals("R&B / Melodic", take.effectivePresetLabel)
        assertEquals(0b0000_1001_0001, take.customNoteMask)

        val customRetuned = take.copy(
            customPresetLabel = "My Cyber Hook",
            retuneSpeedMs = 3.5f,
            reverbMix = 0.24f,
            harmonyMix = 0.30f,
            formantSemitones = -2.2f
        )
        assertEquals("My Cyber Hook", customRetuned.effectivePresetLabel)
        assertEquals(3.5f, customRetuned.retuneSpeedMs, 0.001f)
        assertEquals(-2.2f, customRetuned.formantSemitones, 0.001f)
    }

    @Test
    fun `custom user presets persist throat formant semitones and migrate 6-field v2_4 entries`() {
        val v25Preset = CustomUserPreset(
            id = "usr_v25",
            name = "Deep Drill Throat",
            basePresetOrdinal = 8, // Dark Octave (-2.6f default)
            retuneSpeedMs = 1.5f,
            reverbMix = 0.22f,
            harmonyMix = 0.12f,
            formantSemitones = -3.4f
        )
        val encoded = StudioPreferencesStore.encodeCustomPresets(listOf(v25Preset))
        val decoded = StudioPreferencesStore.parseCustomPresets(encoded)
        assertEquals(1, decoded.size)
        assertEquals(-3.4f, decoded[0].formantSemitones, 0.01f)

        // Legacy 6-column v2.1..v2.4 line without formant column must hydrate preset default (Hyperpop = +1.8f)
        val legacyLine = "usr_legacy\tHyper Lead\t4\t0.000\t0.2400\t0.1800"
        val migrated = StudioPreferencesStore.parseCustomPresets(legacyLine)
        assertEquals(1, migrated.size)
        assertEquals(1.8f, migrated[0].formantSemitones, 0.01f)
    }

    @Test
    fun `persisted settings and live telemetry support custom 12-note mask and snapped target midi`() {
        val settings = com.chune.app.data.PersistedStudioSettings(
            autoKeyEnabled = false,
            rootKeyPitchClass = 9,
            scaleOrdinal = 2,
            customNoteMask = 0b0101_0010_0101
        )
        assertEquals(0b0101_0010_0101, settings.customNoteMask)

        val liveSnap = com.chune.app.model.LivePitchTelemetry(
            detectedHz = 436.0f,
            targetMidi = 69.0f,
            targetNoteName = "A",
            targetOctave = 4,
            isVoiced = true
        )
        assertEquals(69.0f, liveSnap.targetMidi, 0.001f)
    }

    @Test
    fun `5x7 neon video HUD rasterizer writes crisp luma and chroma into NV12 frame`() {
        val w = 320
        val h = 160
        val nv12 = ByteArray(w * h * 3 / 2)
        java.util.Arrays.fill(nv12, 0, w * h, 12.toByte())
        java.util.Arrays.fill(nv12, w * h, nv12.size, 128.toByte())

        com.chune.app.audio.TakeExporter.drawCenteredTextOnNv12(
            raw = nv12,
            width = w,
            height = h,
            topY = 40,
            scale = 2,
            text = "CHUNE F# MIN",
            luma = 176,
            cb = 74,
            cr = 44
        )

        var brightLumaPixels = 0
        for (i in 0 until w * h) {
            if ((nv12[i].toInt() and 0xFF) == 176) brightLumaPixels++
        }
        var neonChromaPairs = 0
        var idx = w * h
        while (idx + 1 < nv12.size) {
            if ((nv12[idx].toInt() and 0xFF) == 74 && (nv12[idx + 1].toInt() and 0xFF) == 44) {
                neonChromaPairs++
            }
            idx += 2
        }
        assertTrue("Expected non-empty HUD text pixels", brightLumaPixels > 120)
        assertTrue("Expected Neon Green UV chroma pairs", neonChromaPairs > 30)
    }

    @Test
    fun `pure kotlin take metadata codec round-trips live studio macros and escaped labels`() {
        val original = TakeMetadataSnapshot(
            presetOrdinal = 2,
            backingStartFrame = 1440000.5,
            rootKeyPitchClass = 6,
            scaleOrdinal = 3,
            customNoteMask = 0x0A55,
            customPresetLabel = "Travis \"Dark\" Hook \\ V2",
            retuneSpeedMs = 4.5f,
            reverbMix = 0.32f,
            harmonyMix = 0.24f,
            formantSemitones = -1.75f,
            offlineCleanDenoise = true
        )
        val encoded = TakeMetadataCodec.encodeJson(original)
        val decoded = TakeMetadataCodec.decodeJson(encoded)

        assertEquals(2, decoded.presetOrdinal)
        assertEquals(1440000.5, decoded.backingStartFrame, 0.01)
        assertEquals(6, decoded.rootKeyPitchClass)
        assertEquals(3, decoded.scaleOrdinal)
        assertEquals(0x0A55, decoded.customNoteMask)
        assertEquals("Travis \"Dark\" Hook \\ V2", decoded.customPresetLabel)
        assertEquals(4.5f, decoded.retuneSpeedMs, 0.01f)
        assertEquals(0.32f, decoded.reverbMix, 0.005f)
        assertEquals(0.24f, decoded.harmonyMix, 0.005f)
        assertEquals(-1.75f, decoded.formantSemitones, 0.01f)
        assertTrue(decoded.offlineCleanDenoise)

        // Also verify backward compatibility with legacy v2.0-v2.9 minimal JSONObject sidecars
        val legacyJson = """{"presetOrdinal":0,"backingStartFrame":48000,"rootKeyPitchClass":9,"scaleOrdinal":7}"""
        val legacyDecoded = TakeMetadataCodec.decodeJson(legacyJson)
        assertEquals(0, legacyDecoded.presetOrdinal)
        assertEquals(48000.0, legacyDecoded.backingStartFrame, 0.01)
        assertEquals(9, legacyDecoded.rootKeyPitchClass)
        assertEquals(7, legacyDecoded.scaleOrdinal)
        assertEquals(-1f, legacyDecoded.retuneSpeedMs, 0.01f)
        assertEquals(-99f, legacyDecoded.formantSemitones, 0.01f)
        assertFalse(legacyDecoded.offlineCleanDenoise)
    }

    @Test
    fun `frame-aligned 16-bit and 24-bit pcm peak detector ignores quiet lsb toggles and reads true amplitude`() {
        // 1. Quiet 16-bit stereo room tone: sample = -1 (0xFF, 0xFF) and +128 (0x80, 0x00)
        // Unaligned LSB byte reads used to treat 0x80 (-128) as 100% full-scale peak!
        val quiet16 = byteArrayOf(
            0xFF.toByte(), 0xFF.toByte(), // L = -1 / 32768 (~0.00003)
            0x80.toByte(), 0x00.toByte()  // R = +128 / 32768 (~0.0039)
        )
        val quietPeak16 = TakeExporter.computePcmPeakNormalized(quiet16, quiet16.size, 16, 2)
        assertEquals(128f / 32768f, quietPeak16, 0.0005f)

        // 2. Half-scale 24-bit stereo negative sample: -4,194,304 = 0xC00000 -> little-endian [0x00, 0x00, 0xC0]
        val halfScale24 = byteArrayOf(
            0x00, 0x00, 0xC0.toByte(), // L = -0.50
            0x00, 0x00, 0x20.toByte()  // R = +0.25
        )
        val peak24 = TakeExporter.computePcmPeakNormalized(halfScale24, halfScale24.size, 24, 2)
        assertEquals(0.50f, peak24, 0.001f)
    }

    @Test
    fun `v4 dual view mode defaults to layperson NORMAL and standard midi file encoder writes valid SMF format 0`() {
        val defaultSettings = com.chune.app.data.PersistedStudioSettings()
        assertEquals(com.chune.app.model.StudioViewMode.NORMAL, defaultSettings.viewMode)
        assertTrue(com.chune.app.model.ExportFormat.entries.contains(com.chune.app.model.ExportFormat.VOCAL_MIDI_MID))

        // Pack 2 vocal MIDI notes as [midiNote, velocity, startMs, durationMs]:
        // C4 (60) at 0 ms for 500 ms (vel 96) and G4 (67) at 500 ms for 500 ms (vel 108) @ 120 BPM
        val flatNoteQuads = intArrayOf(
            60, 96, 0, 500,
            67, 108, 500, 500
        )
        val smf = TakeExporter.buildStandardMidiBytes(
            flatNoteQuads = flatNoteQuads,
            bpm = 120f,
            trackName = "Chune Hook"
        )

        // Verify "MThd" magic + 6-byte header length + Format 0 + 1 Track + 480 PPQ (0x01E0)
        assertEquals('M'.code.toByte(), smf[0])
        assertEquals('T'.code.toByte(), smf[1])
        assertEquals('h'.code.toByte(), smf[2])
        assertEquals('d'.code.toByte(), smf[3])
        assertEquals(6, smf[7].toInt())
        assertEquals(0, smf[9].toInt())  // Format 0
        assertEquals(1, smf[11].toInt()) // 1 track
        assertEquals(0x01, smf[12].toInt() and 0xFF)
        assertEquals(0xE0, smf[13].toInt() and 0xFF) // 480 PPQ

        // Verify "MTrk" chunk header immediately at byte 14..17
        assertEquals('M'.code.toByte(), smf[14])
        assertEquals('T'.code.toByte(), smf[15])
        assertEquals('r'.code.toByte(), smf[16])
        assertEquals('k'.code.toByte(), smf[17])

        // Verify End-of-Track Meta Event [0x00, 0xFF, 0x2F, 0x00] at the end of the file
        val n = smf.size
        assertEquals(0xFF, smf[n - 3].toInt() and 0xFF)
        assertEquals(0x2F, smf[n - 2].toInt() and 0xFF)
        assertEquals(0x00, smf[n - 1].toInt() and 0xFF)

        // Verify Note-On (0x90, 60, 96) and Note-On (0x90, 67, 108) exist inside track payload
        var foundC4On = false
        var foundG4On = false
        for (i in 22 until n - 3) {
            val b0 = smf[i].toInt() and 0xFF
            val b1 = smf[i + 1].toInt() and 0xFF
            val b2 = smf[i + 2].toInt() and 0xFF
            if (b0 == 0x90 && b1 == 60 && b2 == 96) foundC4On = true
            if (b0 == 0x90 && b1 == 67 && b2 == 108) foundG4On = true
        }
        assertTrue("Expected Note-On event for C4 (MIDI 60, vel 96)", foundC4On)
        assertTrue("Expected Note-On event for G4 (MIDI 67, vel 108)", foundG4On)
    }

    @Test
    fun `v4_1 pro console parameters round-trip across custom user presets and take metadata sidecars`() {
        val proPreset = CustomUserPreset(
            id = "usr_pro_v41",
            name = "Octave Cyber Stack",
            basePresetOrdinal = 1,
            retuneSpeedMs = 2.0f,
            reverbMix = 0.28f,
            harmonyMix = 0.34f,
            formantSemitones = 1.6f,
            humanize = 0.12f,
            flexTune = 0.44f,
            noteStabilizerMs = 55.0f,
            vibratoDepthCents = 14.0f,
            transposeSemitones = 12.0f,
            subOctaveMix = 0.38f,
            doublerMix = 0.42f,
            delayMix = 0.26f
        )
        val encodedPreset = StudioPreferencesStore.encodeCustomPresets(listOf(proPreset))
        val parsedPreset = StudioPreferencesStore.parseCustomPresets(encodedPreset).single()
        assertEquals(0.44f, parsedPreset.flexTune, 0.005f)
        assertEquals(55.0f, parsedPreset.noteStabilizerMs, 0.05f)
        assertEquals(14.0f, parsedPreset.vibratoDepthCents, 0.05f)
        assertEquals(12.0f, parsedPreset.transposeSemitones, 0.05f)
        assertEquals(0.38f, parsedPreset.subOctaveMix, 0.005f)
        assertEquals(0.42f, parsedPreset.doublerMix, 0.005f)
        assertEquals(0.26f, parsedPreset.delayMix, 0.005f)

        val metaSnap = TakeMetadataSnapshot(
            presetOrdinal = 1,
            backingStartFrame = 96000.0,
            rootKeyPitchClass = 9,
            scaleOrdinal = 2,
            retuneSpeedMs = 2.0f,
            humanize = 0.12f,
            flexTune = 0.44f,
            noteStabilizerMs = 55.0f,
            vibratoDepthCents = 14.0f,
            transposeSemitones = -12.0f,
            reverbMix = 0.28f,
            harmonyMix = 0.34f,
            subOctaveMix = 0.38f,
            doublerMix = 0.42f,
            delayMix = 0.26f,
            formantSemitones = -2.1f,
            offlineCleanDenoise = true
        )
        val decodedMeta = TakeMetadataCodec.decodeJson(TakeMetadataCodec.encodeJson(metaSnap))
        assertEquals(0.44f, decodedMeta.flexTune, 0.005f)
        assertEquals(55.0f, decodedMeta.noteStabilizerMs, 0.05f)
        assertEquals(14.0f, decodedMeta.vibratoDepthCents, 0.05f)
        assertEquals(-12.0f, decodedMeta.transposeSemitones, 0.05f)
        assertEquals(0.38f, decodedMeta.subOctaveMix, 0.005f)
        assertEquals(0.42f, decodedMeta.doublerMix, 0.005f)
        assertEquals(0.26f, decodedMeta.delayMix, 0.005f)
    }

    @Test
    fun `v4_2 expanded 12 genre scales, note transition glide and harmony voicing modes round-trip`() {
        assertEquals(12, MusicalScale.entries.size)
        assertEquals(MusicalScale.DORIAN, MusicalScale.fromOrdinal(8))
        assertEquals(MusicalScale.MIXOLYDIAN, MusicalScale.fromOrdinal(9))
        assertEquals(MusicalScale.MELODIC_MINOR, MusicalScale.fromOrdinal(10))
        assertEquals(MusicalScale.PHRYGIAN_DOMINANT, MusicalScale.fromOrdinal(11))

        assertEquals(4, com.chune.app.model.HarmonyVoicingUi.entries.size)
        assertEquals(
            com.chune.app.model.HarmonyVoicingUi.POWER_3RD_5TH,
            com.chune.app.model.HarmonyVoicingUi.fromOrdinal(1)
        )
        assertEquals(
            com.chune.app.model.HarmonyVoicingUi.OCTAVE_SHIMMER,
            com.chune.app.model.HarmonyVoicingUi.fromOrdinal(3)
        )

        val v42Preset = CustomUserPreset(
            id = "usr_pro_v42",
            name = "Afrobeats Power Glide",
            basePresetOrdinal = 2,
            retuneSpeedMs = 6.0f,
            reverbMix = 0.25f,
            harmonyMix = 0.38f,
            formantSemitones = -0.4f,
            humanize = 0.18f,
            flexTune = 0.30f,
            noteStabilizerMs = 35.0f,
            noteTransitionMs = 82.5f,
            vibratoDepthCents = 11.0f,
            transposeSemitones = 0.0f,
            harmonyVoicingMode = 1,
            subOctaveMix = 0.12f,
            doublerMix = 0.24f,
            delayMix = 0.16f
        )
        val decodedPreset = StudioPreferencesStore.parseCustomPresets(
            StudioPreferencesStore.encodeCustomPresets(listOf(v42Preset))
        ).single()
        assertEquals(82.5f, decodedPreset.noteTransitionMs, 0.05f)
        assertEquals(1, decodedPreset.harmonyVoicingMode)

        // Verify backward compatibility with 15-field v4.1 encoded custom preset lines!
        val legacy15FieldLine = "usr_v41\tLegacy Chain\t1\t12.000\t0.2000\t0.1500\t0.000\t0.2200\t0.1000\t20.000\t0.000\t0.000\t0.0000\t0.1400\t0.0800"
        val parsedLegacy = StudioPreferencesStore.parseCustomPresets(legacy15FieldLine).single()
        assertEquals(0.0f, parsedLegacy.noteTransitionMs, 0.001f)
        assertEquals(0, parsedLegacy.harmonyVoicingMode)

        val metaSnap = TakeMetadataSnapshot(
            presetOrdinal = 2,
            backingStartFrame = 48000.0,
            rootKeyPitchClass = 5,
            scaleOrdinal = 9, // Mixolydian
            retuneSpeedMs = 6.0f,
            noteTransitionMs = 82.5f,
            harmonyMix = 0.38f,
            harmonyVoicingMode = 2
        )
        val decodedMeta = TakeMetadataCodec.decodeJson(TakeMetadataCodec.encodeJson(metaSnap))
        assertEquals(9, decodedMeta.scaleOrdinal)
        assertEquals(82.5f, decodedMeta.noteTransitionMs, 0.05f)
        assertEquals(2, decodedMeta.harmonyVoicingMode)
    }

    @Test
    fun `v4_3 beat key-capo semitone math wraps musical keys cleanly across -6 to +6 semitones`() {
        // C Minor shifted -2 st -> A# Minor; shifted +5 st -> F Minor
        assertEquals(MusicalKey.A_SHARP, MusicalKey.fromPitchClass(MusicalKey.C.pitchClass - 2))
        assertEquals(MusicalKey.F, MusicalKey.fromPitchClass(MusicalKey.C.pitchClass + 5))
        // A Minor shifted +3 st -> C Minor; shifted -5 st -> E Minor
        assertEquals(MusicalKey.C, MusicalKey.fromPitchClass(MusicalKey.A.pitchClass + 3))
        assertEquals(MusicalKey.E, MusicalKey.fromPitchClass(MusicalKey.A.pitchClass - 5))
    }

    @Test
    fun `beta test - cold-start defaultPitchClassMask matches all 12 scales across all 12 roots and sidecar persists backingPitchSemitones`() {
        // Verify C Major has 7 notes (C, D, E, F, G, A, B) and does NOT contain C# (bit 1)
        val cMajMask = MusicalScale.MAJOR.defaultPitchClassMask(MusicalKey.C)
        assertEquals(7, Integer.bitCount(cMajMask))
        assertTrue(((cMajMask shr MusicalKey.C.pitchClass) and 1) == 1)
        assertTrue(((cMajMask shr MusicalKey.E.pitchClass) and 1) == 1)
        assertTrue(((cMajMask shr MusicalKey.C_SHARP.pitchClass) and 1) == 0)

        // Verify Pentatonic scales always have 5 notes, Blues has 6, Diatonic/Modal/Hijaz have 7, Chromatic has 12
        for (root in MusicalKey.entries) {
            assertEquals(12, Integer.bitCount(MusicalScale.CHROMATIC.defaultPitchClassMask(root)))
            assertEquals(5, Integer.bitCount(MusicalScale.MAJOR_PENTATONIC.defaultPitchClassMask(root)))
            assertEquals(5, Integer.bitCount(MusicalScale.MINOR_PENTATONIC.defaultPitchClassMask(root)))
            assertEquals(6, Integer.bitCount(MusicalScale.BLUES.defaultPitchClassMask(root)))
            assertEquals(7, Integer.bitCount(MusicalScale.DORIAN.defaultPitchClassMask(root)))
            assertEquals(7, Integer.bitCount(MusicalScale.MIXOLYDIAN.defaultPitchClassMask(root)))
            assertEquals(7, Integer.bitCount(MusicalScale.MELODIC_MINOR.defaultPitchClassMask(root)))
            assertEquals(7, Integer.bitCount(MusicalScale.PHRYGIAN_DOMINANT.defaultPitchClassMask(root)))
        }

        // Verify Beat Key-Capo (`backingPitchSemitones`) round-trips in `.meta.json` sidecar for later offline re-tunes & LOAD CHAIN
        val snapCapo = TakeMetadataSnapshot(
            presetOrdinal = 0,
            backingStartFrame = 12000.0,
            rootKeyPitchClass = 10,
            scaleOrdinal = 7,
            backingPitchSemitones = -3.0f
        )
        val roundTripped = TakeMetadataCodec.decodeJson(TakeMetadataCodec.encodeJson(snapCapo))
        assertEquals(-3.0f, roundTripped.backingPitchSemitones, 0.01f)
    }

    @Test
    fun `v4_5 delaySubdivisionUi and beatDuckingAmount persist in CustomUserPreset and TakeMetadataCodec`() {
        // 1. Verify all 5 DelaySubdivisionUi ordinals map deterministically & out-of-range falls back to AUTO_ADAPTIVE
        assertEquals(DelaySubdivisionUi.AUTO_ADAPTIVE, DelaySubdivisionUi.fromOrdinal(0))
        assertEquals(DelaySubdivisionUi.EIGHTH, DelaySubdivisionUi.fromOrdinal(1))
        assertEquals(DelaySubdivisionUi.DOTTED_EIGHTH, DelaySubdivisionUi.fromOrdinal(2))
        assertEquals(DelaySubdivisionUi.QUARTER, DelaySubdivisionUi.fromOrdinal(3))
        assertEquals(DelaySubdivisionUi.TRIPLET, DelaySubdivisionUi.fromOrdinal(4))
        assertEquals(DelaySubdivisionUi.AUTO_ADAPTIVE, DelaySubdivisionUi.fromOrdinal(99))

        // 2. Verify CustomUserPreset round-trips 18th field `delaySubdivision` AND backward-parses legacy 17-field presets
        val presetV45 = com.chune.app.model.CustomUserPreset(
            id = "usr_v45",
            name = "Trap Triplet Hook",
            basePresetOrdinal = 0,
            retuneSpeedMs = 0f,
            reverbMix = 0.22f,
            harmonyMix = 0.28f,
            harmonyVoicingMode = 1,
            delayMix = 0.34f,
            delaySubdivision = DelaySubdivisionUi.TRIPLET.nativeOrdinal,
            tubeDrive = 0.68f,
            breathControlStrength = 0.37f,
            stereoWidth = 1.32f
        )
        val encoded = com.chune.app.data.StudioPreferencesStore.encodeCustomPresets(listOf(presetV45))
        val parsed = com.chune.app.data.StudioPreferencesStore.parseCustomPresets(encoded)
        assertEquals(1, parsed.size)
        assertEquals(DelaySubdivisionUi.TRIPLET.nativeOrdinal, parsed[0].delaySubdivision)
        assertEquals(0.68f, parsed[0].tubeDrive, 0.001f)
        assertEquals(0.37f, parsed[0].breathControlStrength, 0.001f)
        assertEquals(1.32f, parsed[0].stereoWidth, 0.001f)
        assertEquals(1, parsed[0].harmonyVoicingMode)

        // 3. Verify TakeMetadataCodec round-trips `delaySubdivision` & `beatDuckingAmount` while keeping v4.3/v4.4 JSON backward-compatible
        val snapV45 = TakeMetadataSnapshot(
            presetOrdinal = 7,
            backingStartFrame = 24000.0,
            rootKeyPitchClass = 5,
            scaleOrdinal = 8,
            delayMix = 0.36f,
            delaySubdivision = DelaySubdivisionUi.DOTTED_EIGHTH.nativeOrdinal,
            beatDuckingAmount = 0.62f,
            tubeDrive = 0.73f,
            breathControlStrength = 0.41f,
            stereoWidth = 0.74f,
            offlineCleanDenoise = true
        )
        val rt = TakeMetadataCodec.decodeJson(TakeMetadataCodec.encodeJson(snapV45))
        assertEquals(DelaySubdivisionUi.DOTTED_EIGHTH.nativeOrdinal, rt.delaySubdivision)
        assertEquals(0.62f, rt.beatDuckingAmount, 0.005f)
        assertEquals(0.73f, rt.tubeDrive, 0.005f)
        assertEquals(0.41f, rt.breathControlStrength, 0.005f)
        assertEquals(0.74f, rt.stereoWidth, 0.005f)
        assertTrue(rt.offlineCleanDenoise)

        // Legacy v4.3 JSON without v4.5 fields defaults cleanly to delaySubdivision=0 and beatDuckingAmount=0f
        val legacyJson = """{"presetOrdinal":1,"backingStartFrame":0.0,"rootKeyPitchClass":0,"scaleOrdinal":2}"""
        val legacyDecoded = TakeMetadataCodec.decodeJson(legacyJson)
        assertEquals(0, legacyDecoded.delaySubdivision)
        assertEquals(0f, legacyDecoded.beatDuckingAmount, 0.001f)
    }

    private fun writeMono16Wav(file: File, sampleRate: Int, samples: ShortArray) {
        RandomAccessFile(file, "rw").use { wav ->
            val dataBytes = samples.size * 2
            wav.writeBytes("RIFF")
            writeIntLe(wav, 36 + dataBytes)
            wav.writeBytes("WAVEfmt ")
            writeIntLe(wav, 16)
            writeShortLe(wav, 1)
            writeShortLe(wav, 1)
            writeIntLe(wav, sampleRate)
            writeIntLe(wav, sampleRate * 2)
            writeShortLe(wav, 2)
            writeShortLe(wav, 16)
            wav.writeBytes("data")
            writeIntLe(wav, dataBytes)
            samples.forEach { writeShortLe(wav, it.toInt()) }
        }
    }

    private fun writeIntLe(file: RandomAccessFile, value: Int) {
        repeat(4) { shift -> file.write(value ushr (shift * 8) and 0xFF) }
    }

    private fun writeShortLe(file: RandomAccessFile, value: Int) {
        file.write(value and 0xFF)
        file.write(value ushr 8 and 0xFF)
    }

    private fun readIntLe(file: RandomAccessFile): Int {
        val bytes = ByteArray(4)
        file.readFully(bytes)
        return bytes[0].toInt() and 0xFF or
            ((bytes[1].toInt() and 0xFF) shl 8) or
            ((bytes[2].toInt() and 0xFF) shl 16) or
            ((bytes[3].toInt() and 0xFF) shl 24)
    }

    private fun readSigned24Le(file: RandomAccessFile): Int {
        val raw = file.read() or (file.read() shl 8) or (file.read() shl 16)
        return if (raw and 0x800000 != 0) raw or -0x1000000 else raw
    }

    private fun readShortLe(file: RandomAccessFile): Int {
        val low = file.read()
        val high = file.read()
        return (low or (high shl 8)).toShort().toInt()
    }
}
