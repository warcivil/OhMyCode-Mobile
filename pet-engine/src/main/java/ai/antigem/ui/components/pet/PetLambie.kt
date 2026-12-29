package ai.antigem.ui.components.pet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope

/** Lambie, drawn on a 26 × 24 pixel grid. Most of the pose is shared with the pet simulation. */
internal class LambieArt(d: Float, palette: Int) : PetArt(d) {
    private val ink = Color(0xFF342638)
    private val wool = when (palette) {
        1 -> Color(0xFFA8E6CF)
        2 -> Color(0xFFFFBB8D)
        3 -> Color(0xFFB6BBF3)
        else -> Color(0xFFFFE8C3)
    }
    private val shade = when (palette) {
        1 -> Color(0xFF69AC9D)
        2 -> Color(0xFFE78879)
        3 -> Color(0xFF777DB6)
        else -> Color(0xFFD8AB83)
    }
    private val light = Color(0xFFFFF7E5)
    private val blush = Color(0xFFF3A0A0)
    private val scarf = Color(0xFF39A8B0)
    private val carrot = Color(0xFFFF9750)
    private val pixel = r / 12f

    override val face = FaceSpec(mouthY = -0.25f, headTop = -1f, ink = ink)
    override val breatheScale = 0f
    override val squashScale = 0f
    override val tiltScale = 0f
    override val badgeX = -0.7f
    override val badgeY = -0.75f

    override fun specialStart(s: PetSim) {
        s.say(s.lines.special(), specialDur)
        s.jump(220f)
        s.burst(P_SPARKLE, 6)
    }

    private fun DrawScope.block(x: Int, y: Int, w: Int, h: Int, color: Color) {
        drawRect(color, Offset((x - 13) * pixel, (y - 11) * pixel), Size(w * pixel, h * pixel))
    }

    override fun DrawScope.drawCharacter(s: PetSim, mood: Mood) {
        // Dark silhouette: upright ears, long neck, fluffy tail and square hooves.
        block(15, 1, 3, 5, ink)
        block(16, 0, 2, 1, ink)
        block(20, 0, 3, 6, ink)
        block(14, 5, 10, 2, ink)
        block(14, 7, 12, 3, ink)
        block(14, 10, 11, 2, ink)
        block(14, 12, 7, 3, ink)
        block(0, 11, 3, 5, ink)
        block(2, 13, 18, 6, ink)
        block(4, 12, 10, 8, ink)
        block(5, 18, 4, 6, ink)
        block(14, 18, 4, 6, ink)

        // Wool, stepped highlights and shadow under the belly.
        block(16, 2, 1, 4, blush)
        block(21, 1, 1, 5, blush)
        block(15, 6, 8, 5, wool)
        block(22, 8, 3, 3, shade)
        block(15, 10, 5, 5, shade)
        block(15, 10, 3, 3, wool)
        block(1, 12, 1, 3, light)
        block(3, 14, 16, 4, wool)
        block(5, 13, 9, 2, light)
        block(5, 18, 13, 1, shade)
        block(6, 19, 2, 3, shade)
        block(15, 19, 2, 3, shade)
        block(5, 15, 2, 1, light)
        block(9, 16, 2, 1, light)
        block(15, 12, 5, 1, scarf)
        block(16, 13, 2, 3, scarf)

        // The face reacts without rounding off the pixel edges.
        val closed = mood == Mood.SLEEP || s.blink > 0.55f
        block(19, if (closed) 8 else 7, 2, if (closed) 1 else 2, ink)
        if (mood == Mood.LOVE || mood == Mood.HAPPY) block(17, 9, 2, 1, blush)
        block(24, 8, 1, 1, ink)
        block(23, 10, 2, 1, ink)
    }

    override fun DrawScope.drawTreat() {
        drawRect(carrot, Offset(-0.5f, -0.2f), Size(1.1f, 0.5f))
        drawRect(carrot, Offset(-0.8f, 0f), Size(0.4f, 0.3f))
        drawRect(scarf, Offset(0.5f, -0.55f), Size(0.35f, 0.65f))
    }
}
