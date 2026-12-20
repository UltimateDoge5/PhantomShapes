package org.pkozak.util

import com.mojang.blaze3d.pipeline.DepthStencilState
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4fc
import org.pkozak.Options
import org.pkozak.PhantomShapesClient.logger
import org.pkozak.PhantomShapesClient.options
import org.pkozak.shape.Shape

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

        /** Submits the shape geometry using the current level render collector. */
        fun submitShape(
            submitNodeCollector: SubmitNodeCollector,
            poseStack: PoseStack,
            drawMode: Options.DrawMode,
            blocks: List<Vec3>,
            shape: Shape
        ) {
            require(drawMode == Options.DrawMode.EDGES || drawMode == Options.DrawMode.FACES) {
                "drawMode parameter must be either EDGES or FACES"
            }

            if (blocks.isEmpty()) {
                logger.debug("Shape ${shape.name} passed no blocks to render")
                return
            }

            val red = shape.color.red.toFloat() / 255
            val green = shape.color.green.toFloat() / 255
            val blue = shape.color.blue.toFloat() / 255

            val renderType = if (drawMode == Options.DrawMode.EDGES) {
                RenderTypes.lines()
            } else {
                SHAPE_FACES
            }

            // 1px like the original DEBUG_LINES; vanilla's appropriateLineWidth (>= 2.5px) drowns out the faces
            val lineWidth = 1f

            submitNodeCollector.submitCustomGeometry(poseStack, renderType) { pose, buffer ->
                for (block in blocks) {
                    val start = block.subtract(shape.pos)
                    val end = start.add(1.0, 1.0, 1.0)

                    // Calculate the block center
                    val centerX = (start.x + end.x) / 2.0
                    val centerY = (start.y + end.y) / 2.0
                    val centerZ = (start.z + end.z) / 2.0

                    // Adjust start and end points based on blockSize
                    val halfSize = 0.5 * options.blockSize
                    val x1 = (centerX - halfSize).toFloat()
                    val y1 = (centerY - halfSize).toFloat()
                    val z1 = (centerZ - halfSize).toFloat()
                    val x2 = (centerX + halfSize).toFloat()
                    val y2 = (centerY + halfSize).toFloat()
                    val z2 = (centerZ + halfSize).toFloat()

                    if (drawMode == Options.DrawMode.EDGES) {
                        buildOutline(
                            buffer, pose, red, green, blue, options.outlineOpacity, lineWidth, x1, y1, z1, x2, y2, z2
                        )
                    } else {
                        buildQuad(
                            buffer, pose.pose(), red, green, blue, options.fillOpacity, x1, y1, z1, x2, y2, z2
                        )
                    }
                }
            }
        }

        private fun buildQuad(
            buffer: VertexConsumer,
            matrix: Matrix4fc,
            red: Float,
            green: Float,
            blue: Float,
            alpha: Float,
            x1: Float,
            y1: Float,
            z1: Float,
            x2: Float,
            y2: Float,
            z2: Float
        ) {
            buffer.addVertex(matrix, x1, y2, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y2, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(matrix, x1, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y2, z2).setColor(red, green, blue, alpha)

            buffer.addVertex(matrix, x2, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y2, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(matrix, x2, y2, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y2, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(matrix, x1, y2, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y2, z2).setColor(red, green, blue, alpha)

            buffer.addVertex(matrix, x1, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x2, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(matrix, x1, y1, z2).setColor(red, green, blue, alpha)
        }

        private fun buildOutline(
            buffer: VertexConsumer,
            pose: PoseStack.Pose,
            red: Float,
            green: Float,
            blue: Float,
            alpha: Float,
            lineWidth: Float,
            x1: Float,
            y1: Float,
            z1: Float,
            x2: Float,
            y2: Float,
            z2: Float
        ) {
            // LINES vertex format needs a normal (line direction) and a width on every vertex
            fun line(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, nx: Float, ny: Float, nz: Float) {
                buffer.addVertex(pose, ax, ay, az).setColor(red, green, blue, alpha).setNormal(pose, nx, ny, nz)
                    .setLineWidth(lineWidth)
                buffer.addVertex(pose, bx, by, bz).setColor(red, green, blue, alpha).setNormal(pose, nx, ny, nz)
                    .setLineWidth(lineWidth)
            }

            // Bottom
            line(x1, y1, z1, x1, y1, z2, 0f, 0f, 1f)
            line(x1, y1, z2, x2, y1, z2, 1f, 0f, 0f)
            line(x2, y1, z2, x2, y1, z1, 0f, 0f, -1f)
            line(x2, y1, z1, x1, y1, z1, -1f, 0f, 0f)

            // Top
            line(x1, y2, z1, x1, y2, z2, 0f, 0f, 1f)
            line(x1, y2, z2, x2, y2, z2, 1f, 0f, 0f)
            line(x2, y2, z2, x2, y2, z1, 0f, 0f, -1f)
            line(x2, y2, z1, x1, y2, z1, -1f, 0f, 0f)

            // Vertical edges
            line(x1, y1, z1, x1, y2, z1, 0f, 1f, 0f)
            line(x2, y1, z1, x2, y2, z1, 0f, 1f, 0f)
            line(x2, y1, z2, x2, y2, z2, 0f, 1f, 0f)
            line(x1, y1, z2, x1, y2, z2, 0f, 1f, 0f)
        }
    }
}
