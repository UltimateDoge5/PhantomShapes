package org.pkozak.util

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Geometry of one shape, built once per rerender instead of every frame. Coordinates are relative to the shape origin.
 *
 * On a unit grid (blockSize 1, no odd rotation) faces shared by two blocks are dropped, since they are always hidden
 * behind the block in front, coplanar faces are merged into strips and collinear edges into one line. An edge shared
 * by n blocks used to be drawn n times on top of itself, so each line keeps that count and is drawn with the alpha
 * those n layers added up to. Faces need no draw order: the renderer only colors the nearest surface (see RenderUtil).
 */
class ShapeMesh private constructor(
    /** 4 corners, xyz each, per quad */
    val quads: FloatArray,
    /** 2 endpoints, xyz each, per line */
    val lines: FloatArray,
    /** Axis of each line: 0 x, 1 y, 2 z */
    val lineAxes: ByteArray,
    /** How many block edges each line stands for */
    val lineCounts: ByteArray,
    /** minX, minY, minZ, maxX, maxY, maxZ */
    val bounds: DoubleArray,
    val blockSize: Float,
) {
    val quadCount get() = quads.size / 12
    val lineCount get() = lineAxes.size

    private class Builder {
        val quads = FloatList()
        val lines = FloatList()
        val lineAxes = ByteList()
        val lineCounts = ByteList()

        /** Face [dir] of the box, wound so back-face culling keeps the outside */
        fun face(dir: Int, x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float) {
            val q = quads
            when (dir) {
                UP -> q.add(x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1)
                SOUTH -> q.add(x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2)
                EAST -> q.add(x2, y2, z2, x2, y1, z2, x2, y1, z1, x2, y2, z1)
                NORTH -> q.add(x2, y2, z1, x2, y1, z1, x1, y1, z1, x1, y2, z1)
                WEST -> q.add(x1, y2, z1, x1, y1, z1, x1, y1, z2, x1, y2, z2)
                DOWN -> q.add(x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2)
            }
        }

        fun line(axis: Int, count: Int, x: Float, y: Float, z: Float, length: Float) {
            lines.add(x, y, z, if (axis == 0) x + length else x, if (axis == 1) y + length else y, if (axis == 2) z + length else z)
            lineAxes.add(axis.toByte())
            lineCounts.add(count.toByte())
        }

        fun build(bounds: DoubleArray, blockSize: Float) = ShapeMesh(
            quads.toArray(), lines.toArray(), lineAxes.toArray(), lineCounts.toArray(), bounds, blockSize
        )
    }

    companion object {
        private const val UP = 0
        private const val SOUTH = 1
        private const val EAST = 2
        private const val NORTH = 3
        private const val WEST = 4
        private const val DOWN = 5
        private val DX = intArrayOf(0, 0, 1, 0, -1, 0)
        private val DY = intArrayOf(1, 0, 0, 0, 0, -1)
        private val DZ = intArrayOf(0, 1, 0, -1, 0, 0)

        private const val OFFSET = 1L shl 20
        private fun key(x: Long, y: Long, z: Long) = ((x + OFFSET) shl 42) or ((y + OFFSET) shl 21) or (z + OFFSET)

        /** @param coords block minimum corners relative to the shape origin, xyz per block */
        fun build(coords: DoubleArray, blockSize: Float): ShapeMesh {
            val bounds = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
            if (coords.isNotEmpty()) {
                for (a in 0..2) {
                    bounds[a] = Double.MAX_VALUE
                    bounds[a + 3] = -Double.MAX_VALUE
                }
                for (i in coords.indices) {
                    val a = i % 3
                    bounds[a] = minOf(bounds[a], coords[i])
                    bounds[a + 3] = maxOf(bounds[a + 3], coords[i] + 1)
                }
            }

            val onGrid = blockSize == 1f && coords.all { abs(it - it.roundToLong()) < 1e-4 && abs(it) < OFFSET - 2 }
            val builder = Builder()
            if (onGrid) buildGrid(builder, coords) else buildEachBlock(builder, coords, blockSize)
            return builder.build(bounds, blockSize)
        }

        /** Every block on its own, like the original renderer. Used when blocks are shrunk or off the grid. */
        private fun buildEachBlock(builder: Builder, coords: DoubleArray, blockSize: Float) {
            val half = 0.5 * blockSize
            for (i in coords.indices step 3) {
                val x1 = (coords[i] + 0.5 - half).toFloat()
                val y1 = (coords[i + 1] + 0.5 - half).toFloat()
                val z1 = (coords[i + 2] + 0.5 - half).toFloat()
                val x2 = (coords[i] + 0.5 + half).toFloat()
                val y2 = (coords[i + 1] + 0.5 + half).toFloat()
                val z2 = (coords[i + 2] + 0.5 + half).toFloat()
                for (dir in 0..5) builder.face(dir, x1, y1, z1, x2, y2, z2)

                val size = x2 - x1
                for (j in 0..1) for (k in 0..1) {
                    builder.line(0, 1, x1, y1 + j * size, z1 + k * size, size)
                    builder.line(1, 1, x1 + j * size, y1, z1 + k * size, size)
                    builder.line(2, 1, x1 + j * size, y1 + k * size, z1, size)
                }
            }
        }

        private fun buildGrid(builder: Builder, coords: DoubleArray) {
            val blocks = HashSet<Long>()
            val list = ArrayList<LongArray>()
            for (i in coords.indices step 3) {
                val x = coords[i].roundToLong()
                val y = coords[i + 1].roundToLong()
                val z = coords[i + 2].roundToLong()
                if (blocks.add(key(x, y, z))) list.add(longArrayOf(x, y, z))
            }

            // A face is visible when no block touches it. Strips run along x, or along z for east/west faces.
            for (dir in 0..5) {
                val ux = if (dir == EAST || dir == WEST) 0L else 1L
                val uz = 1L - ux
                fun exposed(x: Long, y: Long, z: Long) =
                    key(x, y, z) in blocks && key(x + DX[dir], y + DY[dir], z + DZ[dir]) !in blocks

                for ([x, y, z] in list) {
                    if (!exposed(x, y, z) || exposed(x - ux, y, z - uz)) continue
                    var length = 0L
                    while (exposed(x + length * ux, y, z + length * uz)) length++
                    builder.face(
                        dir, x.toFloat(), y.toFloat(), z.toFloat(),
                        (x + if (ux == 1L) length else 1L).toFloat(), y + 1f, (z + if (uz == 1L) length else 1L).toFloat()
                    )
                }
            }

            // Count how many blocks share each unit edge, then join runs with the same count
            val edges = Array(3) { HashMap<Long, Int>() }
            for ([x, y, z] in list) {
                for (j in 0..1) for (k in 0..1) {
                    edges[0].merge(key(x, y + j, z + k), 1, Int::plus)
                    edges[1].merge(key(x + j, y, z + k), 1, Int::plus)
                    edges[2].merge(key(x + j, y + k, z), 1, Int::plus)
                }
            }
            for (axis in 0..2) {
                val step = when (axis) {
                    0 -> 1L shl 42
                    1 -> 1L shl 21
                    else -> 1L
                }
                val map = edges[axis]
                for ([k, count] in map) {
                    if (map[k - step] == count) continue
                    var length = 1
                    while (map[k + length * step] == count) length++
                    builder.line(
                        axis, count,
                        ((k shr 42) - OFFSET).toFloat(),
                        (((k shr 21) and 0x1FFFFF) - OFFSET).toFloat(),
                        ((k and 0x1FFFFF) - OFFSET).toFloat(),
                        length.toFloat()
                    )
                }
            }
        }
    }
}

/** Growable float array, to skip boxing millions of vertex floats */
private class FloatList {
    private var data = FloatArray(1024)
    private var size = 0

    fun add(vararg values: Float) {
        if (size + values.size > data.size) data = data.copyOf(maxOf(data.size * 2, size + values.size))
        values.copyInto(data, size)
        size += values.size
    }

    fun toArray() = data.copyOf(size)
}

private class ByteList {
    private var data = ByteArray(1024)
    private var size = 0

    fun add(value: Byte) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    fun toArray() = data.copyOf(size)
}
