package org.pkozak.shape

import kotlinx.serialization.json.*
import net.minecraft.util.math.Box
import net.minecraft.util.math.Vec3d
import net.minecraft.util.math.Vec3i
import java.awt.Color

class Cube(
    override var name: String, override var color: Color, override var pos: Vec3d, var dimensions: Vec3i
) : Shape() {
    override val type = ShapeType.CUBE

    override fun generateBlocks(): MutableSet<Vec3d> {
        val positions = mutableSetOf<Vec3d>()
        if (dimensions.x <= 0 || dimensions.y <= 0 || dimensions.z <= 0) return positions

        // Since we only want to generate the sides, no need to do worst case of n^3
        for (x in 0 until dimensions.x) {
            for (y in 0 until dimensions.y) {
                positions.add(Vec3d(pos.x + x, pos.y + y, pos.z))
                positions.add(Vec3d(pos.x + x, pos.y + y, pos.z + dimensions.z - 1))
            }
        }

        for (x in 0 until dimensions.x) {
            for (z in 0 until dimensions.z) {
                positions.add(Vec3d(pos.x + x, pos.y, pos.z + z))
                positions.add(Vec3d(pos.x + x, pos.y + dimensions.y - 1, pos.z + z))
            }
        }

        for (y in 0 until dimensions.y) {
            for (z in 0 until dimensions.z) {
                positions.add(Vec3d(pos.x, pos.y + y, pos.z + z))
                positions.add(Vec3d(pos.x + dimensions.x - 1, pos.y + y, pos.z + z))
            }
        }

        return positions
    }

    override fun isInRange(x: Int, z: Int): Boolean {
        return x >= pos.x && x <= pos.x + dimensions.x && z >= pos.z && z <= pos.z + dimensions.z
    }

    override fun getBoundingBox(): Box {
        return Box(pos.x, pos.y, pos.z, pos.x + dimensions.x, pos.y + dimensions.y, pos.z + dimensions.z)
    }

    override fun toJsonObject(): JsonObject {
        val json = buildJsonObject {
            put("name", name)
            put("type", type.toString())
            put("color", color.rgb)
            put("pos", buildJsonObject {
                put("x", pos.x)
                put("y", pos.y)
                put("z", pos.z)
            })
            put("dimensions", buildJsonObject {
                put("x", dimensions.x)
                put("y", dimensions.y)
                put("z", dimensions.z)
            })
            put("enabled", enabled)
        }

        return json
    }
}
