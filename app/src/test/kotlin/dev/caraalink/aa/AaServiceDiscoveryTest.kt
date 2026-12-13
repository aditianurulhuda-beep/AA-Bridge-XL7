package dev.caraalink.aa

import dev.caraalink.aa.AaServiceDiscovery.AaResolution
import dev.caraalink.aa.AaServiceDiscovery.CarSize
import dev.caraalink.aa.AaServiceDiscovery.PhoneMetrics
import dev.caraalink.aa.AaServiceDiscovery.SettingsSnapshot
import dev.caraalink.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Headless coverage for the margin-autodetect geometry (claude/roadmap.md's
 * open per-side-vs-total question): this only tests the aspect-ratio math,
 * not which semantics AA actually gives `width_margin`/`height_margin` on
 * the wire -- that part still needs a live car (see AppSettings.aaAutoCrop).
 */
class AaServiceDiscoveryTest {

    @Test
    fun `this car (1920x720, 2point67-to-1) crops height off a 1920x1080 resolution`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(
            AaResolution.R1920X1080,
            carWidth = 1920,
            carHeight = 720,
        )

        assertEquals(0, widthMargin)
        // desiredHeight = 1920 / (1920/720) = 720 -> margin = 1080 - 720 = 360
        assertEquals(360, heightMargin)
    }

    @Test
    fun `a resolution wider than the car crops width instead`() {
        // Contrived: a car taller for its width than any real AA resolution (aspect 1.0),
        // so a 16:9 resolution is the one that's "too wide" and needs a width crop.
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(
            AaResolution.R1280X720,
            carWidth = 720,
            carHeight = 720,
        )

        assertEquals(0, heightMargin)
        // desiredWidth = 720 * (720/720) = 720 -> margin = 1280 - 720 = 560
        assertEquals(560, widthMargin)
    }

    @Test
    fun `an exact aspect match needs no crop`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(
            AaResolution.R1280X720,
            carWidth = 1280,
            carHeight = 720,
        )

        assertEquals(0, widthMargin)
        assertEquals(0, heightMargin)
    }

    @Test
    fun `phone-plays-audio mode declares only a 16 kHz mono system sink, so AA keeps music on the phone`() {
        val response = AaProtobuf.parse(AaServiceDiscovery.build(AaServiceDiscovery.Config(phoneMediaAudio = true)))
        val audioService = response.filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes!!) }
            .first { svc ->
                svc.first { it.number == 1 }.varint ==
                    AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO.toLong()
            }
        val sink = AaProtobuf.parse(audioService.first { it.number == 3 }.bytes!!)
        val audioConfig = AaProtobuf.parse(sink.first { it.number == 3 }.bytes!!)

        assertEquals(AaServiceDiscovery.AUDIO_STREAM_SYSTEM.toLong(), sink.first { it.number == 2 }.varint)
        assertEquals(
            16_000L to 1L,
            audioConfig.first { it.number == 1 }.varint to audioConfig.first { it.number == 3 }.varint,
        )
    }

    private val unknownCar = CarSize(0, 0, null)
    private val phone = PhoneMetrics(1080, 2400, 420)

    @Test
    fun `defaults give the native landscape 800x480 at 30fps with auto dpi`() {
        val config = AaServiceDiscovery.resolveConfig(SettingsSnapshot(), unknownCar, phone)

        assertEquals(AaResolution.R800X480, config.resolution)
        assertEquals(AaServiceDiscovery.FPS_30, config.frameRate)
        // autoDpi: min(800,480)/720*213 = 142
        assertEquals(142, config.density)
        assertEquals(800 to 480, config.touchWidth to config.touchHeight)
        assertEquals(0 to 0, config.widthMargin to config.heightMargin)
    }

    @Test
    fun `downscale720p picks 720p in the car orientation`() {
        val landscape = AaServiceDiscovery.resolveConfig(
            SettingsSnapshot(downscale720p = true), unknownCar, phone,
        )
        assertEquals(AaResolution.R1280X720, landscape.resolution)

        val portrait = AaServiceDiscovery.resolveConfig(
            SettingsSnapshot(downscale720p = true, carOrientation = AppSettings.CarOrientation.PORTRAIT),
            unknownCar, phone,
        )
        assertEquals(AaResolution.R720X1280, portrait.resolution)
    }

    @Test
    fun `custom resolution picks the closest AA value in its own orientation`() {
        val config = AaServiceDiscovery.resolveConfig(
            SettingsSnapshot(
                resolutionMode = AppSettings.ResolutionMode.CUSTOM,
                customResolution = 1920 to 720,
            ),
            unknownCar, phone,
        )

        // Pixel counts: 1280x720 (921600) is closer to 1920x720 than 1920x1080.
        assertEquals(AaResolution.R1280X720, config.resolution)
    }

    @Test
    fun `auto orientation follows the car size the session reported`() {
        val config = AaServiceDiscovery.resolveConfig(
            SettingsSnapshot(), CarSize(720, 1280, isPortrait = true), phone,
        )

        assertEquals(AaResolution.R720X1280, config.resolution)
    }

    @Test
    fun `frame rate setting at or over 60 picks the 60fps type`() {
        assertEquals(
            AaServiceDiscovery.FPS_60,
            AaServiceDiscovery.resolveConfig(SettingsSnapshot(frameRateSetting = 60), unknownCar, phone).frameRate,
        )
        assertEquals(
            AaServiceDiscovery.FPS_30,
            AaServiceDiscovery.resolveConfig(SettingsSnapshot(frameRateSetting = 59), unknownCar, phone).frameRate,
        )
    }

    @Test
    fun `preview matches the phone shape and density, but honours a manual dpi`() {
        val preview = AaServiceDiscovery.resolveConfig(SettingsSnapshot(), unknownCar, phone, preview = true)
        assertEquals(AaResolution.R1080X1920, preview.resolution)
        assertEquals(420, preview.density)

        val manual = AaServiceDiscovery.resolveConfig(
            SettingsSnapshot(dpiAuto = false, manualDpi = 199), unknownCar, phone, preview = true,
        )
        assertEquals(199, manual.density)
    }

    @Test
    fun `auto-crop margin follows the car panel in FIT and is suppressed in FILL`() {
        val snapshot = SettingsSnapshot(
            resolutionMode = AppSettings.ResolutionMode.CUSTOM,
            customResolution = 1920 to 1080,
        )
        val car = CarSize(1920, 720, isPortrait = false)

        val fit = AaServiceDiscovery.resolveConfig(snapshot, car, phone)
        assertEquals(AaResolution.R1920X1080, fit.resolution)
        assertEquals(0 to 360, fit.widthMargin to fit.heightMargin)
        assertEquals(1920 to 720, fit.touchWidth to fit.touchHeight)

        val fill = AaServiceDiscovery.resolveConfig(
            snapshot.copy(fillMode = AppSettings.AaFillMode.FILL), car, phone,
        )
        assertEquals(0 to 0, fill.widthMargin to fill.heightMargin)
    }

    @Test
    fun `phone media audio passes through to the config`() {
        val config = AaServiceDiscovery.resolveConfig(
            SettingsSnapshot(phoneMediaAudio = true), unknownCar, phone,
        )
        assertEquals(true, config.phoneMediaAudio)
    }

    @Test
    fun `unknown car dimensions (no car connected yet) means no crop`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(
            AaResolution.R1920X1080,
            carWidth = 0,
            carHeight = 0,
        )

        assertEquals(0, widthMargin)
        assertEquals(0, heightMargin)
    }
}
