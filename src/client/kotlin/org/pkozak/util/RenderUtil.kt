package org.pkozak.util

import com.mojang.blaze3d.pipeline.DepthStencilState
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import org.pkozak.Options
import org.pkozak.PhantomShapesClient.options
import org.pkozak.shape.Shape
import kotlin.math.pow

class RenderUtil {
    companion object {
        // Same as vanilla debug quads, but with depth writes and back-face culling like the pre-26.x renderer.
        // Blocks are submitted nearest first, so the front layer hides the ones behind it instead of all
        // translucent layers stacking into a solid color. No sortOnUpload: it would undo that order.
        private val SHAPE_FACES: RenderType = RenderType.create(
            "phantomshapes_faces",
            RenderSetup.builder(
                RenderPipelines.register(
                    RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("phantomshapes", "pipeline/shape_faces"))
                        .withDepthStencilState(DepthStencilState.DEFAULT)
                        .withCull(true)
                        .build()
                )
            ).createRenderSetup()
        )

        /** Submits the cached shape geometry using the current level render collector. */
        fun submitShape(submitNodeCollector: SubmitNodeCollector, poseStack: PoseStack, mesh: ShapeMesh, shape: Shape) {
            val red = shape.color.red.toFloat() / 255
            val green = shape.color.green.toFloat() / 255
            val blue = shape.color.blue.toFloat() / 255

            if (options.drawMode != Options.DrawMode.FACES && mesh.lineCount > 0) {
                // A line standing for n edges gets the alpha of n stacked layers, like when every edge was drawn
                val alphas = FloatArray(5) { 1 - (1.0 - options.outlineOpacity).pow(it.toDouble()).toFloat() }
                submitNodeCollector.submitCustomGeometry(poseStack, RenderTypes.lines()) { pose, buffer ->
                    val lines = mesh.lines
                    for (i in 0 until mesh.lineCount) {
                        val b = i * 6
                        val alpha = alphas[mesh.lineCounts[i].toInt().coerceAtMost(4)]
                        val axis = mesh.lineAxes[i].toInt()
                        val nx = if (axis == 0) 1f else 0f
                        val ny = if (axis == 1) 1f else 0f
                        val nz = if (axis == 2) 1f else 0f
                        // LINES vertex format needs a normal (line direction) and a width on every vertex.
                        // 1px like the original DEBUG_LINES; vanilla's appropriateLineWidth (>= 2.5px) drowns out the faces
                        buffer.addVertex(pose, lines[b], lines[b + 1], lines[b + 2]).setColor(red, green, blue, alpha)
                            .setNormal(pose, nx, ny, nz).setLineWidth(1f)
                        buffer.addVertex(pose, lines[b + 3], lines[b + 4], lines[b + 5]).setColor(red, green, blue, alpha)
                            .setNormal(pose, nx, ny, nz).setLineWidth(1f)
                    }
                }
            }

            if (options.drawMode != Options.DrawMode.EDGES && mesh.quadCount > 0) {
                val alpha = options.fillOpacity
                submitNodeCollector.submitCustomGeometry(poseStack, SHAPE_FACES) { pose, buffer ->
                    val matrix = pose.pose()
                    val quads = mesh.quads
                    for (i in mesh.order) {
                        val b = i * 12
                        for (v in b until b + 12 step 3) {
                            buffer.addVertex(matrix, quads[v], quads[v + 1], quads[v + 2]).setColor(red, green, blue, alpha)
                        }
                    }
                }
            }
        }
    }
}
