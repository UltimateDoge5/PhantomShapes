package org.pkozak.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.util.CommonColors
import net.minecraft.util.ARGB
import net.minecraft.world.phys.Vec3
import net.minecraft.core.Vec3i
import org.pkozak.PhantomShapesClient
import org.pkozak.shape.*
import org.pkozak.ui.IconButton
import org.pkozak.ui.Icons
import org.pkozak.ui.input.ShapeInputGenerator
import org.pkozak.ui.input.ShapePropertyInput
import org.pkozak.ui.input.ShapePropertyInput.Constraint
import java.awt.Color

class ShapeEditorScreen(private val parent: ShapesScreen, private val editedShape: Shape?) :
    Screen(Component.literal("Shape editor")) {

    private var shapeType: ShapeType = ShapeType.CUBE
    private var shapePropertiesGenerator: ShapeInputGenerator? = null

    private var shapeNameInput: EditBox? = null
    private var shapeTypeInput: Button? = null // OptionListWidget is too complex and not worth the time

    private var xCoordsInput: ShapePropertyInput? = null
    private var yCoordsInput: ShapePropertyInput? = null
    private var zCoordsInput: ShapePropertyInput? = null

    private var redInput: ShapePropertyInput? = null
    private var greenInput: ShapePropertyInput? = null
    private var blueInput: ShapePropertyInput? = null

    private var confirmBtn: Button? = null
    private var centerBtn: IconButton? = null

    private var errorText = ""
    private var originalShape = editedShape?.toJsonObject()

    override fun init() {
        super.init()

        shapeNameInput =
            EditBox(minecraft.font, width / 3 - 25 - 54, 60, 52 * 3, 20, Component.literal("Shape name"))
        shapeNameInput!!.setHint(Component.literal("Shape name"))
        shapeNameInput!!.value = "New shape ${parent.shapes.size + 1}"


        // For the rest of the inputs, use property inputs instead of text ones.
        // Property inputs handle scroll input and automatically validate inputs
        // We don't have to use the labels at all
        xCoordsInput =
            ShapePropertyInput(minecraft.font, width / 3 - 25 - 54, 100, "X coordinate")
        xCoordsInput!!.setHint(Component.literal("X"))
        xCoordsInput!!.value = minecraft.player?.x?.toInt().toString()
        xCoordsInput!!.constraints = null

        yCoordsInput =
            ShapePropertyInput(minecraft.font, width / 3 - 25, 100, "Y coordinate")
        yCoordsInput!!.setHint(Component.literal("Y"))
        yCoordsInput!!.value = minecraft.player?.y?.toInt().toString()
        yCoordsInput!!.constraints = null

        zCoordsInput =
            ShapePropertyInput(minecraft.font, width / 3 - 25 + 54, 100, "Z coordinate")
        zCoordsInput!!.setHint(Component.literal("Z"))
        zCoordsInput!!.value = minecraft.player?.z?.toInt().toString()
        zCoordsInput!!.constraints = null

        // Color inputs
        redInput = ShapePropertyInput(minecraft.font, width / 3 - 25 - 54, 140, "Red")
        redInput!!.setHint(Component.literal("Red"))
        redInput!!.value = "0"
        redInput!!.constraints = Constraint(0, 255)

        greenInput = ShapePropertyInput(minecraft.font, width / 3 - 25, 140, "Green")
        greenInput!!.setHint(Component.literal("Green"))
        greenInput!!.value = "255"
        greenInput!!.constraints = Constraint(0, 255)


        blueInput = ShapePropertyInput(minecraft.font, width / 3 - 25 + 54, 140, "Blue")
        blueInput!!.setHint(Component.literal("Blue"))
        blueInput!!.value = "255"
        blueInput!!.constraints = Constraint(0, 255)

        confirmBtn = Button.builder(Component.literal("Confirm")) {
            if (editedShape == null) createShape()
            onClose()
        }
            .bounds(width / 2 - 205, 200, 200, 20).build()

        val cancelBtn = Button.builder(Component.literal("Cancel")) {
            if (editedShape != null) {
                val reconstructedShape = Shape.fromJsonObject(originalShape!!)
                parent.shapes[parent.shapes.indexOf(editedShape)] = reconstructedShape
                PhantomShapesClient.cleanupBuffers()
            }
            onClose()
        }
            .bounds(width / 2 + 5, 200, 200, 20).build()

        centerBtn = IconButton.Builder {
            xCoordsInput!!.value = minecraft.player?.x?.toInt().toString()
            yCoordsInput!!.value = minecraft.player?.y?.toInt().toString()
            zCoordsInput!!.value = minecraft.player?.z?.toInt().toString()
        }
            .dimensions(width / 3 - 25 + 108, 100, 20, 20)
            .tooltip(Tooltip.create(Component.literal("Center the shape on player position")))
            .icon(Icons.PIN_ICON)
            .build()

        shapeTypeInput = Button.builder(Component.literal("Cube")) {
            when (shapeTypeInput!!.message.getString(8).lowercase()) {
                "cube" -> {
                    shapeTypeInput!!.message = Component.literal("Sphere")
                    shapeType = ShapeType.SPHERE
                }

                "sphere" -> {
                    shapeTypeInput!!.message = Component.literal("Cylinder")
                    shapeType = ShapeType.CYLINDER
                }

                "cylinder" -> {
                    shapeTypeInput!!.message = Component.literal("Arch")
                    shapeType = ShapeType.ARCH
                }

                "arch" -> {
                    shapeTypeInput!!.message = Component.literal("Polygon")
                    shapeType = ShapeType.POLYGON
                }

                "polygon" -> {
                    shapeTypeInput!!.message = Component.literal("Torus")
                    shapeType = ShapeType.TORUS
                }

                "torus" -> {
                    shapeTypeInput!!.message = Component.literal("Cube")
                    shapeType = ShapeType.CUBE
                }
            }

            shapePropertiesGenerator!!.shapeType = shapeType
            drawShapePropertiesInputs()
        }
            .bounds(width / 3 + 108 + 20, 60, 60, 20).build()

        shapePropertiesGenerator = ShapeInputGenerator(minecraft.font)

        // If the shape is not null, it means we are editing an existing shape
        if (editedShape != null) {
            shapeNameInput!!.value = editedShape.name
            xCoordsInput!!.value = editedShape.pos.x.toInt().toString()
            yCoordsInput!!.value = editedShape.pos.y.toInt().toString()
            zCoordsInput!!.value = editedShape.pos.z.toInt().toString()

            redInput!!.value = editedShape.color.red.toString()
            greenInput!!.value = editedShape.color.green.toString()
            blueInput!!.value = editedShape.color.blue.toString()

            shapeType = editedShape.type
            shapeTypeInput!!.message = Component.literal(shapeType.name.uppercase())
            shapeTypeInput!!.active = false

            // Name change listener
            shapeNameInput!!.setResponder {
                if (shapeNameInput!!.value.isEmpty()) return@setResponder
                if (parent.shapes.any { it.name == shapeNameInput!!.value }) {
                    errorText = "Shape with this name already exists"
                    return@setResponder
                }

                errorText = ""
                editedShape.name = shapeNameInput!!.value
                editedShape.shouldRerender = true
                PhantomShapesClient.cleanupBuffers()
            }

            // Setup listeners for live position updates
            xCoordsInput!!.setChangedListener { onCoordinateChange() }
            yCoordsInput!!.setChangedListener { onCoordinateChange() }
            zCoordsInput!!.setChangedListener { onCoordinateChange() }

            // Color listeners
            redInput!!.setChangedListener { onColorChange() }
            greenInput!!.setChangedListener { onColorChange() }
            blueInput!!.setChangedListener { onColorChange() }

            shapePropertiesGenerator!!.grid.visitWidgets(::removeWidget)
            val inputs = shapePropertiesGenerator!!.editShape(editedShape)
            FrameLayout.alignInRectangle(inputs, width / 3 + 108 + 20, 100, this.width / 2, this.height / 2, 0f, 0f)
            inputs.arrangeElements()
            inputs.visitWidgets(::addRenderableWidget)
        } else {
            // Draw the inputs for the cube by default
            shapeTypeInput!!.active = true
            drawShapePropertiesInputs()
        }

        addRenderableWidget(confirmBtn!!)
        addRenderableWidget(cancelBtn)

        addRenderableWidget(centerBtn!!)
        addRenderableWidget(shapeNameInput!!)
        addRenderableWidget(shapeTypeInput!!)
        addRenderableWidget(xCoordsInput!!)
        addRenderableWidget(yCoordsInput!!)
        addRenderableWidget(zCoordsInput!!)
        addRenderableWidget(redInput!!)
        addRenderableWidget(greenInput!!)
        addRenderableWidget(blueInput!!)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, delta)
        graphics.centeredText(
            font,
            if (editedShape != null) "Editing shape - ${editedShape.name}" else "Create a new shape",
            width / 2,
            20,
            CommonColors.WHITE
        )

        graphics.text(
            font,
            "Shape name",
            shapeNameInput!!.x,
            shapeNameInput!!.y - 10,
            CommonColors.WHITE,
            true
        )

        graphics.text(
            font,
            "Position",
            xCoordsInput!!.x,
            xCoordsInput!!.y - 10,
            CommonColors.WHITE,
            true
        )

        graphics.text(
            font,
            "Color",
            redInput!!.x,
            redInput!!.y - 10,
            CommonColors.WHITE,
            true
        )

        // Render shape color
        drawColorBox(graphics)

        graphics.text(
            font,
            "Shape type",
            shapeTypeInput!!.x,
            shapeTypeInput!!.y - 10,
            CommonColors.WHITE,
            true
        )

        // Render the shape type next to the button
        graphics.blitSprite(
            RenderPipelines.GUI_TEXTURED,
            Shape.getIcon(shapeType),
            shapeTypeInput!!.x + 62,
            shapeTypeInput!!.y - 1,
            20,
            20
        )

        validateShape()

        if (errorText.isNotEmpty()) {
            graphics.centeredText(
                font,
                errorText,
                width / 2,
                180,
                ARGB.opaque(CommonColors.SOFT_RED)
            )
        }

        confirmBtn!!.active = errorText.isEmpty()
        val labels = shapePropertiesGenerator!!.getLabels()
        for (label in labels) {
            graphics.text(
                font,
                label.text,
                label.x,
                label.y,
                CommonColors.WHITE,
                true
            )
        }
    }

    private fun drawShapePropertiesInputs() {
        shapePropertiesGenerator!!.grid.visitWidgets(::removeWidget)
        val inputs = shapePropertiesGenerator!!.generateInputs()
        FrameLayout.alignInRectangle(inputs, width / 3 + 108 + 20, 100, width / 2, height / 2, 0f, 0f)
        inputs.arrangeElements()
        inputs.visitWidgets(::addRenderableWidget)
    }

    private fun drawColorBox(graphics: GuiGraphicsExtractor) {
        graphics.outline(blueInput!!.x + 54, blueInput!!.y, 20, 20, ARGB.color(200, 255, 255, 255))

        val color = validateColor() ?: return
        graphics.fill(blueInput!!.x + 55, blueInput!!.y + 1, blueInput!!.x + 55 + 18, blueInput!!.y + 19, color.rgb)
    }

    private fun createShape() {
        val name = shapeNameInput!!.value
        val x = xCoordsInput!!.value.toDouble()
        val y = yCoordsInput!!.value.toDouble()
        val z = zCoordsInput!!.value.toDouble()

        val pos = Vec3(x, y, z)
        val color = Color(redInput!!.value.toInt(), greenInput!!.value.toInt(), blueInput!!.value.toInt())

        // Create a shape with arbitrary properties as it then gets overwritten via the generator
        when (shapeType) {
            ShapeType.CUBE -> {
                val shape = shapePropertiesGenerator!!.getShapeProperties(Cube(name, color, pos, Vec3i.ZERO))
                parent.addShape(shape)
            }

            ShapeType.SPHERE -> {
                val shape = shapePropertiesGenerator!!.getShapeProperties(Sphere(name, color, pos, 1))
                parent.addShape(shape)
            }

            ShapeType.CYLINDER -> {
                val shape = shapePropertiesGenerator!!.getShapeProperties(Cylinder(name, color, pos, 1, 1))
                parent.addShape(shape)
            }

            ShapeType.ARCH -> {
                val shape = shapePropertiesGenerator!!.getShapeProperties(Arch(name, color, pos, 1, 1))
                parent.addShape(shape)
            }

            ShapeType.POLYGON -> {
                val shape = shapePropertiesGenerator!!.getShapeProperties(Polygon(name, color, pos, 1, 1, 1))
                parent.addShape(shape)
            }

            ShapeType.TORUS -> {
                val shape = shapePropertiesGenerator!!.getShapeProperties(Torus(name, color, pos, 1, 1))
                parent.addShape(shape)
            }
        }
    }

    private fun validateShape(): Boolean {
        if (shapeNameInput!!.value.isEmpty()) {
            errorText = "Shape name cannot be empty"
            return false
        }

        if (shapeNameInput!!.value.length > 16) {
            errorText = "Shape name cannot be longer than 16 characters"
            return false
        }

        if (editedShape == null && parent.shapes.any { it.name == shapeNameInput!!.value }) {
            errorText = "Shape with this name already exists"
            return false
        }

        // This could be technically removed but I prefere these error messages than the input automated ones
        if (xCoordsInput!!.value.isEmpty() || yCoordsInput!!.value.isEmpty() || zCoordsInput!!.value.isEmpty()) {
            errorText = "Coordinates cannot be empty"
            return false
        }

        if (redInput!!.value.isEmpty() || greenInput!!.value.isEmpty() || blueInput!!.value.isEmpty()) {
            errorText = "Color cannot be empty"
            return false
        }

        try {
            val _ = redInput!!.value.toInt()
            val _ = greenInput!!.value.toInt()
            val _ = blueInput!!.value.toInt()
        } catch (e: NumberFormatException) {
            errorText = "Color values must be numbers"
            return false
        }

        if (redInput!!.value.toInt() !in 0..255 || greenInput!!.value.toInt() !in 0..255 || blueInput!!.value.toInt() !in 0..255) {
            errorText = "Color values must be between 0 and 255"
            return false
        }

        val parametersError = shapePropertiesGenerator!!.checkForError()
        if (parametersError != null) {
            errorText = parametersError
            return false
        }

        errorText = ""
        return true
    }

    private fun onCoordinateChange() {
        val vec = Vec3(xCoordsInput!!.value.toDouble(), yCoordsInput!!.value.toDouble(), zCoordsInput!!.value.toDouble())
        editedShape?.pos = vec
        editedShape?.shouldRerender = true
    }

    private fun onColorChange() {
        val color = validateColor() ?: return
        editedShape?.color = color
        editedShape?.shouldRerender = true
    }

    private fun validateColor(): Color? {
        if (redInput!!.checkForError() !== null || greenInput!!.checkForError() !== null || blueInput!!.checkForError() !== null) {
            return null
        }

        val color = Color(redInput!!.value.toInt(), greenInput!!.value.toInt(), blueInput!!.value.toInt())
        return color
    }

    override fun onClose() {
        minecraft.gui.setScreen(parent)
    }
}