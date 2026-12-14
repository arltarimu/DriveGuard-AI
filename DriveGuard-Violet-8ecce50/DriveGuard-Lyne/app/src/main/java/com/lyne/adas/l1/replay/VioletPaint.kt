package com.lyne.adas.l1.replay

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope

internal fun DrawScope.drawViolet(lane:ReplayLaneGeometry, map:(List<ReplayPoint>)->Path?) {
    for (shape in lane.violetMasks()) {
        val path=map(shape) ?: continue
        path.close()
        val bounds=path.getBounds()
        if (bounds.height<=1f) continue
        drawPath(path,Brush.verticalGradient(
            0f to Color(0x40CF98FF), .18f to Color(0xA6C688FF),
            .72f to Color(0xD5AD65FF), 1f to Color(0xBB9748F9),
            startY=bounds.top,endY=bounds.bottom
        ),alpha=if (lane.boosted) .55f else 1f)
    }
}
