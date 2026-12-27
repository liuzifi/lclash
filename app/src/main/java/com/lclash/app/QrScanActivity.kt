package com.lclash.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.CaptureManager
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.ScanOptions
import com.lclash.app.ui.I18n
import com.lclash.app.ui.Strings
import com.lclash.app.util.QrUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Launches the in-app QR scanner and returns its decoded text, or null when cancelled. */
class QrScanContract : ActivityResultContract<Unit, String?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(context, QrScanActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): String? {
        if (resultCode != Activity.RESULT_OK) return null
        return intent?.getStringExtra(Intents.Scan.RESULT)?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * Full-screen QR scanner with a camera preview, flashlight, and a gallery entry that
 * decodes a QR code from a picked image.
 */
class QrScanActivity : ComponentActivity() {
    private lateinit var strings: Strings
    private lateinit var barcodeView: DecoratedBarcodeView
    private lateinit var capture: CaptureManager
    private lateinit var torchButton: ImageButton
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var torchOn = false
    private var finishedWithResult = false

    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) decodeImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        strings = I18n.forLanguage(AppGraph.repository.settings.value.language)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(R.layout.activity_qr_scan)

        val root = findViewById<View>(R.id.qr_root)
        val topBar = findViewById<View>(R.id.qr_top_bar)
        val bottomBar = findViewById<View>(R.id.qr_bottom_bar)
        val topPadding = topBar.paddingTop
        val bottomPadding = bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            topBar.setPadding(
                topBar.paddingLeft, topPadding + bars.top,
                topBar.paddingRight, topBar.paddingBottom,
            )
            bottomBar.setPadding(
                bottomBar.paddingLeft, bottomBar.paddingTop,
                bottomBar.paddingRight, bottomPadding + bars.bottom,
            )
            insets
        }

        barcodeView = findViewById(R.id.qr_barcode_view)
        barcodeView.statusView?.visibility = View.GONE
        barcodeView.viewFinder?.setLaserVisibility(false)

        val closeButton = findViewById<ImageButton>(R.id.qr_close)
        closeButton.contentDescription = strings["qr.close"]
        closeButton.setOnClickListener { finish() }

        torchButton = findViewById(R.id.qr_torch)
        updateTorchButton()
        torchButton.setOnClickListener {
            torchOn = !torchOn
            if (torchOn) barcodeView.setTorchOn() else barcodeView.setTorchOff()
            updateTorchButton()
        }

        val galleryButton = findViewById<View>(R.id.qr_gallery)
        findViewById<TextView>(R.id.qr_prompt).text = strings["qr.prompt"]
        findViewById<TextView>(R.id.qr_gallery_label).text = strings["qr.fromImage"]
        galleryButton.contentDescription = strings["qr.fromImage"]
        galleryButton.setOnClickListener { imagePicker.launch(arrayOf("image/*")) }

        val scanIntent = Intent().apply {
            action = Intents.Scan.ACTION
            putExtra(Intents.Scan.FORMATS, ScanOptions.QR_CODE)
            putExtra(Intents.Scan.BEEP_ENABLED, false)
            putExtra(Intents.Scan.ORIENTATION_LOCKED, false)
            putExtra(Intents.Scan.SHOW_MISSING_CAMERA_PERMISSION_DIALOG, true)
            putExtra(Intents.Scan.MISSING_CAMERA_PERMISSION_DIALOG_MESSAGE, strings["dash.cameraDenied"])
        }
        capture = CaptureManager(this, barcodeView)
        capture.initializeFromIntent(scanIntent, savedInstanceState)
        capture.decode()
    }

    private fun updateTorchButton() {
        torchButton.setImageResource(if (torchOn) R.drawable.ic_qr_flash_on else R.drawable.ic_qr_flash_off)
        torchButton.contentDescription = strings["qr.torch"]
    }

    private fun decodeImage(uri: Uri) {
        scope.launch {
            val text = withContext(Dispatchers.IO) { QrUtils.decodeImage(this@QrScanActivity, uri) }
                ?.trim()
                .orEmpty()
            if (text.isEmpty()) {
                Toast.makeText(this@QrScanActivity, strings["qr.notFound"], Toast.LENGTH_SHORT).show()
            } else {
                finishWithResult(text)
            }
        }
    }

    private fun finishWithResult(text: String) {
        if (finishedWithResult || isFinishing) return
        finishedWithResult = true
        val data = Intent().apply {
            putExtra(Intents.Scan.RESULT, text)
            putExtra(Intents.Scan.RESULT_FORMAT, BarcodeFormat.QR_CODE.name)
        }
        setResult(Activity.RESULT_OK, data)
        finish()
    }

    override fun onResume() {
        super.onResume()
        capture.onResume()
    }

    override fun onPause() {
        if (torchOn) {
            barcodeView.setTorchOff()
            torchOn = false
            updateTorchButton()
        }
        capture.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        capture.onDestroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        capture.onSaveInstanceState(outState)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        capture.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        barcodeView.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event)
}
