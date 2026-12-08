package com.simoneluconi.betterauto.projection

/**
 * The phone's screen on the car, the rule only (no Android types, unit-tested): where a touch on the car lands
 * on the phone.
 */
object PhoneMirror {
    /**
     * Apps whose sound is a picture to watch: playing in front on the phone, the music player offers to show the
     * phone's screen. YouTube has no media session while it is open, so this is how it is seen at all.
     */
    val VIDEO_APPS = setOf(
        "com.google.android.youtube",
        "com.zhiliaoapp.musically",
        "com.zhiliaoapp.musically.go",
        "com.netflix.mediaclient",
        "com.osn.go",
        "com.dramawave.app",
        "org.schabi.newpipe",
        "org.videolan.vlc",
        "com.mxtech.videoplayer.ad",
        "is.xyz.mpv",
    )

    /**
     * A point of the car frame ([frameWidth]×[frameHeight]) on the phone's screen ([phoneWidth]×[phoneHeight], as it
     * is turned now). The mirror fits the phone's screen in the frame without stretching it, centred; null in the
     * bars beside or above it.
     */
    fun toPhone(x: Float, y: Float, frameWidth: Int, frameHeight: Int, phoneWidth: Int, phoneHeight: Int): Pair<Float, Float>? {
        if (frameWidth <= 0 || frameHeight <= 0 || phoneWidth <= 0 || phoneHeight <= 0) return null
        val scale = minOf(frameWidth.toFloat() / phoneWidth, frameHeight.toFloat() / phoneHeight)
        val left = (frameWidth - phoneWidth * scale) / 2f
        val top = (frameHeight - phoneHeight * scale) / 2f
        val px = (x - left) / scale
        val py = (y - top) / scale
        if (px < 0f || py < 0f || px > phoneWidth || py > phoneHeight) return null
        return px.coerceAtMost(phoneWidth - 1f) to py.coerceAtMost(phoneHeight - 1f)
    }
}
