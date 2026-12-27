package com.unera.social.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Shared custom vector icons for Feathered to guarantee consistent visual weight
 * and geometry across every screen.
 */
object FeatheredIcons {

    /**
     * Clean, bold, left-facing chevron ("<") with no horizontal shaft.
     * Optically centered within a 24x24 viewport with a thick rounded stroke
     * so it remains crisp, prominent, and consistent across all screen sizes.
     */
    val BackChevron: ImageVector by lazy {
        ImageVector.Builder(
            name = "Feathered.BackChevron",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
            autoMirror = true
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 3.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15.2f, 4.8f)
                lineTo(8.0f, 12.0f)
                lineTo(15.2f, 19.2f)
            }
        }.build()
    }

    /**
     * Preserves the exact Material ChatBubble silhouette while cutting out three
     * balanced, pill-rounded horizontal dashes in the center via EvenOdd fill.
     */
    val MessageBubble: ImageVector by lazy {
        ImageVector.Builder(
            name = "Feathered.MessageBubble",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                pathFillType = PathFillType.EvenOdd
            ) {
                // Exact Icons.Filled.ChatBubble outer silhouette
                moveTo(20f, 2f)
                horizontalLineTo(4f)
                curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
                verticalLineTo(22f)
                lineTo(6f, 18f)
                horizontalLineTo(20f)
                curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f)
                verticalLineTo(4f)
                curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f)
                close()

                // Three centered pill-rounded dashes inside the bubble body (x: 2..22, y: 2..18)
                val left = 7.25f
                val right = 16.75f
                val r = 0.75f
                listOf(6.0f, 9.25f, 12.5f).forEach { top ->
                    val bottom = top + (r * 2f)
                    moveTo(left + r, top)
                    horizontalLineTo(right - r)
                    arcTo(
                        horizontalEllipseRadius = r,
                        verticalEllipseRadius = r,
                        theta = 0f,
                        isMoreThanHalf = false,
                        isPositiveArc = true,
                        x1 = right - r,
                        y1 = bottom
                    )
                    horizontalLineTo(left + r)
                    arcTo(
                        horizontalEllipseRadius = r,
                        verticalEllipseRadius = r,
                        theta = 0f,
                        isMoreThanHalf = false,
                        isPositiveArc = true,
                        x1 = left + r,
                        y1 = top
                    )
                    close()
                }
            }
        }.build()
    }

    /**
     * Thick, optically balanced plus ("+") icon with rounded caps for the
     * central floating POST button in the bottom navigation bar.
     */
    val PlusBold: ImageVector by lazy {
        ImageVector.Builder(
            name = "Feathered.PlusBold",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 3.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 5.2f)
                lineTo(12f, 18.8f)
                moveTo(5.2f, 12f)
                lineTo(18.8f, 12f)
            }
        }.build()
    }

    /**
     * Bold, thicker horizontal three-dot ("...") menu icon for post headers.
     */
    val MoreHorizBold: ImageVector by lazy {
        ImageVector.Builder(
            name = "Feathered.MoreHorizBold",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                val r = 2.65f
                val cy = 12f
                listOf(4.6f, 12f, 19.4f).forEach { cx ->
                    moveTo(cx - r, cy)
                    arcTo(
                        horizontalEllipseRadius = r,
                        verticalEllipseRadius = r,
                        theta = 0f,
                        isMoreThanHalf = false,
                        isPositiveArc = true,
                        x1 = cx + r,
                        y1 = cy
                    )
                    arcTo(
                        horizontalEllipseRadius = r,
                        verticalEllipseRadius = r,
                        theta = 0f,
                        isMoreThanHalf = false,
                        isPositiveArc = true,
                        x1 = cx - r,
                        y1 = cy
                    )
                    close()
                }
            }
        }.build()
    }
}
