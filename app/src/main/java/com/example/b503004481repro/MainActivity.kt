package com.example.b503004481repro

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var imageCaptureBtn: Button

    private var imageCapture: ImageCapture? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.preview_view)
        imageCaptureBtn = findViewById(R.id.image_capture_btn)

        if (allPermissionsGranted()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS
            )
        }

        imageCaptureBtn.setOnClickListener {
            lifecycleScope.launch {
                try {
                    val cameraSelectorBack = CameraSelector.DEFAULT_BACK_CAMERA
                    val cameraSelectorFront = CameraSelector.DEFAULT_FRONT_CAMERA
                    
                    Log.d(TAG, "Taking picture back...")
                    val captureBack = bindCameraUseCases(cameraSelectorBack)
                    val resultBack = captureBack.takePicture(
                        cameraSelector = cameraSelectorBack,
                        targetWidth = 1080,
                        targetHeight = 1920,
                        dispatcher = Dispatchers.IO,
                        preTakePicture = { Log.d(TAG, "preTakePicture Back") },
                        postTakePicture = { Log.d(TAG, "postTakePicture Back") }
                    )
                    Log.d(TAG, "Capture back success: ${resultBack.image.width}x${resultBack.image.height}")
                    Toast.makeText(this@MainActivity, "First capture succeeded!", Toast.LENGTH_SHORT).show()

                    // open secondary camera
                    Log.d(TAG, "Opening secondary camera...")
                    val captureFront = bindCameraUseCases(cameraSelectorFront)
                    
                    // capture front
                    Log.d(TAG, "Taking picture front...")
                    val resultFront = captureFront.takePicture(
                        cameraSelector = cameraSelectorFront,
                        targetWidth = 1080,
                        targetHeight = 1920,
                        dispatcher = Dispatchers.IO,
                        preTakePicture = { Log.d(TAG, "preTakePicture Front") },
                        postTakePicture = { Log.d(TAG, "postTakePicture Front") }
                    )
                    Log.d(TAG, "Capture front success: ${resultFront.image.width}x${resultFront.image.height}")
                    
                    Toast.makeText(this@MainActivity, "Both captures succeeded!", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Capture failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    Log.e(TAG, "Capture failed", e)
                }
            }
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            cameraProvider = cameraProviderFuture.get()
            try {
                bindCameraUseCases(cameraSelector)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start camera", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCameraUseCases(selector: CameraSelector): ImageCapture {
        val provider = cameraProvider ?: throw java.lang.IllegalStateException("Camera initialization failed.")

        val preview = Preview.Builder()
            .build()
            .also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

        val newImageCapture = ImageCapture.Builder().build()
        imageCapture = newImageCapture

        try {
            provider.unbindAll()
            provider.bindToLifecycle(
                this@MainActivity, selector, preview, newImageCapture
            )
            return newImageCapture
        } catch (exc: Exception) {
            Log.e(TAG, "Use case binding failed", exc)
            throw exc
        }
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(
            baseContext, it
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<String>, grantResults:
        IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera()
            } else {
                Toast.makeText(this, "Permissions not granted by the user.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    companion object {
        private const val TAG = "ImageCaptureRepro"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA)
    }
}

@JvmInline
value class StableBitmap(val bitmap: Bitmap)

fun CameraSelector.toFacing(): Int = 
    if (this == CameraSelector.DEFAULT_FRONT_CAMERA) 1 else 0

fun Bitmap.rotate(angle: Float, flipHorizontally: Boolean): Bitmap {
    val matrix = android.graphics.Matrix()
    if (flipHorizontally) {
        matrix.postScale(-1f, 1f, width / 2f, height / 2f)
    }
    matrix.postRotate(angle)
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

fun scaleOrCenterCropToTarget(bitmap: Bitmap, targetWidth: Int, targetHeight: Int): Pair<Bitmap, String> {
    val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    return Pair(scaled, "debug_info")
}

data class CameraImageBitmapUiModel(
    val imageBitmap: StableBitmap,
    val facing: Int,
    val height: Int,
    val width: Int
)

data class TakePictureResult(
    val image: CameraImageBitmapUiModel,
    val debugInfos: String
)

suspend fun ImageCapture.takePicture(
    cameraSelector: CameraSelector,
    targetWidth: Int,
    targetHeight: Int,
    dispatcher: CoroutineDispatcher,
    preTakePicture: () -> Unit,
    postTakePicture: () -> Unit,
): TakePictureResult =
    suspendCoroutine { const ->
        val threadExecutor = dispatcher.asExecutor()
        val captureCallback = object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureStarted() {
                super.onCaptureStarted()
                preTakePicture()
            }

            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    image.use {
                        val bitmap = image.toBitmap()
                        val rotatedBitmap = bitmap.rotate(
                            angle = image.imageInfo.rotationDegrees.toFloat(),
                            flipHorizontally = cameraSelector == CameraSelector.DEFAULT_FRONT_CAMERA,
                        )
                        if (rotatedBitmap !== bitmap) {
                            bitmap.recycle()
                        }

                        val (scaledBitmap, debugInfos) = scaleOrCenterCropToTarget(
                            rotatedBitmap,
                            targetWidth,
                            targetHeight,
                        )
                        if (scaledBitmap !== rotatedBitmap) {
                            rotatedBitmap.recycle()
                        }

                        val uiModel = CameraImageBitmapUiModel(
                            imageBitmap = StableBitmap(scaledBitmap),
                            facing = cameraSelector.toFacing(),
                            height = scaledBitmap.height,
                            width = scaledBitmap.width,
                        )
                        postTakePicture()
                        const.resume(
                            TakePictureResult(
                                image = uiModel,
                                debugInfos = debugInfos,
                            ),
                        )
                    }
                } catch (exception: Exception) {
                    const.resumeWithException(exception)
                }
            }

            override fun onError(exception: ImageCaptureException) {
                const.resumeWithException(exception)
            }
        }
        takePicture(threadExecutor, captureCallback)
    }
