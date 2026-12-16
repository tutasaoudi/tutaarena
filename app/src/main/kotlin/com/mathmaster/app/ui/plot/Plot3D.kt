package com.mathmaster.app.ui.plot

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mathmaster.engine.Eval
import com.mathmaster.engine.Expr
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A 3D point after rotation and projection. */
private class P3(val x: Float, val y: Float, val depth: Float, val value: Double)

object Plot3DRenderer {

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        f: Expr?,
        xRange: Pair<Double, Double>,
        yRange: Pair<Double, Double>,
        yaw: Double,
        pitch: Double,
        zoom: Float,
        resolution: Int,
        bgColor: Int,
        gridColor: Int,
        axisColor: Int,
        textColor: Int,
        surfaceAlpha: Int = 235
    ) {
        canvas.drawColor(bgColor)
        if (width < 20f || height < 20f) return
        val n = resolution.coerceIn(4, 60)
        val xMin = xRange.first
        val xMax = xRange.second
        val yMin = yRange.first
        val yMax = yRange.second

        val values = Array(n + 1) { Array(n + 1) { Double.NaN } }
        if (f != null) {
            for (i in 0..n) for (j in 0..n) {
                val x = xMin + (xMax - xMin) * i / n
                val y = yMin + (yMax - yMin) * j / n
                values[i][j] = try {
                    Eval.eval(f, mapOf("x" to x, "y" to y))
                } catch (_: Exception) {
                    Double.NaN
                }
            }
        }
        var zMin = 0.0
        var zMax = 1.0
        val finites = values.flatten().filter { it.isFinite() }
        if (finites.isNotEmpty()) {
            zMin = finites.min()
            zMax = finites.max()
            if (zMax - zMin < 1e-12) { zMin -= 0.5; zMax += 0.5 }
        }
        val cx = (xMin + xMax) / 2
        val cy = (yMin + yMax) / 2
        val cz = (zMin + zMax) / 2
        val span = maxOf(xMax - xMin, yMax - yMin, zMax - zMin)
        val scale = (min(width, height) * 0.42f * zoom / (span * 0.72 + 1e-9)).toFloat()

        val cosYaw = cos(yaw)
        val sinYaw = sin(yaw)
        val cosPitch = cos(pitch)
        val sinPitch = sin(pitch)

        fun project(x: Double, y: Double, z: Double): P3 {
            val dx = (x - cx)
            val dy = (y - cy)
            val dz = (z - cz)
            val x1 = dx * cosYaw - dy * sinYaw
            val y1 = dx * sinYaw + dy * cosYaw
            val z1 = dz
            val y2 = y1 * cosPitch - z1 * sinPitch
            val z2 = y1 * sinPitch + z1 * cosPitch
            return P3(
                (width / 2f + x1 * scale).toFloat(),
                (height / 2f - y2 * scale).toFloat() + height * 0.05f,
                z2.toFloat(),
                z
            )
        }

        // axes
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = axisColor
            strokeWidth = 2.5f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = min(width, height) * 0.04f + 12f
        }
        val origin = project(cx, cy, zMin)
        val xEnd = project(xMax, cy, zMin)
        val yEnd = project(cx, yMax, zMin)
        val zEnd = project(cx, cy, zMax)
        canvas.drawLine(origin.x, origin.y, xEnd.x, xEnd.y, axisPaint)
        canvas.drawLine(origin.x, origin.y, yEnd.x, yEnd.y, axisPaint)
        canvas.drawLine(origin.x, origin.y, zEnd.x, zEnd.y, axisPaint)
        canvas.drawText("x", xEnd.x + 6f, xEnd.y, labelPaint)
        canvas.drawText("y", yEnd.x + 6f, yEnd.y, labelPaint)
        canvas.drawText("z", zEnd.x + 6f, zEnd.y, labelPaint)

        if (f == null) return

        // grid lines of the base plane
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gridColor
            strokeWidth = 1.2f
            alpha = 160
        }
        val baseZ = zMin
        for (k in 0..4) {
            val t = k / 4.0
            val xa = project(xMin + (xMax - xMin) * t, yMin, baseZ)
            val xb = project(xMin + (xMax - xMin) * t, yMax, baseZ)
            canvas.drawLine(xa.x, xa.y, xb.x, xb.y, gridPaint)
            val ya = project(xMin, yMin + (yMax - yMin) * t, baseZ)
            val yb = project(xMax, yMin + (yMax - yMin) * t, baseZ)
            canvas.drawLine(ya.x, ya.y, yb.x, yb.y, gridPaint)
        }

        // build quads
        class Quad(val pts: FloatArray, val depth: Float, val avgValue: Double)
        val quads = ArrayList<Quad>(n * n)
        for (i in 0 until n) for (j in 0 until n) {
            val v00 = values[i][j]
            val v10 = values[i + 1][j]
            val v11 = values[i + 1][j + 1]
            val v01 = values[i][j + 1]
            if (!v00.isFinite() || !v10.isFinite() || !v11.isFinite() || !v01.isFinite()) continue
            val x0 = xMin + (xMax - xMin) * i / n
            val x1 = xMin + (xMax - xMin) * (i + 1) / n
            val y0 = yMin + (yMax - yMin) * j / n
            val y1 = yMin + (yMax - yMin) * (j + 1) / n
            val p00 = project(x0, y0, v00)
            val p10 = project(x1, y0, v10)
            val p11 = project(x1, y1, v11)
            val p01 = project(x0, y1, v01)
            val avg = (v00 + v10 + v11 + v01) / 4
            val depth = (p00.depth + p10.depth + p11.depth + p01.depth) / 4
            quads.add(
                Quad(
                    floatArrayOf(
                        p00.x, p00.y, p01.x, p01.y, p11.x, p11.y, p10.x, p10.y
                    ),
                    depth, avg
                )
            )
        }
        quads.sortBy { it.depth }

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            alpha = surfaceAlpha
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
            color = gridColor
            alpha = 120
        }
        val path = Path()
        for (q in quads) {
            val t = ((q.avgValue - zMin) / (zMax - zMin)).coerceIn(0.0, 1.0)
            fill.color = heightColor(t)
            path.reset()
            path.moveTo(q.pts[0], q.pts[1])
            path.lineTo(q.pts[2], q.pts[3])
            path.lineTo(q.pts[4], q.pts[5])
            path.lineTo(q.pts[6], q.pts[7])
            path.close()
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }
    }

    /** Blue → teal → amber → rose gradient by normalised height. */
    fun heightColor(t: Double): Int {
        val stops = listOf(
            0.0 to intArrayOf(45, 78, 168),
            0.33 to intArrayOf(16, 148, 160),
            0.66 to intArrayOf(232, 163, 61),
            1.0 to intArrayOf(214, 69, 80)
        )
        for (k in 0 until stops.size - 1) {
            val (t0, c0) = stops[k]
            val (t1, c1) = stops[k + 1]
            if (t <= t1 || k == stops.size - 2) {
                val f = ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0)
                return android.graphics.Color.rgb(
                    (c0[0] + (c1[0] - c0[0]) * f).toInt(),
                    (c0[1] + (c1[1] - c0[1]) * f).toInt(),
                    (c0[2] + (c1[2] - c0[2]) * f).toInt()
                )
            }
        }
        return intArrayOf(45, 78, 168).let { android.graphics.Color.rgb(it[0], it[1], it[2]) }
    }
}

@Composable
fun Plot3D(
    expr: Expr?,
    xRange: Pair<Double, Double>,
    yRange: Pair<Double, Double>,
    yaw: Double,
    pitch: Double,
    zoom: Float,
    modifier: Modifier = Modifier,
    height: Dp = 340.dp,
    onInteraction: (dyaw: Double, dpitch: Double, dzoom: Float) -> Unit = { _, _, _ -> }
) {
    val bg = MaterialTheme.colorScheme.surface.toArgb()
    val grid = MaterialTheme.colorScheme.outline.toArgb()
    val axis = MaterialTheme.colorScheme.onSurface.toArgb()
    val text = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    Box(
        modifier = modifier
            .height(height)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    onInteraction(
                        pan.x * 0.01,
                        pan.y * 0.01,
                        gestureZoom
                    )
                }
            }
    ) {
        ComposeCanvas(modifier = Modifier.matchParentSize()) {
            drawIntoCanvas { canvas ->
                Plot3DRenderer.draw(
                    canvas = canvas.nativeCanvas,
                    width = size.width,
                    height = size.height,
                    f = expr,
                    xRange = xRange,
                    yRange = yRange,
                    yaw = yaw,
                    pitch = pitch,
                    zoom = zoom,
                    resolution = 34,
                    bgColor = bg,
                    gridColor = grid,
                    axisColor = axis,
                    textColor = text
                )
            }
        }
    }
}
