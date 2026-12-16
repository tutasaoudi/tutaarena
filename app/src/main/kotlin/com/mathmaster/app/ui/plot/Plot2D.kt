package com.mathmaster.app.ui.plot

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mathmaster.engine.Eval
import com.mathmaster.engine.Expr
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

enum class PlotKind { CARTESIAN, POLAR, PARAMETRIC, IMPLICIT }

data class PlotFunction2D(
    val id: Int,
    val label: String,
    val kind: PlotKind,
    val expr: Expr,
    val expr2: Expr? = null,
    val color: Int
)

class Viewport(
    var xMin: Double = -10.0,
    var xMax: Double = 10.0,
    var yMin: Double = -6.0,
    var yMax: Double = 6.0
) {
    val xSpan: Double get() = xMax - xMin
    val ySpan: Double get() = yMax - yMin

    fun copy(): Viewport = Viewport(xMin, xMax, yMin, yMax)

    fun zoomBy(factor: Double, anchorX: Double, anchorY: Double) {
        if (factor <= 0.0 || !factor.isFinite()) return
        xMin = anchorX + (xMin - anchorX) * factor
        xMax = anchorX + (xMax - anchorX) * factor
        yMin = anchorY + (yMin - anchorY) * factor
        yMax = anchorY + (yMax - anchorY) * factor
        if (xSpan < 1e-6 || ySpan < 1e-6) {
            xMin = anchorX - 1e-3; xMax = anchorX + 1e-3
            yMin = anchorY - 1e-3; yMax = anchorY + 1e-3
        }
    }

    fun panByPixels(dx: Float, dy: Float, width: Float, height: Float) {
        val sx = xSpan / width
        val sy = ySpan / height
        val ddx = dx * sx
        val ddy = dy * sy
        xMin -= ddx; xMax -= ddx
        yMin += ddy; yMax += ddy
    }
}

object Plot2DRenderer {

    fun niceStep(raw: Double): Double {
        if (raw <= 0 || !raw.isFinite()) return 1.0
        val exp = floor(log10(raw))
        val base = 10.0.pow(exp)
        val frac = raw / base
        val nice = when {
            frac <= 1.0 -> 1.0
            frac <= 2.0 -> 2.0
            frac <= 5.0 -> 5.0
            else -> 10.0
        }
        return nice * base
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        vp: Viewport,
        functions: List<PlotFunction2D>,
        bgColor: Int,
        gridColor: Int,
        axisColor: Int,
        textColor: Int,
        highlights: List<Pair<Double, Double>> = emptyList(),
        showGrid: Boolean = true
    ) {
        canvas.drawColor(bgColor)
        if (width < 10f || height < 10f) return
        val pxPerX = width / vp.xSpan
        val pxPerY = height / vp.ySpan
        fun toX(x: Double) = ((x - vp.xMin) * pxPerX).toFloat()
        fun toY(y: Double) = (height - (y - vp.yMin) * pxPerY).toFloat()

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = min(width, height) * 0.035f + 14f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        if (showGrid) {
            linePaint.color = gridColor
            val stepX = niceStep(vp.xSpan / max(4.0, (width / 90).toDouble()))
            var x = ceil(vp.xMin / stepX) * stepX
            while (x <= vp.xMax) {
                val sx = toX(x)
                canvas.drawLine(sx, 0f, sx, height, linePaint)
                if (abs(x) > stepX * 1e-6) canvas.drawText(fmt(x), sx + 4f, (height * 0.5f) - 6f, labelPaint)
                x += stepX
            }
            val stepY = niceStep(vp.ySpan / max(4.0, (height / 70).toDouble()))
            var y = ceil(vp.yMin / stepY) * stepY
            while (y <= vp.yMax) {
                val sy = toY(y)
                canvas.drawLine(0f, sy, width, sy, linePaint)
                if (abs(y) > stepY * 1e-6) canvas.drawText(fmt(y), (width * 0.5f) + 6f, sy - 6f, labelPaint)
                y += stepY
            }
        }

        // axes
        val axisStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
        }
        if (vp.yMin <= 0.0 && vp.yMax >= 0.0) {
            val sy = toY(0.0)
            canvas.drawLine(0f, sy, width, sy, axisStroke)
        }
        if (vp.xMin <= 0.0 && vp.xMax >= 0.0) {
            val sx = toX(0.0)
            canvas.drawLine(sx, 0f, sx, height, axisStroke)
        }

        for (f in functions) {
            curvePaint.color = f.color
            when (f.kind) {
                PlotKind.CARTESIAN -> drawCartesian(canvas, f.expr, vp, width, ::toX, ::toY, curvePaint)
                PlotKind.POLAR -> drawPolar(canvas, f.expr, vp, ::toX, ::toY, curvePaint, width)
                PlotKind.PARAMETRIC -> drawParametric(canvas, f.expr, f.expr2, vp, ::toX, ::toY, curvePaint, width)
                PlotKind.IMPLICIT -> drawImplicit(canvas, f.expr, vp, width, height, ::toX, ::toY, curvePaint)
            }
        }

        val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor
            style = Paint.Style.FILL
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        for ((x, y) in highlights) {
            if (!x.isFinite() || !y.isFinite()) continue
            val sx = toX(x)
            val sy = toY(y)
            canvas.drawCircle(sx, sy, 11f, pointPaint)
            canvas.drawCircle(sx, sy, 5f, ringPaint)
        }
    }

    private fun fmt(v: Double): String {
        if (abs(v) < 1e-10) return "0"
        val av = abs(v)
        return if (av >= 1e5 || av < 1e-3) String.format(java.util.Locale.US, "%.1e", v)
        else {
            val s = String.format(java.util.Locale.US, "%.3f", v)
            s.trimEnd('0').trimEnd('.')
        }
    }

    private fun drawCartesian(
        canvas: Canvas,
        expr: Expr,
        vp: Viewport,
        width: Float,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        paint: Paint
    ) {
        val samples = min(1600, max(200, width.toInt()))
        val path = Path()
        var started = false
        var prevY = Double.NaN
        val jumpLimit = vp.ySpan * 3
        for (i in 0..samples) {
            val x = vp.xMin + vp.xSpan * i / samples
            val y = try {
                Eval.eval(expr, mapOf("x" to x))
            } catch (_: Exception) {
                Double.NaN
            }
            if (!y.isFinite()) {
                started = false
                prevY = Double.NaN
                continue
            }
            val sx = toX(x)
            val sy = toY(y)
            val discontinuous = prevY.isFinite() && abs(y - prevY) > jumpLimit
            if (!started || discontinuous) {
                path.moveTo(sx, sy)
                started = true
            } else {
                path.lineTo(sx, sy)
            }
            prevY = y
        }
        canvas.drawPath(path, paint)
    }

    private fun drawPolar(
        canvas: Canvas,
        expr: Expr,
        vp: Viewport,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        paint: Paint,
        width: Float
    ) {
        val samples = min(2000, max(300, width.toInt() * 2))
        val path = Path()
        var started = false
        for (i in 0..samples) {
            val theta = 2 * Math.PI * i / samples
            val r = try {
                Eval.eval(expr, mapOf("theta" to theta, "t" to theta))
            } catch (_: Exception) {
                continue
            }
            if (!r.isFinite()) { started = false; continue }
            val x = r * cos(theta)
            val y = r * sin(theta)
            if (!started) { path.moveTo(toX(x), toY(y)); started = true } else path.lineTo(toX(x), toY(y))
        }
        canvas.drawPath(path, paint)
    }

    private fun drawParametric(
        canvas: Canvas,
        exprX: Expr,
        exprY: Expr?,
        vp: Viewport,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        paint: Paint,
        width: Float
    ) {
        if (exprY == null) return
        val samples = min(2000, max(300, width.toInt() * 2))
        val path = Path()
        var started = false
        for (i in 0..samples) {
            val t = 2 * Math.PI * i / samples
            val x = try { Eval.eval(exprX, mapOf("t" to t)) } catch (_: Exception) { Double.NaN }
            val y = try { Eval.eval(exprY, mapOf("t" to t)) } catch (_: Exception) { Double.NaN }
            if (!x.isFinite() || !y.isFinite()) { started = false; continue }
            if (!started) { path.moveTo(toX(x), toY(y)); started = true } else path.lineTo(toX(x), toY(y))
        }
        canvas.drawPath(path, paint)
    }

    /** Marching squares for implicit curves f(x,y) = 0. */
    private fun drawImplicit(
        canvas: Canvas,
        expr: Expr,
        vp: Viewport,
        width: Float,
        height: Float,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        paint: Paint
    ) {
        val n = 110
        val grid = Array(n + 1) { Array(n + 1) { 0.0 } }
        for (i in 0..n) for (j in 0..n) {
            val x = vp.xMin + vp.xSpan * i / n
            val y = vp.yMin + vp.ySpan * j / n
            grid[i][j] = try { Eval.eval(expr, mapOf("x" to x, "y" to y)) } catch (_: Exception) { Double.NaN }
        }
        fun interp(x1: Double, y1: Double, v1: Double, x2: Double, y2: Double, v2: Double): Pair<Double, Double> {
            val t = if (abs(v2 - v1) < 1e-15) 0.5 else (0.0 - v1) / (v2 - v1)
            return (x1 + (x2 - x1) * t) to (y1 + (y2 - y1) * t)
        }
        for (i in 0 until n) for (j in 0 until n) {
            val x0 = vp.xMin + vp.xSpan * i / n
            val x1 = vp.xMin + vp.xSpan * (i + 1) / n
            val y0 = vp.yMin + vp.ySpan * j / n
            val y1 = vp.yMin + vp.ySpan * (j + 1) / n
            val v00 = grid[i][j]; val v10 = grid[i + 1][j]
            val v11 = grid[i + 1][j + 1]; val v01 = grid[i][j + 1]
            if (!v00.isFinite() || !v10.isFinite() || !v11.isFinite() || !v01.isFinite()) continue
            val points = mutableListOf<Pair<Double, Double>>()
            if ((v00 < 0) != (v10 < 0)) points.add(interp(x0, y0, v00, x1, y0, v10))
            if ((v10 < 0) != (v11 < 0)) points.add(interp(x1, y0, v10, x1, y1, v11))
            if ((v11 < 0) != (v01 < 0)) points.add(interp(x1, y1, v11, x0, y1, v01))
            if ((v01 < 0) != (v00 < 0)) points.add(interp(x0, y1, v01, x0, y0, v00))
            if (points.size == 2) {
                canvas.drawLine(
                    toX(points[0].first), toY(points[0].second),
                    toX(points[1].first), toY(points[1].second),
                    paint
                )
            } else if (points.size == 4) {
                canvas.drawLine(toX(points[0].first), toY(points[0].second), toX(points[1].first), toY(points[1].second), paint)
                canvas.drawLine(toX(points[2].first), toY(points[2].second), toX(points[3].first), toY(points[3].second), paint)
            }
        }
    }
}

@Composable
fun Plot2D(
    viewport: Viewport,
    functions: List<PlotFunction2D>,
    modifier: Modifier = Modifier,
    height: Dp = 320.dp,
    highlights: List<Pair<Double, Double>> = emptyList(),
    onViewportChange: (Viewport) -> Unit = {},
    onTapCoordinate: ((Double, Double) -> Unit)? = null
) {
    val bg = MaterialTheme.colorScheme.surface.toArgb()
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.30f).toArgb()
    val axis = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f).toArgb()
    val text = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    Box(
        modifier = modifier
            .height(height)
            .clip(RectangleShape)
            .pointerInput(viewport, onTapCoordinate) {
                detectTapGestures { offset ->
                    val sx = viewport.xSpan / size.width
                    val sy = viewport.ySpan / size.height
                    onTapCoordinate?.invoke(
                        viewport.xMin + offset.x * sx,
                        viewport.yMax - offset.y * sy
                    )
                }
            }
            .pointerInput(viewport) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val newVp = viewport.copy()
                    val ax = viewport.xMin + centroid.x * viewport.xSpan / size.width
                    val ay = viewport.yMax - centroid.y * viewport.ySpan / size.height
                    if (zoom != 1f) newVp.zoomBy(1.0 / zoom, ax, ay)
                    newVp.panByPixels(pan.x, pan.y, size.width.toFloat(), size.height.toFloat())
                    onViewportChange(newVp)
                }
            }
    ) {
        ComposeCanvas(modifier = Modifier.matchParentSize()) {
            drawIntoCanvas { canvas ->
                Plot2DRenderer.draw(
                    canvas = canvas.nativeCanvas,
                    width = size.width,
                    height = size.height,
                    vp = viewport,
                    functions = functions,
                    bgColor = bg,
                    gridColor = grid,
                    axisColor = axis,
                    textColor = text,
                    highlights = highlights
                )
            }
        }
    }
}

/** Simple scatter plot used by the statistics screen. */
@Composable
fun ScatterPlot(
    points: List<Pair<Double, Double>>,
    line: Pair<Double, Double>? = null,
    modifier: Modifier = Modifier,
    height: Dp = 260.dp
) {
    val bg = MaterialTheme.colorScheme.surface.toArgb()
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.30f).toArgb()
    val dot = MaterialTheme.colorScheme.primary.toArgb()
    val lineColor = MaterialTheme.colorScheme.tertiary.toArgb()
    val text = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val vp = Viewport(-1.0, 1.0, -1.0, 1.0)
    val (minX, maxX) = if (points.isEmpty()) 0.0 to 1.0 else points.minOf { it.first } to points.maxOf { it.first }
    val (minY, maxY) = if (points.isEmpty()) 0.0 to 1.0 else points.minOf { it.second } to points.maxOf { it.second }
    val padX = max(1e-6, (maxX - minX) * 0.1)
    val padY = max(1e-6, (maxY - minY) * 0.1)
    vp.xMin = minX - padX; vp.xMax = maxX + padX
    vp.yMin = minY - padY; vp.yMax = maxY + padY
    ComposeCanvas(modifier = modifier.height(height)) {
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            c.drawColor(bg)
            if (vp.xSpan <= 0 || vp.ySpan <= 0) return@drawIntoCanvas
            val paintDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dot }
            val paintLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = lineColor; strokeWidth = 4f; style = Paint.Style.STROKE
            }
            val paintGrid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = grid; strokeWidth = 1.5f; style = Paint.Style.STROKE
            }
            val paintText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = text; textSize = 30f }
            for (k in 0..4) {
                val gx = size.width * k / 4f
                c.drawLine(gx, 0f, gx, size.height, paintGrid)
                val gy = size.height * k / 4f
                c.drawLine(0f, gy, size.width, gy, paintGrid)
            }
            fun px(x: Double) = ((x - vp.xMin) / vp.xSpan * size.width).toFloat()
            fun py(y: Double) = (size.height - (y - vp.yMin) / vp.ySpan * size.height).toFloat()
            for ((x, y) in points) c.drawCircle(px(x), py(y), 8f, paintDot)
            if (line != null) {
                val (m, b) = line
                c.drawLine(px(vp.xMin), py(m * vp.xMin + b), px(vp.xMax), py(m * vp.xMax + b), paintLine)
            }
            c.drawText("x: ${fmt(minX)} … ${fmt(maxX)}", 12f, size.height - 12f, paintText)
        }
    }
}

private fun fmt(v: Double): String {
    val s = String.format(java.util.Locale.US, "%.3f", v)
    return s.trimEnd('0').trimEnd('.')
}
