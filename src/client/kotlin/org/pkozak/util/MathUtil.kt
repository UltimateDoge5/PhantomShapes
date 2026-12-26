package org.pkozak.util

import kotlin.math.abs
import kotlin.math.floor

class MathUtil {
    companion object {
        fun lengthSq(x: Double, y: Double, z: Double): Double {
            return (x * x) + (y * y) + (z * z)
        }

        fun lengthSq(x: Double, z: Double): Double {
            return (x * x) + (z * z)
        }

        /**
         * Rounds near half-way values symmetrically around zero.
         *
         * Due to the nature of floating-point arithmetic and trigonometric functions, mirrored offsets can land just above or below a .5 boundary, e.g. 5 * cos(60°) = 2.5000000000000004 and 5 * cos(120°) = -2.499999999999999.
         * Normal nearest-integer rounding turns those into 3 and -2, skewing an otherwise symmetric shape.
         * This function applies a small epsilon so values this close to a tie round away from zero on both sides.
         */
        fun roundSymmetric(value: Double): Int {
            val sign = if (value < 0) -1 else 1
            return sign * floor(abs(value) + 0.5 + 1e-9).toInt()
        }
    }
}
