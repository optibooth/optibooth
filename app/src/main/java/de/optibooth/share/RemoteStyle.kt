package de.optibooth.share

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import de.optibooth.R
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** What a phone may choose for the next photo; [wire] is the value in URLs and JSON. */
enum class RemoteStyleKind(val wire: String, @param:StringRes val titleRes: Int) {
    TEMPLATE("template", R.string.common_template),
    COLLAGE_STYLE("style", R.string.style_title),
    COLLAGE_COLOR("color", R.string.color_title),
    MOSAIC_TILES("tiles", R.string.tiles_title),
    BOOMERANG_LENGTH("length", R.string.boomerang_length_title),
    FRAME("frame", R.string.common_frame),
    FRAME_COLOR("framecolor", R.string.color_frame_title),
    LOOK("look", R.string.common_photo_look),
    SKIN("skin", R.string.look_skin);

    companion object {
        fun of(wire: String?): RemoteStyleKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** One choice. The name is a string resource, or [name] if the operator or a number gave it. */
data class RemoteStyleOption(
    val id: String,
    val selected: Boolean,
    @param:StringRes val labelRes: Int? = null,
    val name: String = "",
    /** Heading above this and the following options of the same group. */
    @param:StringRes val groupRes: Int? = null,
    /** Changes with the look of the preview picture; null = there is none. */
    val previewVersion: String? = null
)

data class RemoteStyleSection(val kind: RemoteStyleKind, val options: List<RemoteStyleOption>)

/** Everything a phone may choose; [revision] changes with every change made at the booth or by another phone. */
data class RemoteStyle(val sections: List<RemoteStyleSection>) {
    val revision: String = Integer.toHexString(sections.hashCode())

    fun has(kind: RemoteStyleKind, id: String): Boolean =
        sections.any { section -> section.kind == kind && section.options.any { it.id == id } }
}

class RemotePreview(val bytes: ByteArray, val isPng: Boolean)

/**
 * App strings in the language of a guest's browser instead of the tablet's. All languages are installed
 * (the bundle is not split by language); one the app does not have falls back to the default strings.
 */
class GuestLabels(private val context: Context) {
    private val localized = ConcurrentHashMap<String, Context>()

    fun get(@StringRes id: Int, lang: String): String = localized.getOrPut(lang) {
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
        context.createConfigurationContext(config)
    }.getString(id)
}
