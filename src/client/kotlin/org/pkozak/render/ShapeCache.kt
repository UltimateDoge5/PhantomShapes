package org.pkozak.render

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gl.GlUsage
import net.minecraft.client.gl.VertexBuffer
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Box

class ShapeCache() {
    private var allBlocks: Set<BlockPos> = emptySet()                 // complete generated shape, world positions
    private var visibleBlocks: MutableSet<BlockPos> = mutableSetOf()  // filtered sub-set of all the generated blocks

    val blockAmount: Int get() = visibleBlocks.size

    // This could get used in a frustum check before we build
    private var bounds: Box? = null

    var mesh: ShapeMesh? = null
    var faceBuffer: VertexBuffer = VertexBuffer(GlUsage.STATIC_WRITE)
    var edgeBuffer: VertexBuffer = VertexBuffer(GlUsage.STATIC_WRITE)

    // Fine-grained flags for each step in the shape pipeline, so that we can maintain the most of previous computations
    // Geometry -> Mesh -> VertexBuffers
    private var geometryDirty = true
    private var meshDirty = true
    private var bufferDirty = true

    val needsGeometry: Boolean get() = geometryDirty
    val needsMesh: Boolean get() = meshDirty
    val needsBuffers: Boolean get() = bufferDirty

    fun markGeometryDirty() {
        geometryDirty = true
    }

    fun markMeshDirty() {
        meshDirty = true
    }

    fun markBuffersDirty() {
        bufferDirty = true
    }

    fun markBuffersUploaded() {
        bufferDirty = false
    }

    fun setBlocks(blocks: Set<BlockPos>, client: MinecraftClient, drawOnBlocks: Boolean) {
        allBlocks = blocks
        geometryDirty = false
        meshDirty = true

        if (allBlocks.isEmpty()) {
            clear()
            return
        }

        // TODO: measure performance of this?
        // O(6n) is not that bad for a one time scan. The shape itself must be huge for this to tank performance
        val minX = blocks.minOf { it.x }
        val minY = blocks.minOf { it.y }
        val minZ = blocks.minOf { it.z }
        val maxX = blocks.maxOf { it.x }
        val maxY = blocks.maxOf { it.y }
        val maxZ = blocks.maxOf { it.z }

        bounds = Box(
            minX.toDouble(), minY.toDouble(), minZ.toDouble(),
            (maxX + 1).toDouble(), (maxY + 1).toDouble(), (maxZ + 1).toDouble()
        )

        if (!drawOnBlocks) {
            visibleBlocks = allBlocks.filter { block ->
                val blockState = client.world?.getBlockState(block) ?: return@filter false
                blockState.isAir || blockState.isReplaceable
            }.toMutableSet()
        }
    }

    fun getBlocks(drawOnBlocks: Boolean): Set<BlockPos> {
        return if (drawOnBlocks) allBlocks else visibleBlocks
    }

    fun updateMesh(mesh: ShapeMesh) {
        this.mesh = mesh
        meshDirty = false
        bufferDirty = true
    }

    // Instead of ordering a geometry rebuild, just add or remove the block to/from the visible list,
    // if that block is present in the full block list
    fun checkVisibility(client: MinecraftClient, block: BlockPos) {
        if (block !in allBlocks) return

        val state = client.world?.getBlockState(block) ?: return
        val shouldBeVisible = state.isAir || state.isReplaceable

        val updated = if (shouldBeVisible) {
            visibleBlocks.add(block)
        } else {
            visibleBlocks.remove(block)
        }

        if (updated) meshDirty = true
    }

    fun getBoundingBox(): Box? {
        return bounds
    }

    fun clear() {
        faceBuffer.close()
        edgeBuffer.close()

        mesh = null
        allBlocks = emptySet()
        visibleBlocks.clear()
    }
}