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
import org.pkozak.render.ShapeCache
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
    private var shapeCache = HashMap<Shape, ShapeCache>()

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

    fun invalidateGeometry(shape: Shape) {
        shapeCache[shape]?.markGeometryDirty()
    }

    fun invalidateBuffers(shape: Shape) {
        shapeCache[shape]?.markBuffersDirty()
    }

    fun getBlockAmount(shape: Shape): Int {
        return shapeCache[shape]?.blockAmount(options.drawOnBlocks) ?: -1
    }

    fun removeShape(shape: Shape) {
        shapeCache.remove(shape)?.closeBuffers()
        shapes.remove(shape)
    }

    fun replaceShape(oldShape: Shape, newShape: Shape) {
        val index = shapes.indexOf(oldShape)
        if (index >= 0) {
            shapes[index] = newShape
        }
        shapeCache.remove(oldShape)?.closeBuffers()
    }

    override fun onInitializeClient() {
        options.onOptionChanged = { change ->
            when (change) {
                Options.OptionChange.DRAW_ON_BLOCKS -> shapeCache.values.forEach {
                    it.refreshVisibility(client, options.drawOnBlocks)
                }

                Options.OptionChange.BLOCK_SIZE -> shapeCache.values.forEach {
                    it.markMeshDirty()
                }

                Options.OptionChange.DRAW_MODE,
                Options.OptionChange.OPACITY -> shapeCache.values.forEach {
                    it.markBuffersDirty()
                }
            }
        }

        WorldRenderEvents.END.register { context ->
            if (!options.renderShapes) return@register

            val camera = context.camera()
            val frustum = context.frustum()
            val renderDistance = MinecraftClient.getInstance().options.viewDistance.value * 16

            // Sort shapes from farthest to nearest to ensure correct rendering order to retain correct transparency if multiple shapes are in view
            shapes.sortByDescending { it.pos.squaredDistanceTo(camera.pos) }

            for (shape in shapes) {
                if (!shape.enabled) continue

                // Skip rendering if the shape is disabled or too far away
                val bounds = shapeCache.getOrPut(shape) { ShapeCache() }.getBoundingBox()
                if (bounds !== null) {
                    // Get the distance between the nearest block of the shape to the camera
                    val dx = maxOf(bounds.minX - camera.pos.x, 0.0, camera.pos.x - bounds.maxX)
                    val dy = maxOf(bounds.minY - camera.pos.y, 0.0, camera.pos.y - bounds.maxY)
                    val dz = maxOf(bounds.minZ - camera.pos.z, 0.0, camera.pos.z - bounds.maxZ)
                    if (dx * dx + dy * dy + dz * dz >= renderDistance * renderDistance) continue
                }

                // If the shape is not clearly in the players view, skip
                if (bounds != null && frustum != null && !frustum.isVisible(bounds)) continue

                // If the built shape has nothing to render, skip
                if (!buildShape(shape)) continue
                drawShape(context, shape)
            }
        }

        // Listen for block break events to update rendered shape blocks
        ClientPlayerBlockBreakEvents.AFTER.register { _, _, blockPos, _ ->
            if (!options.renderShapes || options.drawOnBlocks) return@register
            for (cache in shapeCache.values) {
                cache.checkVisibility(client, blockPos)
            }
        }

        // Listen for block place events to update rendered shape blocks
        UseBlockCallback.EVENT.register { _, _, _, hitResult ->
            if (!options.renderShapes || options.drawOnBlocks) return@register ActionResult.PASS
            for (cache in shapeCache.values) {
                cache.checkVisibility(client, hitResult.blockPos)
            }

            return@register ActionResult.PASS
        }

        // Load shapes from file when the world is loaded
        ServerWorldEvents.LOAD.register(ServerWorldEvents.Load { _, _ -> loadShapes() })
        ClientPlayConnectionEvents.JOIN.register(ClientPlayConnectionEvents.Join { _, _, _ -> loadShapes() })

        ServerWorldEvents.UNLOAD.register(ServerWorldEvents.Unload { _, _ ->
            logger.info("Unloading shapes and buffers")
            client.execute { clearCache() }
            shapes.clear()
            overwriteProtection = false
            loaded = false
        })

        ClientPlayConnectionEvents.DISCONNECT.register(ClientPlayConnectionEvents.Disconnect { _, _ ->
            logger.info("Disconnected from server, clearing shapes and buffers")
            clearCache()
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

    private fun buildShape(shape: Shape): Boolean {
        val tessellator = Tessellator.getInstance()
        val cache = shapeCache.getOrPut(shape) { ShapeCache() }

        if (cache.needsGeometry) {
            val blockSet = shape.generateTransformedBlocks().map { vec3d ->
                BlockPos(vec3d.x.roundToInt(), vec3d.y.roundToInt(), vec3d.z.roundToInt())
            }.toSet()
            cache.setBlocks(blockSet, client, options.drawOnBlocks)
        }

        // The mesh will be empty, so skip for clarity. Buffer builders throw if provided no vertex positions.
        if (cache.getBlocks(options.drawOnBlocks).isEmpty()) return false

        if (cache.needsMesh) {
            val origin = BlockPos(shape.pos.x.roundToInt(), shape.pos.y.roundToInt(), shape.pos.z.roundToInt())
            val blocks = cache.getBlocks(options.drawOnBlocks).toHashSet()

            cache.updateMesh(ShapeMesh.build(origin, blocks, options.blockSize))
        }

        // If we had any blocks, there will be always something to draw
        if (cache.needsBuffers) {
            if (options.drawMode != Options.DrawMode.FACES)
                ShapeRenderer.uploadEdges(tessellator, cache.mesh!!, shape.color, cache.edgeBuffer)

            if (options.drawMode != Options.DrawMode.EDGES)
                ShapeRenderer.uploadFaces(tessellator, cache.mesh!!, shape.color, cache.faceBuffer)

            cache.markBuffersUploaded()
        }
        return true
    }

    private fun drawShape(context: WorldRenderContext, shape: Shape) {
        val camera = context.camera()
        val cache = shapeCache[shape]!! // A `buildShape()` must have taken place before a draw call

        val modelView = MatrixStack().apply {
            multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.pitch))
            multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.yaw + 180.0f))
            translate(shape.pos.x - camera.pos.x, shape.pos.y - camera.pos.y, shape.pos.z - camera.pos.z)
        }.peek().positionMatrix

        RenderSystem.enableCull()
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR)

        if (options.drawMode != Options.DrawMode.EDGES) {
            cache.faceBuffer.bind()

            RenderSystem.enableDepthTest()
            RenderSystem.depthFunc(GL11.GL_LEQUAL)
            RenderSystem.depthMask(true)
            RenderSystem.disableBlend()
            RenderSystem.colorMask(false, false, false, false)

            // Draw the depth test first
            cache.faceBuffer.draw(modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader())

            RenderSystem.colorMask(true, true, true, true)
            RenderSystem.enableBlend()
            RenderSystem.depthMask(false)
            RenderSystem.depthFunc(GL11.GL_EQUAL)

            // Draw the color part of the shape
            cache.faceBuffer.draw(modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader())

            RenderSystem.depthMask(true)
            RenderSystem.depthFunc(GL11.GL_LEQUAL)

            VertexBuffer.unbind()
        }

        if (options.drawMode != Options.DrawMode.FACES) {
            cache.edgeBuffer.bind()

            RenderSystem.enableDepthTest()
            RenderSystem.enableBlend()
            RenderSystem.depthMask(true)
            RenderSystem.depthFunc(GL11.GL_LEQUAL)

            cache.edgeBuffer.draw(modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader())
            VertexBuffer.unbind()
        }

        RenderSystem.colorMask(true, true, true, true)
        RenderSystem.depthMask(true)
        RenderSystem.depthFunc(GL11.GL_LEQUAL)
        RenderSystem.disableBlend()
        RenderSystem.disableDepthTest()
        RenderSystem.disableCull()
    }

    fun clearCache() {
        for (cache in shapeCache.values) {
            cache.closeBuffers()
        }
        shapeCache.clear()
    }

    fun rerenderAllShapes() {
        if (client.world == null) return
        for (cache in shapeCache.values) {
            cache.markGeometryDirty()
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

        loaded = true
    }
}
