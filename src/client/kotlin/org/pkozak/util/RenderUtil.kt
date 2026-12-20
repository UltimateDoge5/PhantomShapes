package org.pkozak.util

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.PrimitiveTopology
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.buffers.GpuBufferSlice
import com.mojang.blaze3d.pipeline.ColorTargetState
import com.mojang.blaze3d.pipeline.DepthStencilState
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.CompareOp
import com.mojang.blaze3d.systems.RenderPass
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.VertexFormat
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.Vec3
import org.joml.Vector4f
import org.pkozak.Options
import org.pkozak.PhantomShapesClient.logger
import org.pkozak.PhantomShapesClient.options
import org.pkozak.shape.Shape
import java.util.Optional
import java.util.OptionalDouble
import kotlin.math.pow

/**
 * GPU copy of a [ShapeMesh], uploaded once and drawn every frame without touching the vertices. Faces are uploaded in
 * white and tinted with the ColorModulator uniform. Lines bake the alpha of their edge count, so they are uploaded
 * again only when the outline opacity changes. Close it on the render thread.
 */
class ShapeBuffers(val mesh: ShapeMesh) : AutoCloseable {
    private val faces = RenderUtil.upload("PhantomShapes faces", PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR) {
        val q = mesh.quads
        for (v in q.indices step 3) it.addVertex(q[v], q[v + 1], q[v + 2]).setColor(1f, 1f, 1f, 1f)
    }
    private var lines: Pair<GpuBuffer, Int>? = null
    private var linesOpacity = Float.NaN

    val faceBuffer get() = faces

    /** Uploads the lines if the outline opacity changed since the last upload */
    fun lineBuffer(opacity: Float): Pair<GpuBuffer, Int>? {
        if (opacity != linesOpacity) {
            lines?.first?.close()
            linesOpacity = opacity
            // A line standing for n edges gets the alpha of n stacked layers, like when every edge was drawn
            val alphas = FloatArray(5) { 1 - (1.0 - opacity).pow(it.toDouble()).toFloat() }
            lines = RenderUtil.upload("PhantomShapes lines", PrimitiveTopology.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH) {
                val l = mesh.lines
                for (i in 0 until mesh.lineCount) {
                    val b = i * 6
                    val alpha = alphas[mesh.lineCounts[i].toInt().coerceAtMost(4)]
                    val axis = mesh.lineAxes[i].toInt()
                    val nx = if (axis == 0) 1f else 0f
                    val ny = if (axis == 1) 1f else 0f
                    val nz = if (axis == 2) 1f else 0f
                    // LINES vertex format needs a normal (line direction) and a width on every vertex.
                    // 1px like the original DEBUG_LINES; vanilla's appropriateLineWidth (>= 2.5px) drowns out the faces
                    it.addVertex(l[b], l[b + 1], l[b + 2]).setColor(1f, 1f, 1f, alpha).setNormal(nx, ny, nz).setLineWidth(1f)
                    it.addVertex(l[b + 3], l[b + 4], l[b + 5]).setColor(1f, 1f, 1f, alpha).setNormal(nx, ny, nz).setLineWidth(1f)
                }
            }
        }
        return lines
    }

    override fun close() {
        faces?.first?.close()
        lines?.first?.close()
    }
}

class RenderUtil {
    companion object {
        // Faces are drawn twice: depth only, then color only where the depth matches. Just the surface nearest to the
        // camera gets color, one translucent layer like the original, whatever order the faces are in.
        private val FACES_DEPTH: RenderPipeline = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("phantomshapes", "pipeline/shape_faces_depth"))
                .withColorTargetState(ColorTargetState(Optional.empty(), ColorTargetState.DEFAULT.format(), ColorTargetState.WRITE_NONE))
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .withCull(true)
                .build()
        )

        private val FACES_COLOR: RenderPipeline = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("phantomshapes", "pipeline/shape_faces_color"))
                .withDepthStencilState(DepthStencilState(CompareOp.EQUAL, false))
                .withCull(true)
                .build()
        )

        init {
            // Iris draws pipelines it has no program for with the vanilla shader, which shader packs paint over. Hand
            // ours to its basic colored program, like vanilla lines. Reflection keeps Iris an optional dependency
            if (FabricLoader.getInstance().isModLoaded("iris")) runCatching {
                val api = Class.forName("net.irisshaders.iris.api.v0.IrisApi")
                val program = Class.forName("net.irisshaders.iris.api.v0.IrisProgram")
                val basic = program.getField("BASIC").get(null)
                val instance = api.getMethod("getInstance").invoke(null)
                val assign = api.getMethod("assignPipeline", RenderPipeline::class.java, program)
                assign.invoke(instance, FACES_DEPTH, basic)
                assign.invoke(instance, FACES_COLOR, basic)
            }.onFailure { logger.warn("Could not register shape pipelines with Iris", it) }
        }

        /** Builds vertices with the vanilla builder (it knows each format's layout) and uploads them to the GPU */
        fun upload(label: String, topology: PrimitiveTopology, format: VertexFormat, fill: (BufferBuilder) -> Unit): Pair<GpuBuffer, Int>? {
            ByteBufferBuilder(1 shl 16).use { bytes ->
                val builder = BufferBuilder(bytes, topology, format)
                fill(builder)
                builder.build()?.use { mesh ->
                    val buffer = RenderSystem.getDevice().createBuffer({ label }, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer())
                    return buffer to mesh.drawState().indexCount()
                }
            }
            return null
        }

        private class Draw(
            val pipeline: RenderPipeline,
            val transform: GpuBufferSlice,
            val vertices: GpuBuffer,
            val topology: PrimitiveTopology,
            val indexCount: Int
        )

        // Copy of the scene depth, put back after each shape so shapes never hide one another and the scene depth stays
        // clean for whatever is drawn after us. Restoring the main depth (rather than drawing into a copy) also works
        // under Iris, which draws its programs against the main depth whatever depth the pass names
        private var sceneDepth: TextureTarget? = null

        /** Draws the shapes, in list order, over the main target */
        fun drawShapes(shapes: List<Pair<Shape, ShapeBuffers>>, camera: Vec3) {
            // Uploads and uniform writes are not allowed inside a render pass, so prepare every draw first
            val perShape = mutableListOf<List<Draw>>()
            for ((shape, buffers) in shapes) {
                val draws = mutableListOf<Draw>()
                perShape += draws
                val modelView = RenderSystem.getModelViewMatrixCopy()
                    .translate((shape.pos.x - camera.x).toFloat(), (shape.pos.y - camera.y).toFloat(), (shape.pos.z - camera.z).toFloat())
                val red = shape.color.red / 255f
                val green = shape.color.green / 255f
                val blue = shape.color.blue / 255f

                val faces = buffers.faceBuffer
                if (options.drawMode != Options.DrawMode.EDGES && options.fillOpacity > 0 && faces != null) {
                    val transform = RenderSystem.getDynamicUniforms().writeTransform(modelView, Vector4f(red, green, blue, options.fillOpacity))
                    draws += Draw(FACES_DEPTH, transform, faces.first, PrimitiveTopology.QUADS, faces.second)
                    draws += Draw(FACES_COLOR, transform, faces.first, PrimitiveTopology.QUADS, faces.second)
                }

                if (options.drawMode != Options.DrawMode.FACES && options.outlineOpacity > 0) {
                    val lines = buffers.lineBuffer(options.outlineOpacity) ?: continue
                    val transform = RenderSystem.getDynamicUniforms().writeTransform(modelView, Vector4f(red, green, blue, 1f))
                    draws += Draw(RenderPipelines.LINES, transform, lines.first, PrimitiveTopology.LINES, lines.second)
                }
            }
            val all = perShape.flatten()
            if (all.isEmpty()) return
            // Grow the shared index buffers now: growing replaces the buffer, which can't happen mid-pass
            for ((topology, group) in all.groupBy { it.topology }) {
                RenderSystem.getSequentialBuffer(topology).getBuffer(group.maxOf { it.indexCount })
            }

            val target = Minecraft.getInstance().gameRenderer.mainRenderTarget()
            val saved = sceneDepth ?: TextureTarget("PhantomShapes depth", target.width, target.height, true, GpuFormat.RGBA8_UNORM)
                .also { sceneDepth = it }
            if (saved.width != target.width || saved.height != target.height) saved.resize(target.width, target.height)
            saved.copyDepthFrom(target)

            for (draws in perShape) {
                if (draws.isEmpty()) continue
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "PhantomShapes" }, target.colorTextureView!!, Optional.empty(), target.depthTextureView, OptionalDouble.empty()
                ).use { pass -> draws.forEach { draw(pass, it) } }
                target.copyDepthFrom(saved)
            }
        }

        private fun draw(pass: RenderPass, draw: Draw) {
            pass.setPipeline(draw.pipeline)
            RenderSystem.bindDefaultUniforms(pass)
            pass.setUniform("DynamicTransforms", draw.transform)
            pass.setVertexBuffer(0, draw.vertices.slice())
            val indices = RenderSystem.getSequentialBuffer(draw.topology)
            pass.setIndexBuffer(indices.getBuffer(draw.indexCount), indices.type())
            pass.drawIndexed(draw.indexCount, 1, 0, 0, 0)
        }
    }
}
