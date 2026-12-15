package app.housethis.core.debug

import app.housethis.core.capture.CaptureRecord
import app.housethis.core.capture.HouseThisJson
import app.housethis.core.outline.OutlineAnalyzer
import app.housethis.core.outline.OutlineParams
import app.housethis.core.vision.GrayImage
import app.housethis.core.vision.Point2
import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.DataInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt

private const val USAGE = """usage: outlineDebug <capture-dir> [id|- [out.png [stroke "x,y x,y ..." full-res [radiusPx]]]]
id - or omitted = newest capture in the dir. out.png defaults to <capture-dir>/outline-<id>.png.
Stroke + radius default to the record's outline. Prints paths, writes overlay PNG."""

fun main(args: Array<String>) {
    if (args.isEmpty()) {
        System.err.println(USAGE)
        return
    }
    val dir = File(args[0])
    val id = args.getOrNull(1)?.takeIf { it != "-" } ?: newestId(dir)
    val out = File(args.getOrNull(2) ?: File(dir, "outline-$id.png").path)
    val record = HouseThisJson.decodeFromString(CaptureRecord.serializer(), File(dir, "$id.json").readText())
    val stroke = args.getOrNull(3)?.let(::parseStroke) ?: record.outline?.stroke ?: error("No stroke given or stored")
    val radius = args.getOrNull(4)?.toFloat() ?: record.outline?.radiusPx ?: error("No radius given or stored")

    val upright = loadUpright(File(dir, record.imageFile))
    val scale = ANALYSIS_MAX_DIMENSION.toDouble() / max(upright.width, upright.height)
    val small = resize(upright, scale)
    val gray = toGray(small)
    val result = OutlineAnalyzer.analyze(
        gray, scale, stroke, radius, record.attitude, record.focalLengthPx, record.features?.lines.orEmpty(), paramsFromEnv(),
    )

    println("analysis ${gray.width}x${gray.height}, ${result.elapsedMs} ms, ${result.lines.size} candidate lines")
    result.verticalVp?.let { println("vertical vp (full-res homogeneous) %.1f %.1f %.4f".format(it.x, it.y, it.w)) }
    for ((i, c) in result.lines.withIndex()) {
        println("line %2d %s score %8.1f  (%.0f,%.0f)-(%.0f,%.0f)".format(i, if (c.plumb) "P" else "-", c.score, c.x1, c.y1, c.x2, c.y2))
    }
    println("pieces: " + result.pieces.joinToString(" ") { "(%.0f,%.0f)".format(it.x, it.y) })
    for ((i, p) in result.paths.withIndex()) {
        println("path $i score %.1f: %s".format(p.score, p.vertices.joinToString(" ") { "(%.0f,%.0f)".format(it.x, it.y) }))
    }
    ImageIO.write(render(small, scale, stroke, radius, result), "png", out)
    println("wrote ${out.absolutePath}")
}

private const val ANALYSIS_MAX_DIMENSION = 1280

private fun newestId(dir: File): String =
    dir.listFiles { f -> f.extension == "json" && f.name != "tags.json" }.orEmpty()
        .map { HouseThisJson.decodeFromString(CaptureRecord.serializer(), it.readText()) }
        .maxByOrNull { it.capturedAtEpochMs }?.id ?: error("No capture json in $dir")

private fun paramsFromEnv(): OutlineParams {
    val d = OutlineParams()
    fun dbl(name: String, default: Double) = System.getenv("OUTLINE_$name")?.toDouble() ?: default
    return d.copy(
        maxPaths = dbl("MAX_PATHS", d.maxPaths.toDouble()).toInt(),
        edgeOffsetPx = dbl("EDGE_OFFSET_PX", d.edgeOffsetPx),
        saturation = dbl("SATURATION", d.saturation),
        blurSigma = dbl("BLUR_SIGMA", d.blurSigma.toDouble()).toFloat(),
        maxAngleDeg = dbl("MAX_ANGLE_DEG", d.maxAngleDeg),
        plumbBonus = dbl("PLUMB_BONUS", d.plumbBonus),
        cornerWeight = dbl("CORNER_WEIGHT", d.cornerWeight),
    )
}
private val PATH_COLORS = listOf(Color(0, 255, 0), Color(255, 64, 64), Color(64, 160, 255))

private fun render(
    small: BufferedImage,
    scale: Double,
    stroke: List<Point2>,
    radius: Float,
    result: app.housethis.core.outline.OutlineResult,
): BufferedImage {
    val img = BufferedImage(small.width, small.height, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.drawImage(small, 0, 0, null)
    fun x(v: Float) = (v * scale).roundToInt()
    g.color = Color(255, 255, 255, 50)
    g.stroke = BasicStroke((2 * radius * scale).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    for (k in 0 until stroke.size - 1) g.drawLine(x(stroke[k].x), x(stroke[k].y), x(stroke[k + 1].x), x(stroke[k + 1].y))
    g.color = Color(255, 235, 59)
    g.stroke = BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(6f, 6f), 0f)
    for (k in 0 until result.pieces.size - 1) {
        g.drawLine(x(result.pieces[k].x), x(result.pieces[k].y), x(result.pieces[k + 1].x), x(result.pieces[k + 1].y))
    }
    g.stroke = BasicStroke(1f)
    for (c in result.lines) {
        g.color = if (c.plumb) Color(0, 229, 255, 160) else Color(255, 64, 129, 160)
        g.drawLine(x(c.x1), x(c.y1), x(c.x2), x(c.y2))
    }
    for ((i, p) in result.paths.withIndex().reversed()) {
        g.color = PATH_COLORS[i % PATH_COLORS.size]
        g.stroke = BasicStroke(3f - i * 0.7f)
        for (k in 0 until p.vertices.size - 1) {
            g.drawLine(x(p.vertices[k].x), x(p.vertices[k].y), x(p.vertices[k + 1].x), x(p.vertices[k + 1].y))
        }
        for (v in p.vertices) g.drawOval(x(v.x) - 5, x(v.y) - 5, 10, 10)
    }
    g.dispose()
    return img
}

private fun parseStroke(s: String): List<Point2> = s.trim().split(Regex("\\s+")).map {
    val (a, b) = it.split(",")
    Point2(a.toFloat(), b.toFloat())
}

private fun toGray(img: BufferedImage): GrayImage {
    val argb = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
    return GrayImage.fromArgb(img.width, img.height, argb)
}

private fun resize(src: BufferedImage, scale: Double): BufferedImage {
    var cur = src
    while (src.width * scale < cur.width / 2.0) cur = scaleBy(cur, 0.5)
    return scaleBy(cur, scale * src.width / cur.width)
}

private fun scaleBy(src: BufferedImage, s: Double): BufferedImage {
    val w = max(1, (src.width * s).roundToInt())
    val h = max(1, (src.height * s).roundToInt())
    val dst = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = dst.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.drawImage(src, 0, 0, w, h, null)
    g.dispose()
    return dst
}

private fun loadUpright(file: File): BufferedImage {
    val raw = ImageIO.read(file) ?: error("Unreadable $file")
    val quarterTurns = when (exifOrientation(file)) {
        6 -> 1
        3 -> 2
        8 -> 3
        else -> 0
    }
    if (quarterTurns == 0) return raw
    val swap = quarterTurns % 2 == 1
    val w = if (swap) raw.height else raw.width
    val h = if (swap) raw.width else raw.height
    val t = AffineTransform()
    t.translate(w / 2.0, h / 2.0)
    t.quadrantRotate(quarterTurns)
    t.translate(-raw.width / 2.0, -raw.height / 2.0)
    val dst = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = dst.createGraphics()
    g.drawImage(raw, t, null)
    g.dispose()
    return dst
}

/** Minimal JPEG APP1/TIFF walk for tag 0x0112; 1 when absent. */
private fun exifOrientation(file: File): Int {
    DataInputStream(file.inputStream().buffered()).use { input ->
        if (input.readUnsignedShort() != 0xFFD8) return 1
        while (true) {
            val marker = input.readUnsignedShort()
            val length = input.readUnsignedShort()
            if (marker == 0xFFDA) return 1
            val data = ByteArray(length - 2)
            input.readFully(data)
            if (marker != 0xFFE1 || data.size < 14 || String(data, 0, 4) != "Exif") continue
            val base = 6
            val little = data[base].toInt() == 'I'.code
            fun u16(o: Int) = if (little) (data[o].toInt() and 0xFF) or ((data[o + 1].toInt() and 0xFF) shl 8)
            else ((data[o].toInt() and 0xFF) shl 8) or (data[o + 1].toInt() and 0xFF)
            fun u32(o: Int) = if (little) u16(o) or (u16(o + 2) shl 16) else (u16(o) shl 16) or u16(o + 2)
            val ifd = base + u32(base + 4)
            for (k in 0 until u16(ifd)) {
                val entry = ifd + 2 + k * 12
                if (u16(entry) == 0x0112) return u16(entry + 8)
            }
            return 1
        }
    }
}
