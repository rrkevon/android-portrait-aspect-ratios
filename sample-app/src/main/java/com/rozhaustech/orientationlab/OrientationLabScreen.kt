package com.rozhaustech.orientationlab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.Surface
import android.view.SurfaceView
import android.view.SurfaceHolder
import android.view.SurfaceHolder.Callback

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrientationLabScreen(
    ui: LabUiState,
    onPreviewSurfaceCreated: (Surface, Int, Int) -> Unit,
    onPreviewSurfaceDestroyed: (Surface) -> Unit,
    onOrientationMode: (OrientationMode) -> Unit,
    onAspect: (FrameGuideRatio) -> Unit,
    onToggleRecord: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (ui.guidePortrait19x6) {
            Portrait19x6Band(
                onPreviewSurfaceCreated = onPreviewSurfaceCreated,
                onPreviewSurfaceDestroyed = onPreviewSurfaceDestroyed,
            )
        } else if (ui.guidePortraitLandscape16x9) {
            Portrait16x9Band(
                onPreviewSurfaceCreated = onPreviewSurfaceCreated,
                onPreviewSurfaceDestroyed = onPreviewSurfaceDestroyed,
            )
        } else {
            PortraitOtherBand(
                aperture = ui.screenApertureAspect,
                onPreviewSurfaceCreated = onPreviewSurfaceCreated,
                onPreviewSurfaceDestroyed = onPreviewSurfaceDestroyed,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .background(
                    if (ui.recording) Color.Red else Color(0xCCFFFFFF),
                    CircleShape,
                )
                .clickable(onClick = onToggleRecord)
                .padding(14.dp),
        ) {
            Text(
                if (ui.recording) "STOP" else "REC",
                color = if (ui.recording) Color.White else Color.Black,
                fontSize = 12.sp,
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x66000000))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                ui.hudLine + if (ui.cameraBound) "" else "  (waiting for camera…)",
                color = Color(0xFFDDDDDD),
                fontSize = 11.sp,
            )
            ui.recordMessage?.let {
                Text(it, color = Color(0xFFFFCC80), fontSize = 11.sp)
            }
            ui.cropHint?.let {
                Text(it, color = Color(0xFFFFCC80), fontSize = 10.sp)
            }
            Text("Orientation (Filmic-style)", color = Color.White, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OrientationMode.entries.forEach { mode ->
                    Chip(mode.label, selected = ui.orientationMode == mode) {
                        onOrientationMode(mode)
                    }
                }
            }
            Text("Aspect (preview + record crop)", color = Color.White, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FrameGuideRatio.entries.forEach { ratio ->
                    Chip(ratio.label, selected = ui.previewAspect == ratio) {
                        onAspect(ratio)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Portrait16x9Band(
    onPreviewSurfaceCreated: (Surface, Int, Int) -> Unit,
    onPreviewSurfaceDestroyed: (Surface) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(Portrait16x9.APERTURE)
            .align(Alignment.Center)
            .clip(RectangleShape),
    ) {
        SurfaceViewHost(
            modifier = Modifier.fillMaxSize(),
            onSurfaceCreated = onPreviewSurfaceCreated,
            onSurfaceDestroyed = onPreviewSurfaceDestroyed,
        )
    }
}

@Composable
private fun BoxScope.Portrait19x6Band(
    onPreviewSurfaceCreated: (Surface, Int, Int) -> Unit,
    onPreviewSurfaceDestroyed: (Surface) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(Portrait19x6.APERTURE)
            .align(Alignment.Center)
            .clip(RectangleShape),
    ) {
        SurfaceViewHost(
            modifier = Modifier.fillMaxSize(),
            onSurfaceCreated = onPreviewSurfaceCreated,
            onSurfaceDestroyed = onPreviewSurfaceDestroyed,
        )
    }
}

@Composable
private fun BoxScope.PortraitOtherBand(
    aperture: Float,
    onPreviewSurfaceCreated: (Surface, Int, Int) -> Unit,
    onPreviewSurfaceDestroyed: (Surface) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(aperture)
            .align(Alignment.Center)
            .clip(RectangleShape),
    ) {
        SurfaceViewHost(
            modifier = Modifier.fillMaxSize(),
            onSurfaceCreated = onPreviewSurfaceCreated,
            onSurfaceDestroyed = onPreviewSurfaceDestroyed,
        )
    }
}

@Composable
private fun SurfaceViewHost(
    modifier: Modifier,
    onSurfaceCreated: (Surface, Int, Int) -> Unit,
    onSurfaceDestroyed: (Surface) -> Unit,
) {
    AndroidView(
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        val surface = holder.surface
                        val w = holder.surfaceFrame.width()
                        val h = holder.surfaceFrame.height()
                        onSurfaceCreated(surface, w, h)
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        // Surface size changed — could re-notify if needed
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        onSurfaceDestroyed(holder.surface)
                    }
                })
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else Color(0x99333333)
    val fg = if (selected) Color.Black else Color.White
    Text(
        text = label,
        color = fg,
        fontSize = 12.sp,
        modifier = Modifier
            .background(bg, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}
