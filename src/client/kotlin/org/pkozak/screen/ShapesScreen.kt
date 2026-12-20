package org.pkozak.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.*
import net.minecraft.client.gui.layouts.FrameLayout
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
            Button.builder(Component.literal("New shape")) { minecraft.gui.setScreen(ShapeEditorScreen(this, null)) }
                .bounds(width / 2 - 205, height - 40, 200, 20)
                .tooltip(Tooltip.create(Component.literal("Create a new phantom shape"))).build()
        closeBtn =
            Button.builder(CommonComponents.GUI_DONE) { onClose() }.bounds(width / 2 + 5, height - 40, 200, 20).build()

        val settingsBtn = Button.Builder(Component.literal("Settings")) {
            minecraft.gui.setScreen(SettingsScreen.generateScreen(this))
        }
            .tooltip(Tooltip.create(Component.literal("Settings of the mod")))
            .bounds(width - 85, 5, 80, 20)
            .build()

        addRenderableWidget(addShapeBtn!!)
        addRenderableWidget(closeBtn!!)
        addRenderableWidget(settingsBtn)
    }

    // We need to reset the grid if we want to refresh it since we can't remove rows from it
    private fun initGrid() {
        // First, remove all children from the previous grid
        grid.visitWidgets {
            removeWidget(it)
        }

        rowsBgCords = listOf()

        // Then, create a new grid
        grid = GridLayout().columnSpacing(10).rowSpacing(6)

        // Add the header row
        adder = grid.createRowHelper(8)
        adder.addChild(StringWidget(Component.empty(), this.font)) // We need an empty space for the visibility toggle
        adder.addChild(StringWidget(Component.literal("Name"), this.font))
        adder.addChild(StringWidget(Component.literal("Type"), this.font))
        adder.addChild(StringWidget(Component.literal("Color"), this.font))
        adder.addChild(StringWidget(Component.literal("Position"), this.font))
        adder.addChild(StringWidget(Component.literal("Blocks"), this.font))
        adder.addChild(StringWidget(Component.literal("Actions"), this.font), 2)

        // Add all shapes to the grid
        shapes.forEach { addShapeRow(it) }
        grid.arrangeElements()
        FrameLayout.alignInRectangle(this.grid, 0, 40, this.width, this.height, 0.5f, 0f)

        var i = 0
        var x1 = 0
        var y1 = 0
        var x2 = 0
        var y2 = 0
        grid.visitWidgets { child ->
            // Skip the header row from the background drawing
            if (i < 7) {
                i++
                addRenderableWidget(child)
                return@visitWidgets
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
            addRenderableWidget(child)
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

        val nameWidget = StringWidget(Component.literal(shape.name), this.font)
        nameWidget.height = 22 // We need to set the height manually, otherwise the text will be not centered vertically
        adder.addChild(nameWidget)

        adder.addChild(ImageWidget.sprite(18, 18, shape.getIcon()))
        adder.addChild(ColorSquare(shape.color))

        val posWidget = StringWidget(Component.literal("${shape.pos.x}, ${shape.pos.y}, ${shape.pos.z}"), this.font)
        posWidget.height = 22
        adder.addChild(posWidget)

        val blockAmount = if (shape.blockAmount == -1) "Unknown" else shape.blockAmount.toString()
        val blockAmountWidget = StringWidget(Component.literal(blockAmount), this.font)
        blockAmountWidget.height = 22
        adder.addChild(blockAmountWidget)

        adder.addChild(Button.builder(Component.literal("Edit")) {
            minecraft.gui.setScreen(ShapeEditorScreen(this, shape))
        }.size(50, 20).build())

        adder.addChild(Button.builder(Component.literal("Delete").withColor(CommonColors.SOFT_RED)) {
            removeShape(shape)
        }.size(50, 20).build())
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        graphics.centeredText(font, title, width / 2, 20, Color.WHITE.rgb)

        for (i in rowsBgCords.indices) {
            if (i % 2 == 0) {
                graphics.fill(
                    rowsBgCords[i].x,
                    rowsBgCords[i].y,
                    rowsBgCords[i].z,
                    rowsBgCords[i].w,
                    ARGB.color(32, 0, 0, 0)
                )
            } else {
                graphics.fill(
                    rowsBgCords[i].x,
                    rowsBgCords[i].y,
                    rowsBgCords[i].z,
                    rowsBgCords[i].w,
                    ARGB.color(64, 0, 0, 0)
                )
            }
        }

        if (PhantomShapesClient.overwriteProtection) {
            graphics.centeredText(
                font,
                Component.literal("There were problems while loading shapes file. Any changes won't be saved!"),
                width / 2,
                height - 60,
                ARGB.opaque(0xff5555)
            )
        }
    }

    override fun onClose() {
        if (!PhantomShapesClient.overwriteProtection) {
            SavedDataManager.saveShapes(shapes)
        }
        minecraft.gui.setScreen(parent)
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