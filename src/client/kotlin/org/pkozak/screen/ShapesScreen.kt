package org.pkozak.screen

import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.*
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.CommonComponents
import net.minecraft.util.CommonColors
import net.minecraft.client.gui.layouts.GridLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.util.ARGB
import org.joml.Vector4i
import org.pkozak.PhantomShapesClient
import org.pkozak.shape.Shape
import org.pkozak.ui.ColorSquare
import org.pkozak.ui.IconButton
import org.pkozak.ui.Icons
import org.pkozak.util.SavedDataManager
import java.awt.Color

class ShapesScreen(private val parent: Screen?, internal val shapes: MutableList<Shape>) :
    Screen(Component.literal("Shapes manager")) {
    private var addShapeBtn: Button? = null
    private var closeBtn: Button? = null
    private var grid: GridLayout = GridLayout().columnSpacing(10).rowSpacing(8)
    private var adder = grid.createRowHelper(8)
    private var rowsBgCords = listOf<Vector4i>()

    override fun init() {
        initGrid()

        addShapeBtn =
            Button.builder(Component.literal("New shape")) { client?.setScreen(ShapeEditorScreen(this, null)) }
                .bounds(width / 2 - 205, height - 40, 200, 20)
                .tooltip(Tooltip.create(Component.literal("Create a new phantom shape"))).build()
        closeBtn =
            Button.builder(CommonComponents.GUI_DONE) { close() }.bounds(width / 2 + 5, height - 40, 200, 20).build()

        val settingsBtn = Button.Builder(Component.literal("Settings")) {
            client?.setScreen(SettingsScreen.generateScreen(this))
        }
            .tooltip(Tooltip.create(Component.literal("Settings of the mod")))
            .bounds(width - 85, 5, 80, 20)
            .build()

        addDrawableChild(addShapeBtn)
        addDrawableChild(closeBtn)
        addDrawableChild(settingsBtn)
    }

    // We need to reset the grid if we want to refresh it since we can't remove rows from it
    private fun initGrid() {
        // First, remove all children from the previous grid
        grid.forEachChild {
            remove(it)
        }

        rowsBgCords = listOf()

        // Then, create a new grid
        grid = GridLayout().columnSpacing(10).rowSpacing(6)

        // Add the header row
        adder = grid.createRowHelper(8)
        adder.addChild(TextWidget(Component.literal(""), this.textRenderer)) // We need an empty space for the visibility toggle
        adder.addChild(TextWidget(Component.literal("Name"), this.textRenderer))
        adder.addChild(TextWidget(Component.literal("Type"), this.textRenderer))
        adder.addChild(TextWidget(Component.literal("Color"), this.textRenderer))
        adder.addChild(TextWidget(Component.literal("Position"), this.textRenderer))
        adder.addChild(TextWidget(Component.literal("Blocks"), this.textRenderer))
        adder.addChild(TextWidget(Component.literal("Actions"), this.textRenderer), 2)

        // Add all shapes to the grid
        shapes.forEach { addShapeRow(it) }
        grid.refreshPositions()
        SimplePositioningWidget.setPos(this.grid, 0, 40, this.width, this.height, 0.5f, 0f)

        var i = 0
        var x1 = 0
        var y1 = 0
        var x2 = 0
        var y2 = 0
        grid.forEachChild { child ->
            // Skip the header row from the background drawing
            if (i < 7) {
                i++
                addDrawableChild(child)
                return@forEachChild
            }
            if (i == 7) {
                x1 = child.x
            }
            if (child.y > y1) {
                y1 = child.y
            }
            if (child.width + child.x > x2) {
                x2 = child.x + child.width
            }
            if (child.height + child.y > y2) {
                y2 = child.y + child.height
            }

            // For every new row
            if (i % 7 == 0 && i > 7) {
                // Add the coordinates of the previous row to the list for background drawing
                // Change values by +/- 2 to add some padding
                rowsBgCords += Vector4i(x1 - 2, y1 - 2, x2 + 2, y2)
                // x1 and x2 is the same for every row, so we don't need to reset it
                y1 = 0
                y2 = 0
            }
            addDrawableChild(child)
            i++
        }
    }

    private fun addShapeRow(shape: Shape) {
        val icon = if (shape.enabled) Icons.VISIBLE_ICON else Icons.INVISIBLE_ICON
        val toggleButton = IconButton.Builder {
            shape.toggleVisibility()
            it.icon = if (shape.enabled) Icons.VISIBLE_ICON else Icons.INVISIBLE_ICON
        }.size(24, 20).tooltip(Tooltip.create(Component.literal("Toggle visibility"))).icon(icon).build()
        adder.addChild(toggleButton)

        val nameWidget = TextWidget(Component.literal(shape.name), this.textRenderer)
        nameWidget.height = 22 // We need to set the height manually, otherwise the text will be not centered vertically
        adder.addChild(nameWidget)

        adder.addChild(IconWidget.create(18, 18, shape.getIcon()))
        adder.addChild(ColorSquare(shape.color))

        val posWidget = TextWidget(Component.literal("${shape.pos.x}, ${shape.pos.y}, ${shape.pos.z}"), this.textRenderer)
        posWidget.height = 22
        adder.addChild(posWidget)

        val blockAmount = if (shape.blockAmount == -1) "Unknown" else shape.blockAmount.toString()
        val blockAmountWidget = TextWidget(Component.literal(blockAmount), this.textRenderer)
        blockAmountWidget.height = 22
        adder.addChild(blockAmountWidget)

        adder.addChild(Button.builder(Component.literal("Edit")) {
            client?.setScreen(ShapeEditorScreen(this, shape))
        }.size(50, 20).build())

        adder.addChild(Button.builder(Component.literal("Delete").withColor(CommonColors.SOFT_RED)) {
            removeShape(shape)
        }.size(50, 20).build())
    }

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        super.render(context, mouseX, mouseY, delta)
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 20, Color.WHITE.rgb)

        for (i in rowsBgCords.indices) {
            if (i % 2 == 0) {
                context.fill(
                    rowsBgCords[i].x,
                    rowsBgCords[i].y,
                    rowsBgCords[i].z,
                    rowsBgCords[i].w,
                    ARGB.color(32, 0, 0, 0)
                )
            } else {
                context.fill(
                    rowsBgCords[i].x,
                    rowsBgCords[i].y,
                    rowsBgCords[i].z,
                    rowsBgCords[i].w,
                    ARGB.color(64, 0, 0, 0)
                )
            }
        }

        if (PhantomShapesClient.overwriteProtection) {
            context.drawCenteredTextWithShadow(
                textRenderer,
                Component.literal("There were problems while loading shapes file. Any changes won't be saved!"),
                width / 2,
                height - 60,
                0xff5555
            )
        }
    }

    override fun close() {
        if (!PhantomShapesClient.overwriteProtection) {
            SavedDataManager.saveShapes(shapes)
        }
        client?.setScreen(parent)
    }

    fun addShape(newShape: Shape) {
        shapes.add(newShape)
        // We need to reinitialize the grid from scratch
        initGrid()
    }

    private fun removeShape(shape: Shape) {
        shapes.remove(shape)
        // We need to reinitialize the grid from scratch
        initGrid()
    }
}