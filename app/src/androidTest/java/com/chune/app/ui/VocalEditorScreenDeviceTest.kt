package com.chune.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.chune.app.model.EditorClip
import com.chune.app.model.EditorHistory
import com.chune.app.model.InstrumentalTrackInfo
import com.chune.app.model.StudioViewMode
import com.chune.app.model.VocalEditorProject
import com.chune.app.ui.theme.ChuneTheme
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Instrumented Compose checks run on an Android runtime; they do not assert audio hardware behavior. */
class VocalEditorScreenDeviceTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var vocalWav: File

    @Before
    fun createVocalFixture() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        vocalWav = File(context.cacheDir, "editor-device-test-vocal.wav")
        writeSilentMonoPcm16Wav(vocalWav)
    }

    @After
    fun removeVocalFixture() {
        vocalWav.delete()
    }

    @Test
    fun exportIsEnabledWithInstrumentalAndExplainsFxScope() {
        var exportRequests = 0
        setEditor(instrumentalPath = "/not-decoded-by-this-ui-test/beat.wav") {
            exportRequests++
        }

        val exportButton = composeRule.onNodeWithText("EXPORT CLIP MIX • 24-BIT WAV")
        assertEquals(false, exportButton.fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))
        exportButton.performClick()
        assertEquals(
            1,
            composeRule.onAllNodesWithText(
                "Exports the edited vocal with the aligned instrumental. Current studio FX are preview-only and are not printed."
            ).fetchSemanticsNodes().size
        )
        assertEquals(1, exportRequests)
    }

    @Test
    fun exportIsDisabledWhenProjectHasNoInstrumentalSource() {
        setEditor(instrumentalPath = null)

        assertEquals(
            true,
            composeRule.onNodeWithText("EXPORT CLIP MIX • 24-BIT WAV")
                .fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)
        )
    }

    @Test
    fun exportIsDisabledAndShowsProgressLabelWhileRendering() {
        setEditor(instrumentalPath = "/not-decoded-by-this-ui-test/beat.wav", exporting = true)

        assertEquals(
            true,
            composeRule.onNodeWithText("RENDERING 24-BIT MIX…")
                .fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)
        )
    }

    private fun setEditor(
        instrumentalPath: String?,
        exporting: Boolean = false,
        onExport: () -> Unit = {}
    ) {
        val vocalClip = EditorClip(sourceStartFrame = 0, sourceEndFrame = 1,
            timelineStartFrame = 0, sourceSampleRateHz = 8_000)
        val project = VocalEditorProject(
            title = "Instrumentation Test Project",
            sampleRateHz = 8_000,
            vocalSourcePath = vocalWav.absolutePath,
            instrumentalSourcePath = instrumentalPath,
            vocalClips = listOf(vocalClip)
        )
        val history = EditorHistory(project)
        val instrumentalInfo = instrumentalPath?.let {
            InstrumentalTrackInfo("Test Backing", 1f, emptyList(), null, null, sourcePath = it,
                sampleRateHz = 8_000)
        }

        composeRule.setContent {
            ChuneTheme {
                VocalEditorScreen(
                    history = history,
                    viewMode = StudioViewMode.NORMAL,
                    instrumentalInfo = instrumentalInfo,
                    previewLoading = false,
                    previewPlaying = false,
                    previewPositionFrames = 0L,
                    exportLoading = exporting,
                    onExportMixdown = onExport,
                    onTogglePreview = {},
                    onSeekPreview = {},
                    tuneIntensity = 0.4f,
                    spaceIntensity = 0.3f,
                    denoiseIntensity = 0.2f,
                    vocalLevel = 1f,
                    onTuneChange = {},
                    onSpaceChange = {},
                    onDenoiseChange = {},
                    onVocalLevelChange = {},
                    onProjectChange = {},
                    onUndo = {},
                    onRedo = {},
                    onClose = {},
                    onLoadInstrumental = {}
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun writeSilentMonoPcm16Wav(file: File) {
        val bytes = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray(Charsets.US_ASCII))
            writeIntLe(38) // 36-byte header remainder plus two bytes of PCM data
            write("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            writeIntLe(16)
            writeShortLe(1) // PCM
            writeShortLe(1) // mono
            writeIntLe(8_000)
            writeIntLe(16_000)
            writeShortLe(2)
            writeShortLe(16)
            write("data".toByteArray(Charsets.US_ASCII))
            writeIntLe(2)
            writeShortLe(0)
        }.toByteArray()
        file.writeBytes(bytes)
    }

    private fun ByteArrayOutputStream.writeIntLe(value: Int) {
        repeat(4) { shift -> write((value ushr (shift * 8)) and 0xFF) }
    }

    private fun ByteArrayOutputStream.writeShortLe(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
    }
}
