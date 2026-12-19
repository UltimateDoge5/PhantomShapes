package org.pkozak.ui.input

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.network.chat.Component
import java.util.function.Consumer

/**
 * Custom implementation of the `CyclingButtonWidget`, a lot of code is inspired from that class.
 * With changes to text rendering and being purposely made for rotation input.
 *
 * @param axis Enum of the axis that this input controls. Used for tooltips and placeholders.
 * @param showLabel Rotation inputs benefit from having a group label "Rotation", so this allows for control of that.
 *
 * @see net.minecraft.client.gui.widget.CyclingButtonWidget
 */
class ShapeRotationInput(private val axis: Axis, private val showLabel: Boolean) : ShapeInput,
    AbstractButton(0, 0, 50, 20, Component.literal("0 deg")) {
    private val texts = arrayOf("0 deg", "90 deg", "180 deg", "270 deg")
    private val degrees = arrayOf(0, 90, 180, 270)
    private var listener: Consumer<String>? = null
    private var degreeIndex = 0

    constructor(axis: Axis) : this(axis, false)

    override fun checkForError(): String? {
        return null
    }

    override fun getLabel(): Label? {
        return if (showLabel) Label("Rotation", x, y - 10) else null
    }

    override fun getValue(): String {
        return degrees[degreeIndex].toString()
    }

    override fun setValue(value: String) {
        require(value.toIntOrNull() in degrees) { "Invalid rotation value" }
        degreeIndex = degrees.indexOf(value.toInt())
        refreshTooltip()
    }

    override fun setChangedListener(listener: Consumer<String>) {
        this.listener = listener
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        defaultButtonNarrationText(output)

        if (this.active) {
            val text = Component.literal("Rotation of $axis axis by ${degrees[degreeIndex]} degrees")
            if (this.isFocused) {
                output.add(
                    NarratedElementType.USAGE,
                    Component.translatable("narration.cycle_button.usage.focused", *arrayOf<Any>(text))
                )
            } else {
                output.add(
                    NarratedElementType.USAGE,
                    Component.translatable("narration.cycle_button.usage.hovered", *arrayOf<Any>(text))
                )
            }
        }
    }

    override fun onPress(input: InputWithModifiers) {
        degreeIndex = (degreeIndex + 1) % degrees.size
        listener?.accept(degrees[degreeIndex].toString())
        refreshTooltip()
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double
    ): Boolean {
        if (verticalAmount > 0.0) {
            degreeIndex = (degreeIndex + 1) % degrees.size
        } else if (verticalAmount < 0.0) {
            degreeIndex = (degreeIndex - 1 + degrees.size) % degrees.size
        }
        listener?.accept(degrees[degreeIndex].toString())
        refreshTooltip()
        return true
    }

    private fun refreshTooltip() {
        setMessage(Component.literal(texts[degreeIndex]))
        setTooltip(Tooltip.create(Component.literal("Rotation of $axis axis by ${degrees[degreeIndex]} degrees")))
    }

    init {
        refreshTooltip()
    }

    enum class Axis {
        X, Y, Z
    }

    override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        extractDefaultSprite(graphics)

        graphics.centeredText(
            Minecraft.getInstance().font,
            message,
            x + width / 2,
            y + (height - 8) / 2,
            0xFFFFFFFF.toInt()
        )
    }
}

