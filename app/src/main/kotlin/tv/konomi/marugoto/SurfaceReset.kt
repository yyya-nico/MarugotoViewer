package tv.konomi.marugoto

/**
 * Temporary switch for comparing how the picture is redrawn after zooming is turned on or off, which
 * moves the video between a SurfaceView and a TextureView. Remove it once one way is chosen.
 */
internal enum class SurfaceReset(val key: String, val label: Int) {
    /** Load the stream again from scratch (the behavior of PR #4). */
    RELOAD("reload", R.string.surface_reset_reload),
    /** Turn the video track off and on, so only the video decoder is created again. */
    TRACK("track", R.string.surface_reset_track),
    /** Seek to the current position, which flushes the decoders and buffers. */
    SEEK("seek", R.string.surface_reset_seek),
    /** Do nothing, to see the broken picture for reference. */
    NONE("none", R.string.surface_reset_none);

    companion object {
        fun fromKey(key: String?): SurfaceReset = entries.firstOrNull { it.key == key } ?: RELOAD
    }
}
