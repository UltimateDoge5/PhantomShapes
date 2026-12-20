package org.pkozak.ui

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

class IconButton(
    x: Int, y: Int, width: Int, height: Int, var icon: Identifier?, private var iconPressAction: (IconButton) -> Unit
) : AbstractButton(x, y, width, height, Component.empty()) {
    override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        extractDefaultSprite(graphics)
        icon?.let {
            val x = x + width / 2 - 8
            val y = y + height / 2 - 8
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, it, x, y, 16, 16)
        }
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        defaultButtonNarrationText(output)
    }

    override fun onPress(input: InputWithModifiers) {
        iconPressAction(this)
    }

    class Builder(private val onPress: (IconButton) -> Unit) {
        private var tooltip: Tooltip? = null
        private var x = 0
        private var y = 0
        private var width = 150
        private var height = 20
        private var icon: Identifier? = null

        fun position(x: Int, y: Int): Builder {
            this.x = x
            this.y = y
            return this
        }

        fun width(width: Int): Builder {
            this.width = width
            return this
        }

        fun size(width: Int, height: Int): Builder {
            this.width = width
            this.height = height
            return this
        }

        fun icon(icon: Identifier): Builder {
            this.icon = icon
            return this
        }

        fun dimensions(x: Int, y: Int, width: Int, height: Int): Builder {
            return position(x, y).size(width, height)
        }

        fun tooltip(tooltip: Tooltip?): Builder {
            this.tooltip = tooltip
            return this
        }

        fun build(): IconButton {
            val iconButton = IconButton(
                this.x,
                this.y,
                this.width,
                this.height,
                this.icon,
                this.onPress
            )
            iconButton.setTooltip(tooltip)
            return iconButton
        }
    }
}