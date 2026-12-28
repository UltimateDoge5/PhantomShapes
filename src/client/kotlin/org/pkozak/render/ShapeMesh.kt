package org.pkozak.render

import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import org.joml.Vector3f


/**
 * Class responsible for transforming lists of block positions, into a list of faces/edges
 * It lets us deduplicate faces/edges instead of naively generating 6 faces or 12 edges per block
 */
class ShapeMesh private constructor(
    // Float arrays, full GPU style B)
    val faceVertices: FloatArray,   // 4 vertices * xyz = 12 floats per face
    val edgeVertices: FloatArray,   // 2 vertices * xyz = 6 floats per edge
) {
    companion object {
        fun build(origin: BlockPos, blocks: HashSet<BlockPos>, blockSize: Float): ShapeMesh {
            return if (blockSize == 1.0f) {
                buildCulled(origin, blocks)
            } else {
                buildPerBlock(origin, blocks, blockSize)
            }
        }


        private fun buildCulled(origin: BlockPos, blocks: HashSet<BlockPos>): ShapeMesh {
            val meshBuilder = MeshBuilder()

            // For each block, look up its neighbors. If a block happens to share a face with another block - skip it.
            // Such a face not only would normally overlap with another one, both of them won't be even noticeable.
            for (block in blocks) {
                val start = block.subtract(origin)
                val min = Vec3d(start.x.toDouble(), start.y.toDouble(), start.z.toDouble()).toVector3f()
                val max = Vec3d(start.x + 1.0, start.y + 1.0, start.z + 1.0).toVector3f()

                if (!blocks.contains(block.add(1, 0, 0))) meshBuilder.addFace(min, max, Face.X_MAX)
                if (!blocks.contains(block.add(-1, 0, 0))) meshBuilder.addFace(min, max, Face.X_MIN)

                if (!blocks.contains(block.add(0, 1, 0))) meshBuilder.addFace(min, max, Face.Y_MAX)
                if (!blocks.contains(block.add(0, -1, 0))) meshBuilder.addFace(min, max, Face.Y_MIN)

                if (!blocks.contains(block.add(0, 0, 1))) meshBuilder.addFace(min, max, Face.Z_MAX)
                if (!blocks.contains(block.add(0, 0, -1))) meshBuilder.addFace(min, max, Face.Z_MIN)

                for (a in 0..1) {
                    for (b in 0..1) {
                        if (meshBuilder.claimEdge(EdgeKey(0, max.x, min.y + a, min.z + b)))
                            meshBuilder.addEdge(min.x, min.y + a, min.z + b, max.x, min.y + a, min.z + b) // X-axis

                        if (meshBuilder.claimEdge(EdgeKey(1, min.x + a, max.y, min.z + b)))
                            meshBuilder.addEdge(min.x + a, min.y, min.z + b, min.x + a, max.y, min.z + b) // Y-axis

                        if (meshBuilder.claimEdge(EdgeKey(2, min.x + a, min.y + b, max.z)))
                            meshBuilder.addEdge(min.x + a, min.y + b, min.z, min.x + a, min.y + b, max.z) // Z-axis
                    }
                }
            }

            return meshBuilder.build()
        }


        private fun buildPerBlock(origin: BlockPos, blocks: HashSet<BlockPos>, blockSize: Float): ShapeMesh {
            val meshBuilder = MeshBuilder()

            // Since we need to offset the other two coords per axis, we have two possibilities of a cord - at the start or at the end
            val offsets = mutableListOf(0.0f, blockSize)
            for (block in blocks) {
                // Adjust start and end points based on blockSize
                val halfSize = 0.5 * blockSize
                val center = block.subtract(origin).toCenterPos()
                val min = center.subtract(halfSize).toVector3f()
                val max = center.add(halfSize).toVector3f()

                for (face in Face.entries) {
                    meshBuilder.addFace(min, max, face)
                }

                for (a in 0..1) {
                    for (b in 0..1) {
                        meshBuilder.addEdge(
                            min.x, min.y + offsets[a], min.z + offsets[b], max.x, min.y + offsets[a], min.z + offsets[b]
                        ) // X-axis
                        meshBuilder.addEdge(
                            min.x + offsets[a], min.y, min.z + offsets[b], min.x + offsets[a], max.y, min.z + offsets[b]
                        ) // Y-axis
                        meshBuilder.addEdge(
                            min.x + offsets[a], min.y + offsets[b], min.z, min.x + offsets[a], min.y + offsets[b], max.z
                        ) // Z-axis
                    }
                }
            }

            return meshBuilder.build()
        }


        private class MeshBuilder {
            private val faces = ArrayList<Float>()
            private val edges = ArrayList<Float>()
            private val seenEdges = HashSet<EdgeKey>()

            fun addFace(min: Vector3f, max: Vector3f, face: Face) {
                when (face) {
                    Face.X_MIN -> {
                        addVertex(min.x, max.y, min.z)
                        addVertex(min.x, min.y, min.z)
                        addVertex(min.x, min.y, max.z)
                        addVertex(min.x, max.y, max.z)
                    }

                    Face.X_MAX -> {
                        addVertex(max.x, max.y, max.z)
                        addVertex(max.x, min.y, max.z)
                        addVertex(max.x, min.y, min.z)
                        addVertex(max.x, max.y, min.z)
                    }

                    Face.Y_MIN -> {
                        addVertex(min.x, min.y, min.z)
                        addVertex(max.x, min.y, min.z)
                        addVertex(max.x, min.y, max.z)
                        addVertex(min.x, min.y, max.z)
                    }

                    Face.Y_MAX -> {
                        addVertex(min.x, max.y, min.z)
                        addVertex(min.x, max.y, max.z)
                        addVertex(max.x, max.y, max.z)
                        addVertex(max.x, max.y, min.z)
                    }

                    Face.Z_MIN -> {
                        addVertex(max.x, max.y, min.z)
                        addVertex(max.x, min.y, min.z)
                        addVertex(min.x, min.y, min.z)
                        addVertex(min.x, max.y, min.z)
                    }

                    Face.Z_MAX -> {
                        addVertex(min.x, min.y, max.z)
                        addVertex(max.x, min.y, max.z)
                        addVertex(max.x, max.y, max.z)
                        addVertex(min.x, max.y, max.z)
                    }
                }
            }

            private fun addVertex(x: Float, y: Float, z: Float) {
                faces.add(x)
                faces.add(y)
                faces.add(z)
            }

            fun addEdge(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
                edges.add(ax)
                edges.add(ay)
                edges.add(az)

                edges.add(bx)
                edges.add(by)
                edges.add(bz)
            }

            fun claimEdge(key: EdgeKey): Boolean {
                return seenEdges.add(key)
            }

            fun build(): ShapeMesh = ShapeMesh(
                faces.toFloatArray(),
                edges.toFloatArray(),
            )
        }

        private data class EdgeKey(
            val axis: Int,
            val x: Float,
            val y: Float,
            val z: Float,
        )


        private enum class Face {
            X_MIN, X_MAX, Y_MIN, Y_MAX, Z_MIN, Z_MAX
        }
    }

}
