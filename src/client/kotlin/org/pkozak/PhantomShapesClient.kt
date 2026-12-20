package org.pkozak

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionResult
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.AABB
import org.lwjgl.glfw.GLFW
import org.pkozak.screen.ShapesScreen
import org.pkozak.shape.Shape
import org.pkozak.util.RenderUtil
import org.pkozak.util.SavedDataManager
import org.pkozak.util.ShapeBuffers
import org.pkozak.util.ShapeMesh
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import org.slf4j.Logger
import org.slf4j.LoggerFactory


object PhantomShapesClient : ClientModInitializer {
    private val client: Minecraft = Minecraft.getInstance()
    val logger: Logger = LoggerFactory.getLogger("phantomshapes")
    val options = Options()

    private var loaded = false
    var overwriteProtection = false

    private var shapes = mutableListOf<Shape>()
    // Concurrent: the server thread clears it on world unload while the render thread reads it
    private val meshCache = ConcurrentHashMap<String, ShapeBuffers>()

    // GPU buffers may only be freed on the render thread, so replaced ones wait here for the next frame
    private val retiredBuffers = ConcurrentLinkedQueue<ShapeBuffers>()

    private val category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("phantomshapes", "controls"))

    private var menuKeyBinding = KeyMappingHelper.registerKeyMapping(
        KeyMapping(
            "key.phantomshapes.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, category
        )
    )

    private val toggleRenderKeyBinding = KeyMappingHelper.registerKeyMapping(
        KeyMapping(
            "key.phantomshapes.toggle_render",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            category
        )
    )

    private var rerenderShapesKeyBinding = KeyMappingHelper.registerKeyMapping(
        KeyMapping(
            "key.phantomshapes.rerender_shapes",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            category
        )
    )

    override fun onInitializeClient() {
        // Drawn last like the original (WorldRenderEvents.END), so water and other translucent blocks show through
        LevelRenderEvents.END_MAIN.register { context ->
            while (true) retiredBuffers.poll()?.close() ?: break
            if (!options.renderShapes) return@register

            val camera = context.levelState().cameraRenderState

            if (options.drawMode != Options.DrawMode.EDGES) {
                // Sort shapes from farthest to nearest to ensure correct rendering order to retain correct transparency
                // when looking through multiple shapes
                shapes.sortByDescending { it.pos.distanceToSqr(camera.pos) }
            }

            val renderDistance = client.options.renderDistance().get() * 16
            val visible = mutableListOf<Pair<Shape, ShapeBuffers>>()
            for (shape in shapes) {
                // Skip rendering if the shape is disabled or too far away
                if (!shape.enabled || shape.pos.distanceTo(camera.pos) > renderDistance) continue
                val buffers = shapeBuffers(shape) ?: continue

                val b = buffers.mesh.bounds
                val pos = shape.pos
                val box = AABB(pos.x + b[0], pos.y + b[1], pos.z + b[2], pos.x + b[3], pos.y + b[4], pos.z + b[5])
                if (camera.cullFrustum.isVisible(box)) visible += shape to buffers
            }
            RenderUtil.drawShapes(visible, camera.pos)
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
            if (!options.renderShapes || options.drawOnBlocks) return@register InteractionResult.PASS
            val blockPos = hitResult.blockPos
            for (shape in shapes) {
                if (shape.isInRange(blockPos.x, blockPos.z)) {
                    shape.shouldRerender = true
                }
            }

            return@register InteractionResult.PASS
        }

        // Load shapes from file when the world is loaded
        ServerLevelEvents.LOAD.register(ServerLevelEvents.Load { _, _ -> loadShapes() })
        ClientPlayConnectionEvents.JOIN.register(ClientPlayConnectionEvents.Join { _, _, _ -> loadShapes() })

        ServerLevelEvents.UNLOAD.register(ServerLevelEvents.Unload { _, _ ->
            logger.info("Unloading shapes and buffers")
            shapes.clear()
            retireAllBuffers()
            overwriteProtection = false
            loaded = false
        })

        ClientPlayConnectionEvents.DISCONNECT.register(ClientPlayConnectionEvents.Disconnect { _, _ ->
            logger.info("Disconnected from server, clearing shapes and buffers")
            shapes.clear()
            retireAllBuffers()
            overwriteProtection = false
            loaded = false
        })

        ClientTickEvents.END_CLIENT_TICK.register(ClientTickEvents.EndTick { client: Minecraft ->
            while (menuKeyBinding.consumeClick()) {
                client.gui.setScreen(ShapesScreen(client.gui.screen(), shapes))
            }

            while (toggleRenderKeyBinding.consumeClick()) {
                options.renderShapes = !options.renderShapes
                client.gui.hud.setOverlayMessage(
                    Component.literal(
                        if (options.renderShapes) "Shapes are now visible"
                        else "Shapes are now hidden"
                    ), false
                )
            }

            while (rerenderShapesKeyBinding.consumeClick()) {
                rerenderAllShapes()
                client.gui.hud.setOverlayMessage(
                    Component.literal("Re-rendered all shapes"), false
                )
            }
        })
    }

    /** The shape's GPU buffers, rebuilt when the shape changed. Null when it has no blocks to draw. */
    private fun shapeBuffers(shape: Shape): ShapeBuffers? {
        var buffers = meshCache[shape.name]
        if (shape.shouldRerender || buffers == null || buffers.mesh.blockSize != options.blockSize) {
            buffers?.let { retiredBuffers.add(it) }
            buffers = ShapeBuffers(buildMesh(shape))
            meshCache[shape.name] = buffers
            shape.shouldRerender = false
        }

        if (buffers.mesh.quadCount == 0) {
            logger.debug("Shape ${shape.name} passed no blocks to render")
            return null
        }
        return buffers
    }

    private fun buildMesh(shape: Shape): ShapeMesh {
        var blocks = shape.generateTransformedBlocks().toList()

        // Only a block placement/breakage changes this, and such events trigger a re-render
        if (!options.drawOnBlocks) {
            blocks = blocks.filter { block ->
                val blockPos = BlockPos(block.x.toInt(), block.y.toInt(), block.z.toInt())
                val blockState = client.level?.getBlockState(blockPos) ?: return@filter false
                blockState.isAir || blockState.canBeReplaced()
            }
        }
        shape.blockAmount = blocks.size

        val coords = DoubleArray(blocks.size * 3)
        blocks.forEachIndexed { i, block ->
            coords[i * 3] = block.x - shape.pos.x
            coords[i * 3 + 1] = block.y - shape.pos.y
            coords[i * 3 + 2] = block.z - shape.pos.z
        }
        return ShapeMesh.build(coords, options.blockSize)
    }

    fun rerenderAllShapes() {
        if (client.level == null) return
        for (shape in shapes) {
            shape.shouldRerender = true
        }
    }

    /** Get rid of unused buffers when shape's name got changed */
    fun cleanupBuffers() {
        val shapeNames = shapes.map { it.name }
        for (name in meshCache.keys) {
            if (name !in shapeNames) meshCache.remove(name)?.let { retiredBuffers.add(it) }
        }
    }

    private fun retireAllBuffers() {
        for (name in meshCache.keys) meshCache.remove(name)?.let { retiredBuffers.add(it) }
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