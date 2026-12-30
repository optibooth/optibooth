package de.optibooth.share

/** Hands out the share server with the screen's frame callbacks attached. */
fun interface PhotoServerFactory {
    fun create(
        onFramesUpdated: suspend (activateFrameId: String?) -> Unit,
        getActiveFrameId: () -> String
    ): LocalPhotoServer
}
