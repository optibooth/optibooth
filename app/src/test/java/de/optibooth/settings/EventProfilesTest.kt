package de.optibooth.settings

import kotlinx.serialization.encodeToString
import java.io.File
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EventProfilesTest {

    @Test
    fun aProfileIsNotModifiedByApplyingIt() {
        // The camera look was used before: applyTo writes its standard instead of null.
        val used = OptiboothSettings(cameraLook = CameraLook.FILM, skinSmoothing = SkinSmoothing.HIGH)
        val state = EventProfilesState()
        val party = state.active!!
        val applied = EventSettings.of(party.settings.applyTo(used))
        assertFalse("applying a profile must not mark it as modified", state.isModified(party, applied))
        assertTrue(state.isModified(party, applied.copy(cameraLook = CameraLook.FILM)))
    }

    @Test
    fun oneDamagedProfileDoesNotTakeTheOthersWithIt() {
        val good = EventProfile(id = "good", name = "Anna", settings = EventSettings(frameText = "Anna turns 30"))
        val state = EventProfilesState(custom = listOf(good, good.copy(id = "bad", name = "BROKEN")), activeId = "good")
        val raw = SettingsStore.json.encodeToString(state)
        assertEquals(LoadedProfiles(state), EventProfileStore.decode(raw))

        val damaged = EventProfileStore.decode(raw.replace("\"BROKEN\"", "{}"))
        assertTrue("the loss must be reported", damaged.incomplete)
        assertEquals(listOf(good), damaged.state.custom)
        assertEquals("good", damaged.state.activeId)
        assertTrue(EventProfileStore.decode("not json").incomplete)
    }

    @Test
    fun changesOfInactiveProfilesSurviveARestart() {
        val changed = EventSettings(frameText = "Anna turns 30")
        val state = EventProfilesState().switchTo(BuiltInProfiles.WEDDING_ID, changed)
        val restored = SettingsStore.json.decodeFromString<EventProfilesState>(SettingsStore.json.encodeToString(state))
        val party = restored.all.single { it.id == BuiltInProfiles.PARTY_ID }
        assertEquals(changed, restored.settingsOf(party, restored.active!!.settings))
    }

    @Test
    fun applyingAProfileOnlyTouchesEventFields() {
        val device = OptiboothSettings(
            cameraProviderId = "onboard_front",
            adminPinHash = "hash",
            guestWifiPassword = "secret123",
            kioskModeEnabled = true,
            photoQuality = PhotoQuality.FULL
        )
        val event = EventSettings(captureMode = CaptureMode.STRIP_3, frameText = "Silvester", photoLook = PhotoLook.VINTAGE_FILM)
        val applied = event.applyTo(device)
        assertEquals(CaptureMode.STRIP_3, applied.captureMode)
        assertEquals("Silvester", applied.frameText)
        assertEquals("onboard_front", applied.cameraProviderId)
        assertEquals("hash", applied.adminPinHash)
        assertEquals("secret123", applied.guestWifiPassword)
        assertTrue(applied.kioskModeEnabled)
        assertEquals(PhotoQuality.FULL, applied.photoQuality)
        assertEquals(event, EventSettings.of(applied))
    }

    @Test
    fun everySettingsFieldIsEitherEventOrDevice() {
        val all = OptiboothSettings.serializer().descriptor.elementNames.toSet()
        val event = EventSettings.serializer().descriptor.elementNames.toSet()
        val device = EventSettings.DEVICE_FIELDS
        val unclassified = all - event - device
        assertTrue(
            "OptiboothSettings fields $unclassified are neither in EventSettings nor in EventSettings.DEVICE_FIELDS. " +
                "Event look/timing → add to EventSettings (+ of/applyTo); anything device-, security- or " +
                "privacy-related (sharing, PINs, networks, guest access) → add to DEVICE_FIELDS.",
            unclassified.isEmpty()
        )
        val both = event intersect device
        assertTrue("fields $both are in EventSettings AND DEVICE_FIELDS; keep exactly one", both.isEmpty())
        val stale = (event + device) - all
        assertTrue("$stale are classified but no OptiboothSettings field (renamed?) – fix the lists", stale.isEmpty())
    }

    @Test
    fun ofAndApplyToCarryEveryEventField() {
        // Non-default value for every event field: a field missing in of()/applyTo() would come back as default.
        val event = EventSettings(
            captureMode = CaptureMode.STRIP_3, mosaicGrid = 2, selectedFrameId = "custom_a", collageFramePool = setOf("custom_b"),
            framesOnCollages = true, frameText = "X", collageShowFooter = false, photoLook = PhotoLook.SOFT_GLOW,
            smartCropEnabled = true, countdownSec = 7, reviewSec = 9, interShotSec = 4, soundEnabled = false,
            afBeforeShutter = false, outputFormat = OutputFormat.WEBP, maxFileSizePreset = MaxFileSizePreset.MB_2,
            attractModeEnabled = false, attractIdleSec = 99, attractShowPhotos = false, immersiveCollage = true,
            cameraLook = CameraLook.FILM, skinSmoothing = SkinSmoothing.LOW,
            collageStyle = CollageStyle.ANALOG, occasion = Occasion.WEDDING, collageColor = CollageColor.NIGHT, collageReviewSec = 30
        )
        val defaults = EventSettings()
        val sameAsDefault = EventSettings.serializer().descriptor.elementNames.filter { name ->
            val a = SettingsStore.json.encodeToJsonElement(EventSettings.serializer(), event).jsonObject[name]
            val b = SettingsStore.json.encodeToJsonElement(EventSettings.serializer(), defaults).jsonObject[name]
            a == b
        }
        assertTrue("extend this test: $sameAsDefault use default values", sameAsDefault.isEmpty())
        assertEquals(event, EventSettings.of(event.applyTo(OptiboothSettings())))
    }

    @Test
    fun profilesNeverSwitchOnGuestGalleryOrPhotoWall() {
        // Profile JSON written by older builds still carries both switches.
        val legacy = SettingsStore.json.decodeFromString<EventSettings>(
            """{"captureMode":"STRIP_3","guestGalleryEnabled":true,"photoWallEnabled":true}"""
        )
        assertEquals(CaptureMode.STRIP_3, legacy.captureMode)
        val applied = legacy.applyTo(OptiboothSettings(guestGalleryEnabled = false, photoWallEnabled = false))
        assertFalse(applied.guestGalleryEnabled)
        assertFalse(applied.photoWallEnabled)
        // ... and the tablet's own choice survives applying a profile.
        val kept = legacy.applyTo(OptiboothSettings(guestGalleryEnabled = true, photoWallEnabled = true))
        assertTrue(kept.guestGalleryEnabled)
        assertTrue(kept.photoWallEnabled)
    }

    @Test
    fun applyClampsOutOfRangeValuesFromForeignFiles() {
        val applied = EventSettings(countdownSec = 99, reviewSec = 0, attractIdleSec = 1).applyTo(OptiboothSettings())
        assertEquals(10, applied.countdownSec)
        assertEquals(2, applied.reviewSec)
        assertEquals(ATTRACT_IDLE_MIN_SEC, applied.attractIdleSec)
    }

    @Test
    fun theNeutralBuiltInIsActiveByDefaultAndMatchesTheDefaultSettings() {
        val state = EventProfilesState()
        assertEquals(BuiltInProfiles.PARTY_ID, state.all.first().id)
        assertEquals(BuiltInProfiles.PARTY_ID, state.active?.id)
        assertTrue(state.active!!.builtIn)
        assertEquals("a fresh install must not show its profile as modified", EventSettings.of(OptiboothSettings()), state.active!!.settings)
    }

    @Test
    fun builtInIdsArePersisted() {
        assertEquals(
            "Ids of built-in profiles are stored on the tablets: add new ones, never rename or remove one",
            listOf("builtin_party", "builtin_christmas", "builtin_new_year", "builtin_wedding", "builtin_birthday"),
            BuiltInProfiles.all().map { it.id }
        )
    }

    @Test
    fun builtInTextsFollowTheLanguage() {
        fun texts(locale: Locale) = BuiltInProfiles.all(LocalDate.of(2031, 5, 1), locale).map { it.name to it.settings.frameText }
        assertEquals(
            listOf(
                "Party" to "Our party 2031", "Christmas" to "Merry Christmas 2031", "New Year's Eve" to "Happy New Year 2031",
                "Wedding" to "Our wedding 2031", "Birthday" to "Happy Birthday"
            ), texts(Locale.US)
        )
        assertEquals(
            listOf(
                "Feier" to "Unsere Feier 2031", "Weihnachten" to "Frohe Weihnachten 2031", "Silvester" to "Frohes neues Jahr 2031",
                "Hochzeit" to "Unsere Hochzeit 2031", "Geburtstag" to "Alles Gute zum Geburtstag"
            ), texts(Locale.GERMANY)
        )
    }

    @Test
    fun newYearsEveNamesTheComingYear() {
        fun title(date: LocalDate) = BuiltInProfiles.all(date, Locale.US).single { it.id == BuiltInProfiles.NEW_YEAR_ID }.settings.frameText
        assertEquals("Happy New Year 2027", title(LocalDate.of(2026, 12, 31)))
        assertEquals("set up after midnight", "Happy New Year 2027", title(LocalDate.of(2027, 1, 1)))
    }

    @Test
    fun framesOfOlderVersionsAreReplacedByTheirSuccessors() {
        val old = EventSettings(selectedFrameId = "custom_bundled_leaves.png", collageFramePool = setOf("custom_bundled_santa.png", "custom_1.png"))
        val new = EventSettings(selectedFrameId = "design_hochzeit", collageFramePool = setOf("design_weihnacht", "custom_1.png"))
        assertEquals(new, old.withCurrentFrames())
        assertEquals("a profile file of an older version", new.copy(collageFramePool = setOf("design_weihnacht")), old.remapFrames(emptyMap()))
        val stored = SettingsStore.json.encodeToString(EventProfilesState(custom = listOf(EventProfile(name = "Party", settings = old))))
        assertEquals(new, EventProfileStore.decode(stored).state.custom.single().settings)
        val settings = OptiboothSettings(selectedFrameId = "custom_bundled_santa.png")
        assertEquals("design_weihnacht", SettingsCodec.decode(SettingsCodec.encode(settings)).settings.selectedFrameId)
    }

    @Test
    fun frameReferencesAndRemapping() {
        val s = EventSettings(selectedFrameId = "custom_a.png", collageFramePool = setOf("custom_a.png", "custom_b.svg", "random"))
        assertEquals(setOf("custom_a.png", "custom_b.svg"), s.referencedFrameIds())
        val remapped = s.remapFrames(mapOf("custom_a.png" to "custom_x.png"))
        assertEquals("custom_x.png", remapped.selectedFrameId)
        assertEquals(setOf("custom_x.png", "random"), remapped.collageFramePool)
        assertEquals("none", EventSettings(selectedFrameId = "custom_gone.png").remapFrames(emptyMap()).selectedFrameId)
    }

    @Test
    fun archiveRoundTripCarriesSettingsAndFrames() {
        val profile = EventProfile(name = "Anna's wedding", settings = EventSettings(selectedFrameId = "custom_a.png", frameText = "Just married"))
        val frame = ArchiveFrame("custom_a.png", "Gold", "png", byteArrayOf(1, 2, 3, 4))
        val out = ByteArrayOutputStream()
        EventProfileArchive.write(out, profile, listOf(frame))
        val parsed = EventProfileArchive.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals("Anna's wedding", parsed.name)
        assertEquals(profile.settings, parsed.settings)
        assertEquals(1, parsed.frames.size)
        assertEquals("custom_a.png", parsed.frames[0].id)
        assertEquals("Gold", parsed.frames[0].label)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), parsed.frames[0].bytes)
    }

    @Test
    fun archiveIgnoresUnexpectedEntriesAndRejectsMissingManifest() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("../../evil.sh")); zip.write("x".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("frames/../x.png")); zip.write("y".toByteArray()); zip.closeEntry()
        }
        val failed = runCatching { EventProfileArchive.read(ByteArrayInputStream(out.toByteArray())) }
        assertTrue(failed.isFailure)
        assertFalse(runCatching { EventProfileArchive.read(ByteArrayInputStream(byteArrayOf(1, 2, 3))) }.isSuccess)
    }

    @Test
    fun titlesOfTheAppFollowTheYearOthersStay() {
        val january = LocalDate.of(2027, 1, 1)
        fun renewed(title: String) = EventTexts.renewed(title, january)
        assertEquals("Unsere Feier 2027", renewed("Unsere Feier 2026"))
        assertEquals("the language of the first start stays", "Our party 2027", renewed("Our party 2026"))
        assertEquals("the New Year's party already named the new year", "Happy New Year 2027", renewed("Happy New Year 2027"))
        assertEquals("Happy New Year 2028", EventTexts.renewed("Happy New Year 2027", LocalDate.of(2027, 12, 1)))
        for (own in listOf("Anna turns 30", "Class of 2026", "Happy Birthday 2026", "Our party 2028", "Our party", "")) assertEquals(own, renewed(own))
    }

    @Test
    fun changesOfOtherEventsKeepUpWithTheYear() {
        val own = EventProfile(id = "own", name = "Reunion", settings = EventSettings(frameText = "Our party 2026"))
        val state = EventProfilesState(
            custom = listOf(own), activeId = null,
            edited = mapOf(BuiltInProfiles.PARTY_ID to EventSettings(frameText = "Our party 2020"), "own" to EventSettings(frameText = "Our party 2020"))
        ).withCurrentYear()
        assertEquals("Our party ${EventDate.today().year}", state.edited.getValue(BuiltInProfiles.PARTY_ID).frameText)
        assertEquals("a saved event belongs to the operator", "Our party 2020", state.edited.getValue("own").frameText)
    }

    @Test
    fun anArchiveThatCouldNotBeReadIsNotWritten() {
        val profile = EventProfile(id = "p", name = "Party", settings = EventSettings())
        val frames = List(41) { ArchiveFrame("custom_$it.png", "F$it", "png", byteArrayOf(1)) }
        assertTrue(runCatching { EventProfileArchive.write(ByteArrayOutputStream(), profile, frames) }.isFailure)
        EventProfileArchive.write(ByteArrayOutputStream(), profile, frames.take(40))
    }
}
