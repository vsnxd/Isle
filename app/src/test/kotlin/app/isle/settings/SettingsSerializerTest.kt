package app.isle.settings

import androidx.datastore.core.CorruptionException
import app.isle.core.ActivityTier
import app.isle.design.MotionPreset
import app.isle.gestures.Gesture
import app.isle.gestures.IslandAction
import app.isle.overlay.content.AccentMode
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class SettingsSerializerTest {

    private suspend fun read(json: String) = SettingsSerializer.readFrom(json.byteInputStream())

    private suspend fun write(settings: IsleSettings) =
        ByteArrayOutputStream().also { SettingsSerializer.writeTo(settings, it) }.toString()

    @Test
    fun `everything survives being stored`() = runTest {
        val settings = IsleSettings(
            enabled = false,
            onboarded = true,
            accessibilityConsent = true,
            placements = mapOf("1080x2400@420" to Placement(x = 2.5f, y = -1f, size = 3f)),
            look = Look(AccentMode.WHITE, keyline = false, Outline(enabled = true, color = -0x5a52, thickness = 3.5f, speed = 0.5f, style = OutlineStyle.COMET)),
            motion = Motion(MotionPreset.EXTRA_BOUNCY, reduce = true, haptics = false),
            scroll = Scroll(enabled = false, stripHeight = 40),
            activities = Activities(ActivityTier.entries.reversed(), split = false, stacked = true, sources = setOf(Source.CALLS), alerts = emptySet(), replacePopups = true),
            visibility = Visibility(hideInFullscreen = false, hideInGames = false, hideOnLockScreen = false, hideInLandscape = true),
        ).withRule("com.example", AppRule(muted = true)).let {
            it.copy(gestures = it.gestures.with(Gesture.DOUBLE_TAP, isActive = false, IslandAction.SCREENSHOT))
        }
        assertEquals(settings, read(write(settings)))
    }

    @Test
    fun `settings from other versions still load`() = runTest {
        assertEquals(IsleSettings(), read("{}"))
        val old = read("""{"placements":{"a":{"x":1.0,"width":4.0,"height":3.0}}}""")
        assertEquals(Placement(x = 1f, size = 3f), old.placements["a"], "from when the empty island was a pill")
        assertEquals(IsleSettings(onboarded = true), read("""{"onboarded":true,"somethingNew":[1,2,3]}"""))
        assertEquals(MotionPreset.EXPRESSIVE, read("""{"motion":{"preset":"WOBBLY"}}""").motion.preset)
    }

    @Test
    fun `a damaged file is reported, so that it can be replaced`() = runTest {
        assertFailsWith<CorruptionException> { read("""{"enabled":tr""") }
        assertFailsWith<CorruptionException> { read("") }
    }

    @Test
    fun `consent and introduction start out as no`() {
        assertFalse(IsleSettings().onboarded)
        assertFalse(IsleSettings().accessibilityConsent)
    }

    @Test
    fun `a rule that changes nothing is forgotten`() {
        val ruled = IsleSettings().withRule("com.example", AppRule(noScroll = true))
        assertEquals(setOf("com.example"), ruled.appRules.keys)
        assertEquals(emptyMap(), ruled.withRule("com.example", AppRule()).appRules)
        assertEquals(AppRule.None, ruled.ruleFor("com.other"))
        assertEquals(AppRule.None, ruled.ruleFor(null))
    }
}
