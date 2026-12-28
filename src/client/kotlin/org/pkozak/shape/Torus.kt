package org.pkozak.shape

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.minecraft.util.math.Vec3d
import java.awt.Color
import kotlin.math.*

class Torus(
    override var name: String,
    override var color: Color,
    override var pos: Vec3d,
    override var radius: Int,
    var minorRadius: Int
) : RadialShape() {
    override val type: ShapeType = ShapeType.TORUS

    // Based and adapted from https://electronut.in/rendering-a-torus-geometry-lighting-and-textures/
    override fun generateBlocks(): MutableSet<Vec3d> {
        val blocks = mutableSetOf<Vec3d>()

        // Scale the steps dynamically based on the circumference.
        // The radial should be always larger than the tubular, for a nice result.
        // Additionally, we multiply by two (spacing < 1) to oversample to make sure that no block gaps appear.
        val radialSteps = max(16, ceil(2 * PI * (radius + minorRadius) * 2.0f).toInt())
        val tubularSteps = max(8, ceil(2 * PI * minorRadius * 2.0f).toInt())

        for (i in 0 until radialSteps) {
            val u = 2 * Math.PI * i / radialSteps
            val cosU = cos(u)
            val sinU = sin(u)
            for (j in 0 until tubularSteps) {
                val v = 2 * Math.PI * j / tubularSteps
                val cosV = cos(v)
                val x = (radius + minorRadius * cosV) * cosU
                val y = (radius + minorRadius * cosV) * sinU
                val z = minorRadius * sin(v)
                blocks.add(Vec3d(round(pos.x + x), round(pos.y + y), round(pos.z + z)))
            }
        }

        return blocks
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
            put("radius", radius)
            put("minorRadius", minorRadius)
            put("enabled", enabled)
            put("rotation", rotation.toJsonObject())
        }

        return json
    }
}
