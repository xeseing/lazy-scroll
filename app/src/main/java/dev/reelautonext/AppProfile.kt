package dev.reelautonext

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** What the service needs to know about one short-video app. Ids verified on Instagram 457 / YouTube 21.47. */
class AppProfile(
    val pkg: String,
    /** Any of these ids visible = the reels/shorts player is on screen. */
    val screenIds: List<String>,
    /** Progress of the visible video, freshly read (not from the node cache), or null when it can't be read now. */
    val readProgress: (AccessibilityNodeInfo) -> Progress?,
    /** Next button's centre height as a fraction of the screen: level with the app's like button (1080x2340). */
    val nextButtonCenterYFrac: Float,
)

/** [node] is the progress bar it came from; a different node means a different video. */
class Progress(val posMs: Long, val durMs: Long, val node: AccessibilityNodeInfo)

private const val IG = "com.instagram.android"
private const val YT = "com.google.android.youtube"

val PROFILES = listOf(
    AppProfile(
        pkg = IG,
        screenIds = listOf("$IG:id/clips_viewer_view_pager"),
        readProgress = { root ->
            root.findAccessibilityNodeInfosByViewId("$IG:id/scrubber")
                .firstOrNull { it.refresh() && it.isVisibleToUser && it.rangeInfo != null }
                ?.let { n -> n.rangeInfo?.let { Progress(it.current.toLong(), it.max.toLong(), n) } }
        },
        nextButtonCenterYFrac = 0.46f, // like_button centre y ≈ 1073 / 2340
    ),
    AppProfile(
        pkg = YT,
        screenIds = listOf("$YT:id/reel_recycler", "$YT:id/reel_player_page_container"),
        readProgress = ::readYoutubeProgress,
        nextButtonCenterYFrac = 0.52f, // like RadioButton centre y ≈ 1221 / 2340
    ),
)

private const val SEEKBAR = "android.widget.SeekBar"

/**
 * Shorts progress: reel_time_bar has no rangeInfo, but a SeekBar inside it (no id) is described
 * "0 minutes 3 seconds of 1 minute 14 seconds". Missing for the first second or two of a short.
 *
 * The SeekBar is reached via getChild, which is served from the client-side node cache, and YouTube sends no
 * change events for its description, so it is refresh()ed before every read (else the position goes stale).
 * During/after a swipe several bars can be visible: the one with the largest on-screen area wins
 * (accessibility bounds are clipped to the screen, so a fully-visible bar beats a half-scrolled one).
 */
private fun readYoutubeProgress(root: AccessibilityNodeInfo): Progress? {
    val screen = Rect().also { root.getBoundsInScreen(it) }
    val r = Rect()
    var best: Progress? = null
    var bestArea = -1L
    for (bar in root.findAccessibilityNodeInfosByViewId("$YT:id/reel_time_bar")) {
        if (!bar.isVisibleToUser) continue
        val seek = findSeekBar(bar, 0) ?: continue
        val (pos, dur) = YtProgressParser.parse(seek.desc()) ?: continue
        bar.getBoundsInScreen(r)
        if (!r.intersect(screen)) continue
        val area = r.width().toLong() * r.height()
        if (area > bestArea) {
            bestArea = area
            best = Progress(pos, dur, seek)
        }
    }
    return best
}

/** Visible SeekBar within 3 levels, refreshed so its description is current (false = node gone: skip it). */
private fun findSeekBar(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
    if (node.className?.toString() == SEEKBAR && node.refresh() && node.isVisibleToUser) return node
    if (depth >= 3) return null
    for (c in 0 until node.childCount) {
        val child = node.getChild(c) ?: continue
        findSeekBar(child, depth + 1)?.let { return it }
    }
    return null
}

private fun AccessibilityNodeInfo.desc() = contentDescription?.toString().orEmpty()
