package org.pkozak.screen

import dev.isxander.yacl3.api.ConfigCategory
import dev.isxander.yacl3.api.OptionDescription
import dev.isxander.yacl3.api.OptionGroup
import dev.isxander.yacl3.api.YetAnotherConfigLib
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.pkozak.PhantomShapesClient
import org.pkozak.PhantomShapesClient.options

class SettingsScreen {
    companion object {
        fun generateScreen(parent: Screen): Screen {
            return YetAnotherConfigLib.createBuilder()
                .title(Component.literal("Options for Phantom Shapes"))
                .category(
                    ConfigCategory.createBuilder()
                        .name(Component.literal("Options"))
                        .group(
                            OptionGroup.createBuilder()
                                .name(Component.literal("General"))
                                .description(OptionDescription.of(Component.literal("General options for Phantom Shapes")))
                                .option(options.renderShapesOption!!)
                                .option(options.drawOnBlocksOption!!)
                                .build()
                        )
                        .group(
                            OptionGroup.createBuilder()
                                .name(Component.literal("Visuals"))
                                .description(OptionDescription.of(Component.literal("Change the appearance of the phantom blocks")))
                                .option(options.drawModeOption!!)
                                .option(options.fillOpacityOption!!)
                                .option(options.outlineOpacityOption!!)
                                .option(options.blockSizeOption!!)
                                .build()
                        )
                        .build()
                )
                .save {
                    PhantomShapesClient.rerenderAllShapes()
                    options.saveToFile()
                }
                .build()
                .generateScreen(parent)
        }
    }
}