package com.ai.assistance.operit.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/**
 * 全局磨砂（主题设置「全局磨砂」）。
 *
 * 开启后顶栏、侧边栏、输入栏、气泡等表面改为半透明，并对其后面的背景（背景图/视频所在的
 * layerBackdrop 层，见 OperitTheme）做模糊。模糊复用液态玻璃用的 kyant backdrop
 * （LocalLiquidGlassBackdrop，API 33+ 才提供，与 isLiquidGlassSupported 一致）；
 * 更低版本按需求只画半透明表面 + 细边框，不做模糊。
 */
@Composable
fun isGlobalFrostedGlassEnabled(): Boolean = LocalThemePreferenceSnapshot.current.globalFrostedGlass

@Composable
fun globalFrostedGlassBlurRadius(): Dp = LocalThemePreferenceSnapshot.current.globalFrostedGlassBlur.dp

/** 全局磨砂下表面颜色的不透明度：越大越不透（便于阅读），模糊在其后。 */
const val FROSTED_SURFACE_ALPHA = 0.55f

@Composable
fun Modifier.frostedGlass(
    enabled: Boolean,
    shape: CornerBasedShape,
    containerColor: Color,
    surfaceAlpha: Float = FROSTED_SURFACE_ALPHA,
    blurRadius: Dp = globalFrostedGlassBlurRadius(),
): Modifier {
    if (!enabled) {
        return this
    }
    val isLight = containerColor.luminance() >= 0.5f
    val borderColor = Color.White.copy(alpha = if (isLight) 0.30f else 0.12f)
    val tint = containerColor.copy(alpha = surfaceAlpha.coerceIn(0f, 1f))
    val backdrop = if (isLiquidGlassSupported()) LocalLiquidGlassBackdrop.current else null
    if (backdrop == null) {
        return this
            .border(width = 0.6.dp, color = borderColor, shape = shape)
            .background(color = tint, shape = shape)
    }
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            blur(blurRadius.toPx())
        },
        highlight = {
            Highlight(
                width = 0.6.dp,
                blurRadius = 1.2.dp,
                alpha = if (isLight) 0.45f else 0.30f,
            )
        },
        shadow = {
            Shadow(
                radius = 8.dp,
                color = Color.Black.copy(alpha = if (isLight) 0.06f else 0.12f),
            )
        },
        onDrawSurface = {
            drawRect(tint)
        },
    )
}
