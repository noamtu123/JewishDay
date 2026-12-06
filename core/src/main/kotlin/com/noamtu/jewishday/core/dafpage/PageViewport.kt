package com.noamtu.jewishday.core.dafpage

import androidx.compose.runtime.Immutable

/**
 * Where a page of [pageWidth] by [pageHeight] page units is shown in a view of [viewWidth] by [viewHeight] pixels: at
 * [zoom] (1 fits the page's width to the view's), its top left at ([left], [top]) in the view. Made with [shown], which
 * keeps the page on the screen; the screen and the page's own units are turned into each other here, for a touch and
 * for what is drawn alike.
 */
@Immutable
public data class PageViewport(
    val viewWidth: Float,
    val viewHeight: Float,
    val pageWidth: Float,
    val pageHeight: Float,
    val zoom: Float,
    val left: Float,
    val top: Float,
) {
    /** Pixels to a page unit. */
    val scale: Float get() = viewWidth / pageWidth * zoom

    /** The page point under the screen point ([x], [y]). */
    public fun toPage(x: Float, y: Float): Pair<Float, Float> = (x - left) / scale to (y - top) / scale

    /** The screen point over the page point ([x], [y]). */
    public fun toScreen(x: Float, y: Float): Pair<Float, Float> = left + x * scale to top + y * scale

    public companion object {
        /**
         * The page at [zoom], its top left proposed at ([left], [top]) and moved as little as keeps it on the screen:
         * centred across where it is narrower than the view, at the top where it is shorter.
         */
        public fun shown(
            viewWidth: Float,
            viewHeight: Float,
            pageWidth: Float,
            pageHeight: Float,
            zoom: Float,
            left: Float,
            top: Float,
        ): PageViewport {
            val scale = viewWidth / pageWidth * zoom
            val width = pageWidth * scale
            val height = pageHeight * scale
            val x = if (width <= viewWidth) (viewWidth - width) / 2 else left.coerceIn(viewWidth - width, 0f)
            val y = if (height <= viewHeight) 0f else top.coerceIn(viewHeight - height, 0f)
            return PageViewport(viewWidth, viewHeight, pageWidth, pageHeight, zoom, x, y)
        }
    }
}
