package com.rajdipdhar.frontlit.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.data.Settings

@Composable
fun FrontlitRoot(model: CameraViewModel, settings: Settings, onViewfinderVisible: (Boolean) -> Unit) {
    val context = LocalContext.current
    fun granted() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    var hasCamera by remember { mutableStateOf(granted()) }
    var galleryOpen by rememberSaveable { mutableStateOf(false) }
    // Permission can be changed in system settings while the app is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasCamera = granted() }

    if (!hasCamera) {
        PermissionScreen(onResult = { hasCamera = it })
        return
    }

    LifecycleResumeEffect(galleryOpen) {
        model.setActive(!galleryOpen)
        onPauseOrDispose { model.setActive(false) }
    }
    LaunchedEffect(galleryOpen) { onViewfinderVisible(!galleryOpen) }

    Box(Modifier.fillMaxSize().background(Palette.Black)) {
        // Out of reach of screen readers too while the gallery covers it.
        Box(if (galleryOpen) Modifier.clearAndSetSemantics { } else Modifier) {
            CameraScreen(model, settings, onOpenGallery = { galleryOpen = true })
        }
        AnimatedVisibility(
            galleryOpen,
            enter = fadeIn() + slideInVertically { it / 12 },
            exit = fadeOut() + slideOutVertically { it / 12 },
        ) {
            GalleryScreen(model, onClose = { galleryOpen = false })
        }
    }
}

@Composable
private fun PermissionScreen(onResult: (Boolean) -> Unit) {
    val activity = LocalActivity.current
    var blocked by rememberSaveable { mutableStateOf(false) }
    var askedAt by rememberSaveable { mutableLongStateOf(0L) }
    var refusedBefore by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onResult(granted)
        // Android no longer asks once it has been refused twice; it then answers at once by itself.
        // Closing the question without answering looks the same, except that it takes a moment.
        val answeredItself = SystemClock.elapsedRealtime() - askedAt < 400
        blocked = !granted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false &&
            (refusedBefore || answeredItself)
    }
    Box(Modifier.fillMaxSize().background(Palette.Black).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(painterResource(R.drawable.ic_mark), null, Modifier.size(56.dp, 67.dp), tint = Color.Unspecified)
            Spacer(Modifier.height(28.dp))
            Text(stringResource(R.string.permission_title), style = MaterialTheme.typography.headlineSmall, color = Palette.Paper)
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(if (blocked) R.string.permission_denied_body else R.string.permission_body),
                style = MaterialTheme.typography.bodyLarge, color = Palette.Muted,
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = {
                    if (blocked) {
                        activity?.startActivity(
                            Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
                        )
                    } else {
                        askedAt = SystemClock.elapsedRealtime()
                        refusedBefore = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
                        request.launch(Manifest.permission.CAMERA)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            ) {
                Text(
                    stringResource(if (blocked) R.string.permission_settings else R.string.permission_allow),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
