package org.lifedroid.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive

class ConfigCodecTest {

    @Test
    fun `round trips the default configuration`() {
        val text = ConfigCodec.encode(LifeDroidConfig())
        val result = assertIs<ConfigCodec.DecodeResult.Success>(ConfigCodec.decode(text))
        assertEquals(LifeDroidConfig(), result.config)
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun `partial documents are filled with defaults`() {
        val result = ConfigCodec.decode("""{"collectors":{"location":{"intervalSeconds":60}}}""")
        val config = assertIs<ConfigCodec.DecodeResult.Success>(result).config
        assertEquals(60, config.collectors.location.intervalSeconds)
        assertEquals(LifeDroidConfig().collectors.battery, config.collectors.battery)
    }

    @Test
    fun `existing configurations without a motion toggle use one interval`() {
        val result = ConfigCodec.decode("""{"collectors":{"location":{"intervalSeconds":50,"stationaryIntervalSeconds":360}}}""")
        val config = assertIs<ConfigCodec.DecodeResult.Success>(result).config
        val location = config.collectors.location
        assertEquals(false, location.motionBasedIntervals)
        assertEquals(50, location.intervalForMotion(moving = true))
        assertEquals(50, location.intervalForMotion(moving = false))
    }

    @Test
    fun `explicit motion opt in survives config export and import`() {
        val original = LifeDroidConfig(collectors = CollectorsConfig(location = LocationConfig(
            motionBasedIntervals = true, intervalSeconds = 50, stationaryIntervalSeconds = 360,
        )))
        val decoded = assertIs<ConfigCodec.DecodeResult.Success>(ConfigCodec.decode(ConfigCodec.encode(original))).config
        assertEquals(original, decoded)
        assertEquals(50, decoded.collectors.location.intervalForMotion(moving = true))
        assertEquals(360, decoded.collectors.location.intervalForMotion(moving = false))
    }

    @Test
    fun `unknown keys produce warnings, not errors`() {
        val result = ConfigCodec.decode("""{"collectors":{"location":{"foo":1}},"bar":true}""")
        val success = assertIs<ConfigCodec.DecodeResult.Success>(result)
        assertEquals(setOf("Unknown setting ignored: collectors.location.foo", "Unknown setting ignored: bar"), success.warnings.toSet())
    }

    @Test
    fun `rejects invalid json`() {
        assertIs<ConfigCodec.DecodeResult.Failure>(ConfigCodec.decode("{not json"))
        assertIs<ConfigCodec.DecodeResult.Failure>(ConfigCodec.decode("[]"))
    }

    @Test
    fun `rejects newer schema versions`() {
        val failure = assertIs<ConfigCodec.DecodeResult.Failure>(ConfigCodec.decode("""{"schemaVersion":99}"""))
        assertTrue(failure.errors.single().contains("newer"))
    }

    @Test
    fun `rejects wrong types and unknown enum values`() {
        assertIs<ConfigCodec.DecodeResult.Failure>(ConfigCodec.decode("""{"collectors":{"location":{"intervalSeconds":"soon"}}}"""))
        assertIs<ConfigCodec.DecodeResult.Failure>(ConfigCodec.decode("""{"collectors":{"location":{"accuracy":"perfect"}}}"""))
    }

    @Test
    fun `rejects out of range values`() {
        val failure = assertIs<ConfigCodec.DecodeResult.Failure>(
            ConfigCodec.decode("""{"collectors":{"location":{"intervalSeconds":1,"coordinateDecimals":12}},"upload":{"intervalMinutes":5}}"""),
        )
        assertEquals(3, failure.errors.size, failure.errors.toString())
    }

    @Test
    fun `validates paths, zones and package names`() {
        val failure = assertIs<ConfigCodec.DecodeResult.Failure>(
            ConfigCodec.decode(
                """{"deviceName":"my phone","upload":{"rootFolder":"../x"},"storage":{"timeZone":"Mars/Base"},""" +
                    """"collectors":{"appUsage":{"excludedPackages":["not a package"]}}}""",
            ),
        )
        assertEquals(4, failure.errors.size, failure.errors.toString())
    }

    @Test
    fun `migrates google drive configurations from schema 1 to no destination`() {
        val result = ConfigCodec.decode("""{"schemaVersion":1,"upload":{"provider":"google_drive","rootFolder":"Life"}}""")
        val config = assertIs<ConfigCodec.DecodeResult.Success>(result).config
        assertEquals(UploadProvider.NONE, config.upload.provider)
        assertEquals("Life", config.upload.rootFolder)
        assertEquals(LifeDroidConfig.CURRENT_SCHEMA_VERSION, config.schemaVersion)
    }

    @Test
    fun `schema 1 dropbox configurations are unchanged`() {
        val result = ConfigCodec.decode("""{"schemaVersion":1,"upload":{"provider":"dropbox"}}""")
        assertEquals(UploadProvider.DROPBOX, assertIs<ConfigCodec.DecodeResult.Success>(result).config.upload.provider)
    }

    @Test
    fun `accepts explicit time zones`() {
        assertIs<ConfigCodec.DecodeResult.Success>(ConfigCodec.decode("""{"storage":{"timeZone":"Asia/Tokyo"}}"""))
    }

    @Test
    fun `get and set by dotted path`() {
        val tree = ConfigCodec.toJsonObject(LifeDroidConfig())
        val updated = ConfigCodec.set(tree, "collectors.battery.intervalSeconds", JsonPrimitive(42))
        assertEquals(JsonPrimitive(42), ConfigCodec.get(updated, "collectors.battery.intervalSeconds"))
        assertEquals(JsonPrimitive(900), ConfigCodec.get(tree, "collectors.battery.intervalSeconds"))
    }

    @Test
    fun `sanitizes path segments`() {
        assertEquals("Pixel-9-Pro", ConfigValidator.sanitizePathSegment(" Pixel 9 Pro "))
        assertEquals("abc", ConfigValidator.sanitizePathSegment("a/b\\c"))
    }
}

class SettingsTest {

    @Test
    fun `every setting path exists in the configuration`() {
        val tree = ConfigCodec.toJsonObject(LifeDroidConfig())
        for (spec in Settings.all) assertNotNull(ConfigCodec.get(tree, spec.path), spec.path)
    }

    @Test
    fun `every configuration leaf except schemaVersion has a setting`() {
        fun leaves(prefix: String, obj: kotlinx.serialization.json.JsonObject): List<String> = obj.flatMap { (k, v) ->
            val path = if (prefix.isEmpty()) k else "$prefix.$k"
            if (v is kotlinx.serialization.json.JsonObject) leaves(path, v) else listOf(path)
        }
        val missing = leaves("", ConfigCodec.toJsonObject(LifeDroidConfig())) - "schemaVersion" - Settings.byPath.keys
        assertTrue(missing.isEmpty(), "Settings without spec: $missing")
    }

    @Test
    fun `default values are within declared bounds`() {
        assertTrue(ConfigValidator.validate(LifeDroidConfig()).isEmpty())
    }
}

class PresetsTest {

    @Test
    fun `every preset produces a valid configuration`() {
        for ((section, presets) in Presets.bySection) {
            for (preset in presets) {
                val config = Presets.apply(LifeDroidConfig(), section, preset.id)
                assertEquals(emptyList(), ConfigValidator.validate(config), "$section/${preset.id}")
                assertEquals(preset.id, Presets.matching(config, section), "$section/${preset.id} should match itself")
            }
        }
    }

    @Test
    fun `only power saving presets enable motion intervals and switching resets the toggle`() {
        val section = "collectors.location"
        val optedIn = Presets.apply(LifeDroidConfig(), section, "coarse")
        for (preset in Presets.bySection.getValue(section)) {
            val location = Presets.apply(optedIn, section, preset.id).collectors.location
            assertEquals(preset.id in setOf("coarse", "low_power"), location.motionBasedIntervals, preset.id)
        }
        assertEquals(false, LifeDroidConfig().collectors.location.motionBasedIntervals)
    }

    @Test
    fun `preset keys exist in their section`() {
        val tree = ConfigCodec.toJsonObject(LifeDroidConfig())
        for ((section, presets) in Presets.bySection) {
            for (preset in presets) {
                for (key in preset.values.keys) assertNotNull(ConfigCodec.get(tree, "$section.$key"), "$section/${preset.id}: $key")
            }
        }
    }

    @Test
    fun `profiles reference existing presets and cover every section`() {
        for (profile in Presets.profiles) {
            assertEquals(Presets.bySection.keys, profile.presets.keys, profile.id)
            for ((section, id) in profile.presets) assertNotNull(Presets.find(section, id), "${profile.id}: $section/$id")
        }
    }

    @Test
    fun `the default configuration is the balanced profile`() {
        assertEquals(LifeDroidConfig(), Presets.applyProfile(LifeDroidConfig(), "balanced"))
    }

    @Test
    fun `profiles keep unrelated settings`() {
        val base = LifeDroidConfig(deviceName = "phone", upload = UploadConfig(provider = UploadProvider.DROPBOX))
        val applied = Presets.applyProfile(base, "minimal")
        assertEquals("phone", applied.deviceName)
        assertEquals(UploadProvider.DROPBOX, applied.upload.provider)
    }
}
