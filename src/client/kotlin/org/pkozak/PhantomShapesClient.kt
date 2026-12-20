package org.pkozak

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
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
import net.minecraft.world.phys.Vec3
import org.lwjgl.glfw.GLFW
import org.pkozak.screen.ShapesScreen
import org.pkozak.shape.Shape
import org.pkozak.util.RenderUtil
import org.pkozak.util.SavedDataManager
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import kotlin.math.abs


object PhantomShapesClient : ClientModInitializer {
    private val client: Minecraft = Minecraft.getInstance()
    val logger: Logger = LoggerFactory.getLogger("phantomshapes")
    val options = Options()

    private var loaded = false
    var overwriteProtection = false

    private var shapes = mutableListOf<Shape>()
    private var shapeBlockCache = mutableMapOf<String, List<Vec3>>()

    private const val POSITION_THRESHOLD: Double = 0.04 // Minimum distance change to trigger re-sort
    private const val ROTATION_THRESHOLD: Double = 0.5 // Minimum rotation angle change to trigger re-sort

    private var lastCameraPosition: Vec3? = null
    private var lastCameraYaw = 0f
    private var lastCameraPitch = 0f
    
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
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            if (!options.renderShapes) return@register

            val camera = context.levelState().cameraRenderState

            if (options.drawMode != Options.DrawMode.EDGES && needsResort(camera.pos, camera.yRot, camera.xRot)) {
                // Sort shapes from farthest to nearest to ensure correct rendering order to retain correct transparency
                // when looking through multiple shapes
                shapes.sortWith { shape1, shape2 ->
                    val dist1: Double = shape1.pos.distanceTo(camera.pos)
                    val dist2: Double = shape2.pos.distanceTo(camera.pos)
                    dist2.compareTo(dist1)
                }

                val frustum = camera.cullFrustum
                for (shape in shapes) {
                    val distance = shape.pos.distanceTo(camera.pos)
                    val renderDistance = Minecraft.getInstance().options.renderDistance().get() * 16

                    // Skip rendering if the shape is disabled or too far away
                    if (!shape.enabled || distance > renderDistance) continue

                    // Check if the shape is visible in the frustum
                    if (!frustum.isVisible(shape.getBoundingBox())) continue
                    shape.shouldReorder = true
                }
            }

            for (shape in shapes) {
                val distance = shape.pos.distanceTo(camera.pos)
                val renderDistance = Minecraft.getInstance().options.renderDistance().get() * 16

                // Skip rendering if the shape is disabled or too far away
                if (!shape.enabled || distance > renderDistance) continue
                renderShape(context, shape)
            }

            updateLastCameraState(camera.pos, camera.yRot, camera.xRot)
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
            shapeBlockCache.clear()
            overwriteProtection = false
            loaded = false
        })

        ClientPlayConnectionEvents.DISCONNECT.register(ClientPlayConnectionEvents.Disconnect { _, _ ->
            logger.info("Disconnected from server, clearing shapes and buffers")
            shapes.clear()
            shapeBlockCache.clear()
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

    private fun renderShape(context: LevelRenderContext, shape: Shape) {
        val camera = context.levelState().cameraRenderState

        // If the shape is not in the cache or a rerender is requested, generate the blocks
        val blocks: List<Vec3> = (if (shape.shouldRerender || !shapeBlockCache.containsKey(shape.name)) {
                var blockList = shape.generateTransformedBlocks().toList()

                // No need for this to happen while reordering, only way for this to change is a block placement/breakage
                // Such events trigger a re-render
                if (!options.drawOnBlocks) {
                    blockList = blockList.filter { block ->
                        val blockPos = BlockPos(block.x.toInt(), block.y.toInt(), block.z.toInt())
                        val blockState = client.level?.getBlockState(blockPos) ?: return@filter false
                        blockState.isAir || blockState.canBeReplaced()
                    }
                }

                shapeBlockCache[shape.name] = blockList
                blockList
            } else {
                shapeBlockCache[shape.name]!!
            }).sortedBy { it.distanceToSqr(camera.pos) } // Sort the blocks by distance to the camera

        shape.blockAmount = blocks.size
        val poseStack = context.poseStack()
        poseStack.pushPose()
        poseStack.translate(shape.pos.subtract(camera.pos))

        // Submit outlines for each block
        if (options.drawMode != Options.DrawMode.FACES) {
            RenderUtil.submitShape(
                context.submitNodeCollector(), poseStack, Options.DrawMode.EDGES, blocks, shape
            )
        }

        // Submit faces for each block
        if (options.drawMode != Options.DrawMode.EDGES) {
            RenderUtil.submitShape(
                context.submitNodeCollector(), poseStack, Options.DrawMode.FACES, blocks, shape
            )
        }

        poseStack.popPose()
        shape.shouldRerender = false
        shape.shouldReorder = false
    }

    private fun needsResort(currentPos: Vec3, currentYaw: Float, currentPitch: Float): Boolean {
        if (lastCameraPosition == null) {
            updateLastCameraState(currentPos, currentYaw, currentPitch)
            return false
        }
        val distanceMoved = currentPos.distanceTo(lastCameraPosition!!)
        val yawChange = abs((currentYaw - lastCameraYaw).toDouble()).toFloat()
        val pitchChange = abs((currentPitch - lastCameraPitch).toDouble()).toFloat()

        return distanceMoved > POSITION_THRESHOLD || yawChange > ROTATION_THRESHOLD || pitchChange > ROTATION_THRESHOLD
    }

    private fun updateLastCameraState(position: Vec3, yaw: Float, pitch: Float) {
        this.lastCameraPosition = position
        this.lastCameraYaw = yaw
        this.lastCameraPitch = pitch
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
        shapeBlockCache.keys.removeIf { it !in shapeNames }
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