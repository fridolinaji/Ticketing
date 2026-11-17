package id.mdd.ticketing.gate.ui

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐ Pemindai QR tiket.
 *
 * ⭐ ML Kit **bundled** (bukan Play Services) ⇒ pemindaian tetap jalan di
 * tablet tanpa koneksi internet — syarat device gerbang di lokasi.
 *
 * `onQrDetected` dipanggil sekali per kode QR (dibatasi `AtomicBoolean`
 * supaya tidak ter-trigger berulang saat frame berikutnya).
 */
@Composable
fun QrScannerView(
    modifier: Modifier = Modifier,
    onQrDetected: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner: BarcodeScanner = remember { BarcodeScanning.getClient() }
    val consumed = remember { AtomicBoolean(false) }

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            scanner.close()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }

            val providerFuture = ProcessCameraProvider.getInstance(ctx)

            providerFuture.addListener({
                try {
                    val provider = providerFuture.get()

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    analysis.setAnalyzer(executor) { proxy ->
                        processFrame(proxy, scanner, consumed, onQrDetected)
                    }

                    provider.unbindAll()
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                } catch (e: Exception) {
                    Log.e("QrScannerView", "Gagal menjalankan kamera", e)
                }
            }, ContextCompat.getMainExecutor(ctx))

            previewView
        },
    )
}

private fun processFrame(
    proxy: ImageProxy,
    scanner: BarcodeScanner,
    consumed: AtomicBoolean,
    onQrDetected: (String) -> Unit,
) {
    val mediaImage = proxy.image
    if (mediaImage == null || consumed.get()) {
        proxy.close()
        return
    }

    val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)

    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            barcodes.firstOrNull { it.rawValue != null }?.let { barcode ->
                if (consumed.compareAndSet(false, true)) {
                    onQrDetected(barcode.rawValue.orEmpty())
                }
            }
        }
        .addOnCompleteListener { proxy.close() }
}
