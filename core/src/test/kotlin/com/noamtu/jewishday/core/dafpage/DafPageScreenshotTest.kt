// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.core.dafpage

import com.noamtu.jewishday.core.reader.CommentaryLibrary
import com.noamtu.jewishday.core.reader.DirectoryTextStore
import com.noamtu.jewishday.core.reader.TextLibrary
import com.noamtu.jewishday.core.reader.TextStore
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Draws a few amudim as PNGs, with the app's own fonts and the same layout code, to look at on a computer:
 *
 *     ./gradlew :core:test --tests '*DafPageScreenshotTest' --rerun \
 *         -PdafPageScreenshots=/some/folder -PdafPagePacks=/folder/of/unpacked/packs -PdafPageScans=/folder/of/scans
 *
 * Rashi and Tosafot come from the app's built-in commentaries; the packs folder holds the margins' commentaries, each in a
 * folder of its id (bavli-rabbeinu-chananel/Berakhot.txt, …), as the Bavli's download unpacks them.
 * With a folder of scans of the printed page (Berakhot-2a.jpg …), each amud that has one is also drawn beside it, at
 * the same height, to compare (Berakhot-2a-compare.png). -PdafPageWording=<folder> holds the Vilna wording's downloads
 * unpacked (vilna-berakhot/Berakhot.tb …, from tools/learning-texts/vilna_wording.py), to set the Gemara in it, and
 * -PdafPageSquareFont=<file> sets the Gemara in another font, to try one, and -PdafPagePages=Shabbat:2a,… draws
 * those amudim instead of the usual set. Skipped unless asked for.
 */
class DafPageScreenshotTest {
    private val out = System.getProperty("dafPageScreenshots")?.let(::File)
    private val scans = System.getProperty("dafPageScans")?.let(::File)

    @Test
    fun drawPages() {
        assumeTrue(out != null)
        val output = out!!.also { it.mkdirs() }
        System.setProperty("java.awt.headless", "true")
        val assets = File(System.getProperty("learningTexts"))
        val store = DirectoryTextStore(assets)
        val packs = System.getProperty("dafPagePacks")?.let(::File)
        // Rashi and Tosafot are built in (assets/commentary/); the margins' commentaries are read from the folder given.
        val commentary = CommentaryLibrary(folders(File(assets, "commentary"), packs))
        val wording = System.getProperty("dafPageWording")?.let { CommentaryLibrary(DirectoryTextStore(File(it))) }
        val source = DafPageSource(TextLibrary(store), commentary, store, wording)
        val fonts = File(System.getProperty("dafPageFonts"))
        val squareFile = System.getProperty("dafPageSquareFont")?.let(::File) ?: File(fonts, "mekorot_vilna.ttf")
        val square = Font.createFont(Font.TRUETYPE_FONT, squareFile)
        val squareBold = Font.createFont(Font.TRUETYPE_FONT, File(fonts, "mekorot_vilna_bold.ttf"))
        val rashi = Font.createFont(Font.TRUETYPE_FONT, File(fonts, "mekorot_medium.ttf"))
        val spec = DafPageSpec()
        val frc = FontRenderContext(null, RenderingHints.VALUE_TEXT_ANTIALIAS_ON, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        val cache = mutableMapOf<RunStyle, Font>()
        // As the app sets them (DafPageScreen's PagePaints).
        fun font(style: RunStyle): Font = cache.getOrPut(style) {
            val base = when (style) {
                RunStyle.Comment, RunStyle.Margin -> rashi
                RunStyle.Gemara, RunStyle.Marker -> square
                else -> squareBold
            }
            base.deriveFont(spec.size(style))
        }
        val measure = TextMeasure { text, style -> if (text.isBlank()) font(style).getStringBounds(text, frc).width.toFloat() else TextLayout(text, font(style), frc).advance }

        // -PdafPagePages=Shabbat:2a,Pesachim:2a,… draws those amudim instead of the usual set.
        val asked = System.getProperty("dafPagePages")?.split(',')?.map { it.substringBefore(':').replace('_', ' ') to it.substringAfter(':') }
        val pages = asked ?: listOf(
            "Berakhot" to "2a", "Berakhot" to "2b", "Berakhot" to "13a", "Berakhot" to "39b", "Berakhot" to "40a", "Berakhot" to "64a",
            "Shabbat" to "21b", "Bava Metzia" to "59b", "Arakhin" to "12a", "Tamid" to "26a",
        )
        for ((tractate, amud) in pages) {
            val content = source.content(ShasPage(vilnaTractate(tractate)!!, Amud.parse(amud)!!)) ?: continue
            val page = layOutDafPage(content, spec, measure)
            // The page is drawn on its own paper in every theme (DafPaper), so one picture shows it in each.
            run {
                val scale = 1.6f
                val image = BufferedImage((page.width * scale).toInt(), (page.height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.color = Color(DafPaper.Paper, true)
                g.fillRect(0, 0, image.width, image.height)
                g.scale(scale.toDouble(), scale.toDouble())
                val ink = Color(DafPaper.Ink, true)
                g.color = ink
                g.stroke = BasicStroke(0.8f)
                page.frames.forEach { g.draw(Rectangle2D.Float(it.left, it.top, it.right - it.left, it.bottom - it.top)) }
                page.ornament.forEach { g.fill(Path2D.Float().apply { moveTo(it.x - it.rx, it.y); lineTo(it.x, it.y - it.ry); lineTo(it.x + it.rx, it.y); lineTo(it.x, it.y + it.ry); closePath() }) }
                page.runs.forEach { run ->
                    g.font = if (run.scaleX == 1f) font(run.style) else font(run.style).deriveFont(AffineTransform.getScaleInstance(run.scaleX.toDouble(), 1.0))
                    if (run.wide <= 0f) {
                        g.drawString(run.text, run.x, run.baseline)
                    } else {
                        // As the app draws a wide letter (DafPageScreen's drawWide).
                        val glyph = run.width - run.wide
                        val mid = run.x + glyph / 2
                        val slice = glyph * 0.06f
                        val size = spec.size(run.style)
                        fun part(clipLeft: Float, clipRight: Float, draw: java.awt.Graphics2D.() -> Unit) {
                            val p = g.create() as java.awt.Graphics2D
                            p.clip(Rectangle2D.Float(clipLeft, run.baseline - size * 2, clipRight - clipLeft, size * 3))
                            p.draw()
                            p.dispose()
                        }
                        part(run.x - glyph, mid) { drawString(run.text, run.x, run.baseline) }
                        part(mid + run.wide, run.x + run.width + glyph) { drawString(run.text, run.x + run.wide, run.baseline) }
                        part(mid, mid + run.wide) {
                            translate(mid.toDouble(), 0.0)
                            scale((run.wide / slice).toDouble(), 1.0)
                            translate(-(mid - slice / 2).toDouble(), 0.0)
                            drawString(run.text, run.x, run.baseline)
                        }
                    }
                }
                g.dispose()
                val stem = "${tractate.replace(" ", "_")}-$amud"
                ImageIO.write(image, "png", File(output, "$stem.png"))
                val scan = scans?.let { File(it, "$stem.jpg") }?.takeIf(File::exists)
                if (scan != null) ImageIO.write(sideBySide(ImageIO.read(scan), image), "png", File(output, "$stem-compare.png"))
            }
        }
    }

    // The printed page on the left, ours on the right, both at the same height.
    private fun sideBySide(printed: BufferedImage, ours: BufferedImage): BufferedImage {
        val height = 2400
        fun widthOf(image: BufferedImage) = image.width * height / image.height
        val gap = 40
        val out = BufferedImage(widthOf(printed) + gap + widthOf(ours), height, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.color = Color.WHITE
        g.fillRect(0, 0, out.width, out.height)
        g.drawImage(printed, 0, 0, widthOf(printed), height, null)
        g.drawImage(ours, widthOf(printed) + gap, 0, widthOf(ours), height, null)
        g.dispose()
        return out
    }
}

/** The files of the first of [roots] that has each one. */
private fun folders(vararg roots: File?): TextStore = object : TextStore {
    private val stores = roots.filterNotNull().map { it to DirectoryTextStore(it) }

    private fun storeOf(path: String) = stores.firstOrNull { (root, _) -> File(root, path).isFile }?.second

    override fun read(path: String): String? = storeOf(path)?.read(path)

    override fun bytes(path: String, offset: Long, length: Int): ByteArray? = storeOf(path)?.bytes(path, offset, length)
}
