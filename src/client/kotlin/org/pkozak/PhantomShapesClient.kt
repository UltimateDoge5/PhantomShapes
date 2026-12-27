package org.pkozak

import com.mojang.blaze3d.systems.RenderSystem
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gl.GlUsage
import net.minecraft.client.gl.ShaderProgramKeys
import net.minecraft.client.gl.VertexBuffer
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.render.Tessellator
import net.minecraft.client.util.InputUtil
import net.minecraft.client.util.math.MatrixStack
import net.minecraft.text.Text
import net.minecraft.util.ActionResult
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.RotationAxis
import org.lwjgl.glfw.GLFW
import org.lwjgl.opengl.GL11
import org.pkozak.render.ShapeMesh
import org.pkozak.render.ShapeRenderer
import org.pkozak.screen.ShapesScreen
import org.pkozak.shape.Shape
import org.pkozak.util.SavedDataManager
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import kotlin.math.roundToInt


object PhantomShapesClient : ClientModInitializer {
    private val client: MinecraftClient = MinecraftClient.getInstance()
    val logger: Logger = LoggerFactory.getLogger("phantomshapes")
    val options = Options()

    private var loaded = false
    var overwriteProtection = false

    private var shapes = mutableListOf<Shape>()

    // Make two buffers, one for each draw mode
    private var quadVboMap = mutableMapOf<String, VertexBuffer>()
    private var outlineVboMap = mutableMapOf<String, VertexBuffer>()

    private var menuKeyBinding = KeyBindingHelper.registerKeyBinding(
        KeyBinding(
            "key.phantomshapes.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.phantomshapes.controls"
        )
    )

    private val toggleRenderKeyBinding = KeyBindingHelper.registerKeyBinding(
        KeyBinding(
            "key.phantomshapes.toggle_render",
            InputUtil.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "category.phantomshapes.controls"
        )
    )

    private var rerenderShapesKeyBinding = KeyBindingHelper.registerKeyBinding(
        KeyBinding(
            "key.phantomshapes.rerender_shapes",
            InputUtil.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "category.phantomshapes.controls"
        )
    )

    override fun onInitializeClient() {
        WorldRenderEvents.END.register { context ->
            if (!options.renderShapes) return@register

            val camera = context.camera()

            // Sort shapes from farthest to nearest to ensure correct rendering order to retain correct transparency if multiple shapes are in view
            shapes.sortByDescending { it.pos.squaredDistanceTo(camera.pos) }

            for (shape in shapes) {
                val distance = shape.pos.distanceTo(context.camera().pos)
                val renderDistance = MinecraftClient.getInstance().options.viewDistance.value * 16

                // Skip rendering if the shape is disabled or too far away
                if (!shape.enabled || distance > renderDistance) continue
                if (shape.shouldRerender) buildShape(shape)
                drawShape(context, shape)
            }
        }

        // Listen for block break events to update rendered shape blocks
        ClientPlayerBlockBreakEvents.AFTER.register { _, _, blockPos, _ ->
            if (!options.renderShapes || options.drawOnBlocks) return@register
            for (shape in shapes) {
                if (shape.isInRange(blockPos.x, blockPos.z)) {
                    shape.shouldRerender = true
                }
            }
        }

        // Listen for block place events to update rendered shape blocks
        UseBlockCallback.EVENT.register { _, _, _, hitResult ->
            if (!options.renderShapes || options.drawOnBlocks) return@register ActionResult.PASS
            val blockPos = hitResult.blockPos
            for (shape in shapes) {
                if (shape.isInRange(blockPos.x, blockPos.z)) {
                    shape.shouldRerender = true
                }
            }

            return@register ActionResult.PASS
        }

        // Load shapes from file when the world is loaded
        ServerWorldEvents.LOAD.register(ServerWorldEvents.Load { _, _ -> loadShapes() })
        ClientPlayConnectionEvents.JOIN.register(ClientPlayConnectionEvents.Join { _, _, _ -> loadShapes() })

        ServerWorldEvents.UNLOAD.register(ServerWorldEvents.Unload { _, _ ->
            logger.info("Unloading shapes and buffers")
            client.execute { closeAllBuffers() }
            shapes.clear()
            overwriteProtection = false
            loaded = false
        })

        ClientPlayConnectionEvents.DISCONNECT.register(ClientPlayConnectionEvents.Disconnect { _, _ ->
            logger.info("Disconnected from server, clearing shapes and buffers")
            closeAllBuffers()
            shapes.clear()
            overwriteProtection = false
            loaded = false
        })

        ClientTickEvents.END_CLIENT_TICK.register(ClientTickEvents.EndTick { client: MinecraftClient ->
            while (menuKeyBinding.wasPressed()) {
                client.setScreen(ShapesScreen(client.currentScreen, shapes))
            }

            while (toggleRenderKeyBinding.wasPressed()) {
                options.renderShapes = !options.renderShapes
                client.player?.sendMessage(
                    Text.literal(
                        if (options.renderShapes) "Shapes are now visible"
                        else "Shapes are now hidden"
                    ), true
                )
            }

            while (rerenderShapesKeyBinding.wasPressed()) {
                rerenderAllShapes()
                client.player?.sendMessage(
                    Text.literal("Re-rendered all shapes"), true
                )
            }
        })
    }

    private fun buildShape(shape: Shape) {
        val tessellator = Tessellator.getInstance()

        var blockList = shape.generateTransformedBlocks().toList()

        // No need for this to happen while reordering, the only way for this to change is a block placement/breakage
        // Such events trigger a re-render
        if (!options.drawOnBlocks) {
            blockList = blockList.filter { block ->
                val blockPos = BlockPos(block.x.roundToInt(), block.y.roundToInt(), block.z.roundToInt())
                val blockState = client.world?.getBlockState(blockPos) ?: return@filter false
                blockState.isAir || blockState.isReplaceable
            }
        }

        shape.blockAmount = blockList.size
        if (blockList.isEmpty()) {
            // TODO: Clear the buffers or mark as empty in cache
            return
        }

        val origin = BlockPos(shape.pos.x.roundToInt(), shape.pos.y.roundToInt(), shape.pos.z.roundToInt())
        val blocks = blockList.mapTo(HashSet()) { pos ->
            BlockPos(pos.x.roundToInt(), pos.y.roundToInt(), pos.z.roundToInt())
        }
        val mesh = ShapeMesh.build(origin, blocks, options.blockSize)
        logger.info("Emitted mesh for ${shape.name} with ${mesh.faceVertices.size / 12} faces and ${mesh.edgeVertices.size / 6} edges")

        // Build outlines for each block
        if (options.drawMode != Options.DrawMode.FACES) {
            val vertexBuffer = outlineVboMap[shape.name] ?: VertexBuffer(GlUsage.STATIC_WRITE).also {
                outlineVboMap[shape.name] = it
            }

            ShapeRenderer.uploadEdges(tessellator, mesh, shape.color, vertexBuffer)
        }

        if (options.drawMode != Options.DrawMode.EDGES) {
            val vertexBuffer = quadVboMap[shape.name] ?: VertexBuffer(GlUsage.STATIC_WRITE).also {
                quadVboMap[shape.name] = it
            }

            ShapeRenderer.uploadFaces(tessellator, mesh, shape.color, vertexBuffer)
        }

        shape.shouldRerender = false
    }

    private fun drawShape(context: WorldRenderContext, shape: Shape) {
        val camera = context.camera()

        val modelView = MatrixStack().apply {
            multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.pitch))
            multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.yaw + 180.0f))
            translate(shape.pos.x - camera.pos.x, shape.pos.y - camera.pos.y, shape.pos.z - camera.pos.z)
        }.peek().positionMatrix

        RenderSystem.enableCull()
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR)

        if (options.drawMode != Options.DrawMode.EDGES && quadVboMap[shape.name] != null) {
            val vbo = quadVboMap[shape.name]!!
            vbo.bind()

            RenderSystem.enableDepthTest()
            RenderSystem.depthFunc(GL11.GL_LEQUAL)
            RenderSystem.depthMask(true)
            RenderSystem.disableBlend()
            RenderSystem.colorMask(false, false, false, false)

            // Draw the depth test first
            vbo.draw(
                modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader()
            )

            RenderSystem.colorMask(true, true, true, true)
            RenderSystem.enableBlend()
            RenderSystem.depthMask(false)
            RenderSystem.depthFunc(GL11.GL_EQUAL)

            // Draw the color part of the shape
            vbo.draw(
                modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader()
            )

            RenderSystem.depthMask(true)
            RenderSystem.depthFunc(GL11.GL_LEQUAL)

            VertexBuffer.unbind()
        }

        if (options.drawMode != Options.DrawMode.FACES && outlineVboMap[shape.name] != null) {
            val outlineVbo = outlineVboMap[shape.name]!!
            outlineVbo.bind()

            RenderSystem.enableDepthTest()
            RenderSystem.enableBlend()
            RenderSystem.depthMask(true)
            RenderSystem.depthFunc(GL11.GL_LEQUAL)

            outlineVbo.draw(
                modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader()
            )
            VertexBuffer.unbind()
        }

        RenderSystem.colorMask(true, true, true, true)
        RenderSystem.depthMask(true)
        RenderSystem.depthFunc(GL11.GL_LEQUAL)
        RenderSystem.disableBlend()
        RenderSystem.disableDepthTest()
        RenderSystem.disableCull()
    }

    /** Remove buffers for shapes that no longer exist in the shape list */
    fun cleanupBuffers() {
        val shapeNames = shapes.map { it.name }.toSet()
        for (key in quadVboMap.keys.toList()) {
            if (key !in shapeNames) {
                quadVboMap.remove(key)?.takeIf { !it.isClosed }?.close()
            }
        }
        for (key in outlineVboMap.keys.toList()) {
            if (key !in shapeNames) {
                outlineVboMap.remove(key)?.takeIf { !it.isClosed }?.close()
            }
        }
    }

    /** General cleanup before the mod or a world unloads */
    private fun closeAllBuffers() {
        quadVboMap.values.forEach { if (!it.isClosed) it.close() }
        outlineVboMap.values.forEach { if (!it.isClosed) it.close() }
        quadVboMap.clear()
        outlineVboMap.clear()
    }

    fun rerenderAllShapes() {
        if (client.world == null) return
        for (shape in shapes) {
            shape.shouldRerender = true
        }
    }

    private fun loadShapes() {
        if (loaded) return
        try {
            shapes = SavedDataManager.loadShapes()
            logger.info("Loaded ${shapes.size} shapes from file")
        } catch (e: Exception) {
            logger.error("Failed to load shapes from file", e)
            logger.info("Locking the file to prevent overwriting it")
            overwriteProtection = true
        }

        for (shape in shapes) {
            shape.shouldRerender = true
        }
        loaded = true
    }
}
