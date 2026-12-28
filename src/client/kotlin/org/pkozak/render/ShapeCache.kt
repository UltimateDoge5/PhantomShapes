package org.pkozak.render

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gl.GlUsage
import net.minecraft.client.gl.VertexBuffer
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Box

class ShapeCache() {
    private var allBlocks: Set<BlockPos> = emptySet()                 // complete generated shape, world positions
    private var visibleBlocks: MutableSet<BlockPos> = mutableSetOf()  // filtered sub-set of all the generated blocks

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
        bounds = null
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

    // Called only when the shape's generated geometry changes.
    fun setBlocks(blocks: Set<BlockPos>, client: MinecraftClient, drawOnBlocks: Boolean) {
        allBlocks = blocks
        geometryDirty = false
        meshDirty = true

        if (allBlocks.isEmpty()) {
            clearGeometry()
            return
        }

        updateBounds(blocks)
        refreshVisibility(client, drawOnBlocks)
    }

    fun getBlocks(drawOnBlocks: Boolean): Set<BlockPos> {
        return if (drawOnBlocks) allBlocks else visibleBlocks
    }

    fun updateMesh(mesh: ShapeMesh) {
        this.mesh = mesh
        meshDirty = false
        bufferDirty = true
    }

    // Called when the geometry stays valid but filtering/options change.
    fun refreshVisibility(client: MinecraftClient, drawOnBlocks: Boolean) {
        if (!drawOnBlocks) {
            visibleBlocks = allBlocks.filterTo(mutableSetOf()) {
                val state = client.world?.getBlockState(it) ?: return
                state.isAir || state.isReplaceable
            }
        }
        // if drawOnBlocks == true, visibleBlocks is simply unused
        meshDirty = true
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

    fun updateBounds(blocks: Set<BlockPos>) {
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
    }

    fun blockAmount(drawOnBlocks: Boolean): Int = (if (drawOnBlocks) allBlocks else visibleBlocks).size

    fun getBoundingBox(): Box? {
        return bounds
    }

    fun clearGeometry() {
        allBlocks = emptySet()
        visibleBlocks.clear()
        mesh = null
        bounds = null
        meshDirty = true
        bufferDirty = true
    }

    fun closeBuffers() {
        if (!faceBuffer.isClosed) faceBuffer.close()
        if (!edgeBuffer.isClosed) edgeBuffer.close()
    }
}