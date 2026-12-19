package org.pkozak.ui.input

import net.minecraft.client.gui.layouts.LayoutElement
import java.util.function.Consumer


/**
 * Interface for all shape inputs used in the ShapeInputGenerator, used for validation and getting the value.
 * @see ShapeInputGenerator
 */
interface ShapeInput : LayoutElement {
    fun checkForError(): String?
    fun getLabel(): Label?
    fun getValue(): String
    fun setValue(value: String)
    fun setChangedListener(listener: Consumer<String>)
}

data class Label(val text: String, val x: Int, val y: Int)
