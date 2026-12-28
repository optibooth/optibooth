package de.optibooth.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import de.optibooth.camera.FocusArea
import de.optibooth.render.CollagePreviewResult
import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.PhotoLook
import de.optibooth.ui.AfStatus
import de.optibooth.ui.BoothTheme
import de.optibooth.ui.ImmersiveCaptureState
import de.optibooth.ui.components.ImmersiveCollageLayer
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where the camera focuses, on the stage of a running collage. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w1200dp-h768dp-land-xhdpi")
class CollageFocusScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val slots = (0 until 4).map { i ->
        val x = 40 + (i % 2) * 780
        val y = 40 + (i / 2) * 540
        SlotRect(x, y, x + 740, y + 500, i)
    }

    /** Paper with a hole per slot. */
    private fun template(): Bitmap = Bitmap.createBitmap(1600, 1120, Bitmap.Config.ARGB_8888).also { bmp ->
        val hole = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        Canvas(bmp).apply {
            drawColor(Color.rgb(245, 240, 230))
            slots.forEach { drawRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat(), hole) }
        }
    }

    /** Two heads, at 0.3 and 0.62 of the width. */
    private fun liveImage(): Bitmap = Bitmap.createBitmap(960, 640, Bitmap.Config.ARGB_8888).also { bmp ->
        Canvas(bmp).apply {
            drawColor(Color.rgb(96, 112, 128))
            val skin = Paint().apply { isAntiAlias = true; color = Color.rgb(224, 184, 152) }
            drawCircle(288f, 256f, 70f, skin)
            drawCircle(595f, 288f, 70f, skin)
        }
    }

    @Test
    fun focusOnTheStage() {
        var status by mutableStateOf<AfStatus?>(null)
        var areas by mutableStateOf<ImmutableList<FocusArea>>(persistentListOf())
        val state = ImmersiveCaptureState(CaptureMode.COLLAGE_4, 4, CollagePreviewResult(template(), 1600, 1120, slots), focusShot = 1)
        val live = MutableStateFlow<Bitmap?>(liveImage())
        val faces = MutableStateFlow<List<FocusArea>>(emptyList())
        compose.mainClock.autoAdvance = false // the ring pulses forever
        compose.setContent {
            BoothTheme {
                ImmersiveCollageLayer(
                    immersive = state,
                    liveViewBitmapFlow = live,
                    facesFlow = faces,
                    afStatus = status,
                    focusAreas = areas,
                    isMirrored = true,
                    photoLook = PhotoLook.NONE,
                    reviewInteractive = false,
                    canDownload = true,
                    reviewRemainingSec = 0,
                    reviewSec = 5,
                    onOpenResult = {}
                )
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        fun snap(name: String, newStatus: AfStatus?, newAreas: ImmutableList<FocusArea>) {
            status = newStatus
            areas = newAreas
            compose.mainClock.advanceTimeBy(600)
            compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
        }
        val left = FocusArea(0.3f, 0.4f, 0.12f, 0.18f)
        val right = FocusArea(0.62f, 0.45f, 0.12f, 0.18f)
        faces.value = listOf(left, right)
        snap("collage_faces_searching", null, persistentListOf())
        faces.value = listOf(left.copy(sharp = true), right)
        snap("collage_faces_one_sharp", null, persistentListOf())
        snap("collage_face_locked", AfStatus.SUCCESS, persistentListOf(left.copy(sharp = true)))
        faces.value = emptyList()
        snap("collage_focus_searching", AfStatus.FOCUSING, persistentListOf(FocusArea.at(0.5f, 0.5f)))
        snap("collage_focus_locked", AfStatus.SUCCESS, persistentListOf(FocusArea(0.3f, 0.4f, 0.08f, 0.12f), FocusArea(0.62f, 0.45f, 0.08f, 0.12f)))
        snap("collage_focus_locked_unknown_position", AfStatus.SUCCESS, persistentListOf())
    }

    /** The frame of the photo must not blink when the viewfinder turns into the collage. */
    @Test
    fun frameIsThereFromTheFirstMoment() {
        val framed = template().also { bmp ->
            val gold = Paint().apply { color = Color.rgb(232, 180, 60) }
            Canvas(bmp).apply { slots.forEach { drawRect(it.left.toFloat(), it.top.toFloat(), it.left + 740f, it.top + 60f, gold) } }
        }
        val state = ImmersiveCaptureState(CaptureMode.COLLAGE_4, 4, CollagePreviewResult(framed, 1600, 1120, slots))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            BoothTheme {
                ImmersiveCollageLayer(
                    immersive = state,
                    liveViewBitmapFlow = MutableStateFlow<Bitmap?>(liveImage()),
                    facesFlow = MutableStateFlow(emptyList()),
                    afStatus = null,
                    focusAreas = persistentListOf(),
                    isMirrored = false,
                    photoLook = PhotoLook.NONE,
                    reviewInteractive = false,
                    canDownload = true,
                    reviewRemainingSec = 0,
                    reviewSec = 5,
                    onOpenResult = {}
                )
            }
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onRoot().captureRoboImage("src/test/screenshots/collage_start_with_frame.png")
    }
}
