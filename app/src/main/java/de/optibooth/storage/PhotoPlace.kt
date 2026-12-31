package de.optibooth.storage

import java.io.File
import java.io.InputStream

/** One set of folders for the photos of the booth: finished pictures, the shots as the camera took them, recipes. */
internal class PhotoPlace(val photos: File, val sources: File, val recipes: File) {
    val dirs: List<File> get() = listOf(photos, sources, recipes)

    /**
     * Every file of the booth in here. In a public folder Android lists only the files of this installation:
     * those of an earlier one stay hidden until the operator picks the folder ([PhotoStorage.restore]).
     */
    fun files(): List<File> = dirs.flatMap { dir -> dir.listFiles { f -> f.isFile }.orEmpty().asList() }

    /** The folder with the same role in [other]. */
    fun counterpart(file: File, other: PhotoPlace): File = when (file.parentFile) {
        sources -> File(other.sources, file.name)
        recipes -> File(other.recipes, file.name)
        else -> File(other.photos, file.name)
    }

    companion object {
        fun inApp(filesDir: File) = PhotoPlace(File(filesDir, PhotoStorage.PHOTOS_DIR), File(filesDir, "sources"), File(filesDir, "recipes"))

        /** The names show up in file managers, and in gallery apps as albums. */
        fun public(dir: File) = PhotoPlace(dir, File(dir, "Singles"), File(dir, "recipes"))
    }
}

/** How a change of the storage place ended. */
enum class MoveResult { UNCHANGED, MOVED, NO_SPACE, FAILED }

/** [restored]: photos the booth shows again; [failed]: files that could not be taken over and stay where they are. */
data class RestoreResult(val restored: Int, val failed: Int)

/** A file in a folder the operator picked. */
class PickedFile(
    val name: String,
    /** Name of the folder it is in. */
    val folder: String,
    val size: Long,
    val lastModified: Long,
    /** Where it is on the device; null if unknown (memory stick, other provider). */
    val path: File?,
    val open: () -> InputStream,
    /** Null: the original stays, e.g. on a memory stick. */
    val delete: (() -> Boolean)?
)

/** What a file is, judged by its name: a picked folder may hold anything. */
internal enum class BoothFileKind {
    /** First: a recipe without its photo would be swept, and the shots with it. */
    PHOTO, SINGLE, SINGLE_COPY, RECIPE;

    companion object {
        private const val BASE = "[A-Z0-9_]+_\\d{8}_\\d{6}_\\d{3}"
        private val PHOTO_NAME = Regex("$BASE\\.(jpg|webp|mp4)")
        private val COPY_NAME = Regex("${BASE}_shot\\d+\\.jpg")
        private val RECIPE_NAME = Regex("$BASE\\.json")

        fun of(name: String, folder: String): BoothFileKind? = when {
            PHOTO_NAME.matches(name) -> PHOTO
            COPY_NAME.matches(name) -> SINGLE_COPY
            de.optibooth.collage.PhotoSourceStore.isSourceId(name) -> SINGLE
            folder == "recipes" && RECIPE_NAME.matches(name) -> RECIPE
            else -> null
        }

        fun isSingleCopy(name: String) = COPY_NAME.matches(name)
    }
}
