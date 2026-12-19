package org.pkozak.util

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4fc
import org.pkozak.Options
import org.pkozak.PhantomShapesClient.logger
import org.pkozak.PhantomShapesClient.options
import org.pkozak.shape.Shape

class RenderUtil {
    companion object {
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
                RenderTypes.debugQuads()
            }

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
                            buffer, pose.pose(), red, green, blue, options.outlineOpacity, x1, y1, z1, x2, y2, z2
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
            rotatedMatrix: Matrix4fc,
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
            buffer.addVertex(rotatedMatrix, x1, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y1, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(rotatedMatrix, x1, y2, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y2, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y2, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y2, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y2, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(rotatedMatrix, x1, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y2, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(rotatedMatrix, x2, y1, z1).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y2, z1).setColor(red, green, blue, alpha)

            buffer.addVertex(rotatedMatrix, x2, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x2, y2, z2).setColor(red, green, blue, alpha)

            buffer.addVertex(rotatedMatrix, x1, y1, z2).setColor(red, green, blue, alpha)
            buffer.addVertex(rotatedMatrix, x1, y2, z2).setColor(red, green, blue, alpha)
        }
    }
}
