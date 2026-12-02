package com.rozhaustech.orientationlab

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private var cameraPermissionGranted by mutableStateOf(false)
    private var micPermissionGranted by mutableStateOf(false)

    private val vm: OrientationViewModel by viewModels {
        object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return OrientationViewModel(applicationContext) as T
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        cameraPermissionGranted = grants[Manifest.permission.CAMERA] == true
        micPermissionGranted = grants[Manifest.permission.RECORD_AUDIO] == true
        vm.setCameraPermissionGranted(cameraPermissionGranted)
        vm.setMicPermissionGranted(micPermissionGranted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        refreshPermissions()
        ensurePermissions()
        vm.applyLaunchOverrides(
            parseOrientationExtra(),
            parseAspectExtra(),
            intent.getBooleanExtra(EXTRA_FORCE_RECORD_CROP, false),
        )
        applyRequestedOrientation()
        reportDisplayRotation()
        if (intent.getBooleanExtra(EXTRA_AUTO_RECORD, false)) {
            window.decorView.postDelayed({ scheduleAutoRecord() }, 900)
        }
        setContent {
            val ui by vm.state.collectAsStateWithLifecycle()
            MaterialTheme(colorScheme = darkColorScheme()) {
                OrientationLabScreen(
                    ui = ui,
                    onPreviewSurfaceCreated = { surface, w, h -> vm.onPreviewSurfaceCreated(surface, w, h) },
                    onPreviewSurfaceDestroyed = { surface -> vm.onPreviewSurfaceDestroyed(surface) },
                    onOrientationMode = { mode -> onOrientationModeSelected(mode) },
                    onAspect = { ratio -> vm.onAspect(ratio) },
                    onToggleRecord = { vm.toggleRecording() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reportDisplayRotation()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyRequestedOrientation()
        reportDisplayRotation()
    }

    private fun onOrientationModeSelected(mode: OrientationMode) {
        if (mode == OrientationMode.LOCK_CURRENT) {
            vm.captureLockFromDisplay(display?.rotation ?: Surface.ROTATION_0)
        }
        vm.onOrientationMode(mode)
        applyRequestedOrientation()
        reportDisplayRotation()
    }

    private fun applyRequestedOrientation() {
        requestedOrientation = vm.activityOrientationRequest()
    }

    private fun reportDisplayRotation() {
        vm.onDisplayRotation(display?.rotation ?: Surface.ROTATION_0)
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    private fun refreshPermissions() {
        cameraPermissionGranted = hasPermission(Manifest.permission.CAMERA)
        micPermissionGranted = hasPermission(Manifest.permission.RECORD_AUDIO)
        vm.setCameraPermissionGranted(cameraPermissionGranted)
        vm.setMicPermissionGranted(micPermissionGranted)
    }

    private fun ensurePermissions() {
        val need = buildList {
            if (!hasPermission(Manifest.permission.CAMERA)) {
                add(Manifest.permission.CAMERA)
            }
            if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
                add(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (need.isNotEmpty()) {
            permissionLauncher.launch(need.toTypedArray())
        }
    }

    private fun hasPermission(perm: String): Boolean =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    private fun parseOrientationExtra(): OrientationMode? = when (intent.getStringExtra(EXTRA_ORIENT)) {
        "PORTRAIT" -> OrientationMode.PORTRAIT
        "LANDSCAPE" -> OrientationMode.LANDSCAPE
        "AUTO" -> OrientationMode.AUTO
        else -> null
    }

    private fun parseAspectExtra(): FrameGuideRatio? = intent.getStringExtra(EXTRA_ASPECT)?.let { name ->
        runCatching { FrameGuideRatio.valueOf(name) }.getOrNull()
    }

    private fun scheduleAutoRecord(attempt: Int = 0) {
        val ui = vm.state.value
        val wantAspect = parseAspectExtra()?.label
        val aspectOk = wantAspect == null || ui.previewAspect.label == wantAspect
        if (ui.cameraBound && !ui.recording && aspectOk) {
            window.decorView.postDelayed({
                if (vm.state.value.previewAspect.label == wantAspect && !vm.state.value.recording) {
                    vm.toggleRecording()
                    window.decorView.postDelayed({
                        vm.toggleRecording()
                    }, intent.getLongExtra(EXTRA_AUTO_RECORD_MS, 2_500L))
                }
            }, 900)
            return
        }
        if (attempt < 60) {
            window.decorView.postDelayed({ scheduleAutoRecord(attempt + 1) }, 300)
        }
    }

    companion object {
        const val EXTRA_ORIENT = "lab_orient"
        const val EXTRA_ASPECT = "lab_aspect"
        const val EXTRA_AUTO_RECORD = "lab_auto_record"
        const val EXTRA_AUTO_RECORD_MS = "lab_auto_record_ms"
        const val EXTRA_FORCE_RECORD_CROP = "lab_force_record_crop"
    }
}