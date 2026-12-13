package io.legado.app.feature.zerotier.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.App
import io.legado.app.R
import io.legado.app.feature.zerotier.system.AppLanguageManager
import io.legado.app.ui.theme.AppTheme
import io.legado.app.ui.theme.LegadoTheme
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class QrScannerActivity : ComponentActivity() {

    companion object {
        private const val TAG = "QrScannerActivity"
        const val EXTRA_SCANNED_NETWORK_ID = "extra_scanned_network_id"

        fun createIntent(context: Context): Intent =
            Intent(context, QrScannerActivity::class.java)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageManager.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val appearance = (application as App).appearance
        setContent {
            val stored by appearance.configuration.collectAsStateWithLifecycle()
            val configuration = stored.copy(isSystemDarkTheme = isSystemInDarkTheme()).applyRuntimeOverrides()
            AppTheme(configuration) {
                QrScannerScreen(
                    onClose = { finish() },
                    onNetworkIdScanned = { networkId ->
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(EXTRA_SCANNED_NETWORK_ID, networkId),
                        )
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun QrScannerScreen(
    onClose: () -> Unit,
    onNetworkIdScanned: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val localized = remember(context) { AppLanguageManager.localizedContext(context) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraInitError by remember { mutableStateOf(false) }

    val handledResult = remember { AtomicBoolean(false) }
    var lastInvalidToastMs by remember { mutableStateOf(0L) }
    val analysisExecutor = remember {
        Executors.newSingleThreadExecutor { r -> Thread(r, "ZT-QrAnalyzer").apply { isDaemon = true } }
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdownNow()
        }
    }

    fun handleRawDecodedText(rawText: String?) {
        val networkId = ZeroTierQrDecoder.extractNetworkId(rawText)
        if (networkId != null) {
            if (handledResult.compareAndSet(false, true)) {
                onNetworkIdScanned(networkId)
            }
        } else {
            val now = SystemClock.elapsedRealtime()
            if (now - lastInvalidToastMs > 2000L) {
                lastInvalidToastMs = now
                Toast.makeText(
                    context,
                    localized.getString(R.string.zt_qr_invalid_network_id),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        permissionRequested = true
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        analysisExecutor.execute {
            val decoded = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.let { bmp ->
                        try {
                            ZeroTierQrDecoder.decodeBitmap(bmp)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }.getOrNull()
            ContextCompat.getMainExecutor(context).execute {
                if (decoded != null) {
                    handleRawDecodedText(decoded)
                } else {
                    Toast.makeText(
                        context,
                        localized.getString(R.string.zt_qr_not_found_in_image),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission && !permissionRequested) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (hasCameraPermission && !cameraInitError) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            val providerFuture = ProcessCameraProvider.getInstance(ctx)
                            providerFuture.addListener(
                                {
                                    runCatching {
                                        val provider = providerFuture.get()
                                        val preview = Preview.Builder().build().also {
                                            it.surfaceProvider = surfaceProvider
                                        }
                                        val analysis = ImageAnalysis.Builder()
                                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                            .build()
                                            .also { imageAnalysis ->
                                                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                                    try {
                                                        if (!handledResult.get()) {
                                                            val raw = ZeroTierQrDecoder.decodeImageProxy(imageProxy)
                                                            if (!raw.isNullOrBlank()) {
                                                                ContextCompat.getMainExecutor(ctx).execute {
                                                                    handleRawDecodedText(raw)
                                                                }
                                                            }
                                                        }
                                                    } finally {
                                                        imageProxy.close()
                                                    }
                                                }
                                            }
                                        provider.unbindAll()
                                        val selector = when {
                                            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                                                CameraSelector.DEFAULT_BACK_CAMERA
                                            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                                                CameraSelector.DEFAULT_FRONT_CAMERA
                                            else -> throw IllegalStateException("No camera available")
                                        }
                                        val camera = provider.bindToLifecycle(
                                            lifecycleOwner,
                                            selector,
                                            preview,
                                            analysis,
                                        )
                                        boundCamera = camera
                                        hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                                    }.onFailure { err ->
                                        Log.w("QrScannerActivity", "Failed binding CameraX", err)
                                        cameraInitError = true
                                    }
                                },
                                ContextCompat.getMainExecutor(ctx),
                            )
                        }
                    },
                )

                // Translucent viewfinder overlay with crisp corner brackets using app theme primary color
                val accentColor = LegadoTheme.colorScheme.primary
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val boxSize = minOf(size.width, size.height) * 0.64f
                    val clampedBox = boxSize.coerceIn(180.dp.toPx(), 280.dp.toPx())
                    val left = (size.width - clampedBox) / 2f
                    val top = (size.height - clampedBox) / 2f - 24.dp.toPx()
                    val cornerRadius = 20.dp.toPx()

                    val cutoutPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                rect = Rect(Offset(left, top), Size(clampedBox, clampedBox)),
                                cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                            )
                        )
                    }
                    clipPath(cutoutPath, clipOp = ClipOp.Difference) {
                        drawRect(color = Color.Black.copy(alpha = 0.56f))
                    }

                    val stroke = 4.dp.toPx()
                    val arm = 28.dp.toPx()
                    val right = left + clampedBox
                    val bottom = top + clampedBox
                    // Top-left
                    drawLine(accentColor, Offset(left, top + arm), Offset(left, top + cornerRadius * 0.4f), stroke, StrokeCap.Round)
                    drawLine(accentColor, Offset(left + cornerRadius * 0.4f, top), Offset(left + arm, top), stroke, StrokeCap.Round)
                    // Top-right
                    drawLine(accentColor, Offset(right - arm, top), Offset(right - cornerRadius * 0.4f, top), stroke, StrokeCap.Round)
                    drawLine(accentColor, Offset(right, top + cornerRadius * 0.4f), Offset(right, top + arm), stroke, StrokeCap.Round)
                    // Bottom-left
                    drawLine(accentColor, Offset(left, bottom - arm), Offset(left, bottom - cornerRadius * 0.4f), stroke, StrokeCap.Round)
                    drawLine(accentColor, Offset(left + cornerRadius * 0.4f, bottom), Offset(left + arm, bottom), stroke, StrokeCap.Round)
                    // Bottom-right
                    drawLine(accentColor, Offset(right - arm, bottom), Offset(right - cornerRadius * 0.4f, bottom), stroke, StrokeCap.Round)
                    drawLine(accentColor, Offset(right, bottom - cornerRadius * 0.4f), Offset(right, bottom - arm), stroke, StrokeCap.Round)
                }
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = if (cameraInitError) {
                            stringResource(R.string.zt_qr_camera_unavailable)
                        } else {
                            stringResource(R.string.zt_qr_camera_permission_needed)
                        },
                        color = Color.White,
                        style = LegadoTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                    if (!hasCameraPermission) {
                        Button(
                            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LegadoTheme.colorScheme.primary,
                                contentColor = LegadoTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Text(text = stringResource(R.string.zt_qr_grant_camera))
                        }
                    }
                    FilledTonalButton(
                        onClick = { galleryPickerLauncher.launch("image/*") },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = LegadoTheme.colorScheme.secondaryContainer,
                            contentColor = LegadoTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(text = stringResource(R.string.zt_qr_pick_from_gallery))
                    }
                }
            }

            // Top overlay controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = Color.White,
                    )
                }

                Text(
                    text = stringResource(R.string.zt_scan_qr_code),
                    color = Color.White,
                    style = LegadoTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                if (hasFlashUnit && hasCameraPermission && !cameraInitError) {
                    IconButton(
                        onClick = {
                            val next = !torchEnabled
                            torchEnabled = next
                            boundCamera?.cameraControl?.enableTorch(next)
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(
                                if (torchEnabled) {
                                    LegadoTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
                                } else {
                                    Color.Black.copy(alpha = 0.45f)
                                },
                                CircleShape,
                            ),
                    ) {
                        Icon(
                            imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = stringResource(R.string.zt_qr_toggle_flash),
                            tint = if (torchEnabled) LegadoTheme.colorScheme.onPrimaryContainer else Color.White,
                        )
                    }
                } else {
                    Spacer(Modifier.size(44.dp))
                }
            }

            // Bottom hint & gallery picker
            if (hasCameraPermission && !cameraInitError) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.zt_qr_scan_hint),
                        color = Color.White.copy(alpha = 0.88f),
                        style = LegadoTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    FilledTonalButton(
                        onClick = { galleryPickerLauncher.launch("image/*") },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = LegadoTheme.colorScheme.secondaryContainer,
                            contentColor = LegadoTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(text = stringResource(R.string.zt_qr_pick_from_gallery))
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}
