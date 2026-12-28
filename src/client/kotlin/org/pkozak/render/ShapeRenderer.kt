package org.pkozak.render

import net.minecraft.client.gl.VertexBuffer
import net.minecraft.client.render.Tessellator
import net.minecraft.client.render.VertexFormat.DrawMode
import net.minecraft.client.render.VertexFormats
import org.joml.Matrix4f
import org.pkozak.PhantomShapesClient.options
import org.pkozak.shape.Shape
import java.awt.Color

class ShapeRenderer {
    companion object {
        private val identity = Matrix4f()

        fun uploadFaces(tessellator: Tessellator, mesh: ShapeMesh, color: Color, vertexBuffer: VertexBuffer) {
            require(mesh.faceVertices.isNotEmpty()) {
                "Cannot draw quads from an empty mesh."
            }

            require(mesh.faceVertices.size % 12 == 0) {
                "Uneven amount of vertices. Cannot form every face."
            }

            val buffer = tessellator.begin(DrawMode.QUADS, VertexFormats.POSITION_COLOR)

            val red = color.red.toFloat() / 255
            val green = color.green.toFloat() / 255
            val blue = color.blue.toFloat() / 255

            for (i in 0 until mesh.faceVertices.size step 3) {
                buffer.vertex(identity, mesh.faceVertices[i], mesh.faceVertices[i + 1], mesh.faceVertices[i + 2])
                    .color(red, green, blue, options.fillOpacity)
            }

            vertexBuffer.bind()
            vertexBuffer.upload(buffer.end())
            VertexBuffer.unbind()
        }

        fun uploadEdges(tessellator: Tessellator, mesh: ShapeMesh, color: Color, vertexBuffer: VertexBuffer) {
            require(mesh.edgeVertices.isNotEmpty()) {
                "Cannot draw edges from an empty mesh."
            }

            require(mesh.edgeVertices.size % 6 == 0) {
                "Uneven amount of vertices. Cannot form every edge."
            }

            val buffer = tessellator.begin(DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR)

            val red = color.red.toFloat() / 255
            val green = color.green.toFloat() / 255
            val blue = color.blue.toFloat() / 255

            for (i in 0 until mesh.edgeVertices.size step 3) {
                buffer.vertex(identity, mesh.edgeVertices[i], mesh.edgeVertices[i + 1], mesh.edgeVertices[i + 2])
                    .color(red, green, blue, options.outlineOpacity)
            }

            vertexBuffer.bind()
            vertexBuffer.upload(buffer.end())
            VertexBuffer.unbind()
        }
    }
}
