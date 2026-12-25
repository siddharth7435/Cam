package com.aether.camera

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraFilter
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

private enum class Mode(val label: String) {
    PHOTO("PHOTO"), MP108("108MP"), NIGHT("NIGHT"), PRO("PRO")
}

private data class ManualSettings(
    var iso: Int? = null,
    var shutterNs: Long? = null,
    var focusDiopter: Float? = null,
    var wb: Int? = null,
    var evIndex: Int = 0,
    var rawEnabled: Boolean = false
)

class MainActivity : AppCompatActivity() {

    // ---- camera engine state ----
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    private var allLenses: List<LensInfo> = emptyList()
    private var candidates: List<LensInfo> = emptyList()
    private var lensIdx: Int = 0

    @Volatile private var mode: Mode = Mode.MP108 // Q3: 108MP default at launch
    @Volatile private var videoMode: Boolean = false
    @Volatile private var busy: Boolean = false
    @Volatile private var brightnessMeanY: Float = 120f
    @Volatile private var lastAnalysisUiMs: Long = 0L

    private var zoomTarget: Float = 1f
    private var minZoomRatio: Float = 1f
    private var maxZoomRatio: Float = 1f
    private var wasEnhancedZoom: Boolean = false

    private val manual = ManualSettings()
    private var peakingEnabled: Boolean = false
    private var currentRawFormat: Int? = null
    private var rawReason: String = ""
    private var evMin: Int = -4
    private var evMax: Int = 4
    private var shutterOptionsList: List<Long> = emptyList()
    private var wbOptions: List<Int?> = listOf(null)
    private var updatingUi: Boolean = false

    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val processingExecutor = Executors.newSingleThreadExecutor()
    private val timerHandler = Handler(Looper.getMainLooper())
    private var recordStartMs: Long = 0L

    // ---- UI refs ----
    private lateinit var previewView: PreviewView
    private lateinit var peakingView: PeakingView
    private lateinit var focusBoxView: FocusBoxView
    private lateinit var histogramView: HistogramView
    private lateinit var statusText: TextView
    private lateinit var processingText: TextView
    private lateinit var modeRow: LinearLayout
    private lateinit var zoomRow: LinearLayout
    private lateinit var manualPanel: LinearLayout
    private lateinit var lensButton: TextView
    private lateinit var shutterButton: TextView
    private lateinit var galleryThumb: ImageView
    private lateinit var videoToggle: TextView
    private lateinit var permissionButton: TextView

    private lateinit var isoSeek: SeekBar
    private lateinit var isoValue: TextView
    private lateinit var shutterSeek: SeekBar
    private lateinit var shutterValue: TextView
    private lateinit var focusSeek: SeekBar
    private lateinit var focusValue: TextView
    private lateinit var wbSeek: SeekBar
    private lateinit var wbValue: TextView
    private lateinit var evSeek: SeekBar
    private lateinit var evValue: TextView
    private lateinit var rawChip: TextView
    private lateinit var peakChip: TextView

    private val modeChips = mutableMapOf<Mode, TextView>()
    private val zoomChips = mutableListOf<Pair<Float, TextView>>()
    private lateinit var scaleDetector: ScaleGestureDetector
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (recording != null) {
                val elapsed = SystemClock.elapsedRealtime() - recordStartMs
                statusText.text = "REC ${fmtTimer(elapsed)}"
                timerHandler.postDelayed(this, 250)
            }
        }
    }

    // ================= lifecycle =================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        val needed = mutableListOf<String>()
        if (!granted(Manifest.permission.CAMERA)) needed += Manifest.permission.CAMERA
        if (!granted(Manifest.permission.RECORD_AUDIO)) needed += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33) {
            if (!granted(Manifest.permission.READ_MEDIA_IMAGES)) needed += Manifest.permission.READ_MEDIA_IMAGES
        } else if (!granted(Manifest.permission.READ_EXTERNAL_STORAGE)) {
            needed += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), REQUEST_PERMS)
        }
        if (granted(Manifest.permission.CAMERA)) {
            startProvider()
        } else {
            permissionButton.visibility = View.VISIBLE
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMS) {
            if (granted(Manifest.permission.CAMERA)) {
                permissionButton.visibility = View.GONE
                startProvider()
            } else {
                permissionButton.visibility = View.VISIBLE
                toast("Camera permission is required")
            }
        }
    }

    override fun onPause() {
        if (recording != null) stopRecording()
        super.onPause()
    }

    override fun onDestroy() {
        timerHandler.removeCallbacks(timerRunnable)
        try { recording?.stop() } catch (e: Exception) { }
        analysisExecutor.shutdownNow()
        processingExecutor.shutdownNow()
        super.onDestroy()
    }

    // ================= UI construction =================

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).roundToInt()
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun roundedBg(color: Int, radiusDp: Float = 16f): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            setStroke(dp(1), 0x33FFFFFF)
        }
    }

    private fun styleChip(tv: TextView, selected: Boolean) {
        tv.background = roundedBg(if (selected) 0xFFF5F2EA.toInt() else 0x80000000.toInt(), 16f)
        tv.setTextColor(if (selected) Color.BLACK else 0xFFF5F2EA.toInt())
    }

    private fun makeChip(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isClickable = true
            setTypeface(typeface, Typeface.NORMAL)
        }
    }

    private fun chipParams(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.marginStart = dp(4)
        lp.marginEnd = dp(4)
        return lp
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        previewView = PreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomTarget *= detector.scaleFactor
                applyZoomLive()
                return true
            }
        })
        previewView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y; downTime = event.eventTime
                }
                MotionEvent.ACTION_UP -> {
                    val dt = event.eventTime - downTime
                    val dist = kotlin.math.hypot((event.x - downX).toDouble(), (event.y - downY).toDouble())
                    if (dt < 300 && dist < dp(28)) {
                        focusAt(event.x, event.y)
                    }
                }
            }
            true
        }
        root.addView(previewView)

        peakingView = PeakingView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        root.addView(peakingView)

        focusBoxView = FocusBoxView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(focusBoxView)

        histogramView = HistogramView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(158), dp(64)).apply {
                gravity = Gravity.TOP or Gravity.START
                topMargin = dp(58)
                marginStart = dp(12)
            }
            visibility = View.GONE
        }
        root.addView(histogramView)

        // Top bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(6))
        }
        val wordmark = TextView(this).apply {
            text = "AETHER"
            textSize = 16f
            letterSpacing = 0.22f
            setTextColor(0xFFF5F2EA.toInt())
            setTypeface(typeface, Typeface.BOLD)
        }
        topBar.addView(wordmark)
        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(spacer)
        videoToggle = makeChip("VIDEO").apply {
            setOnClickListener { toggleVideoMode() }
        }
        topBar.addView(videoToggle, chipParams())
        val infoChip = makeChip("INFO").apply {
            setOnClickListener { showCapabilities() }
        }
        topBar.addView(infoChip, chipParams())
        styleChip(videoToggle, false)
        styleChip(infoChip, false)
        root.addView(
            topBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.TOP }
        )

        statusText = TextView(this).apply {
            textSize = 11.5f
            setTextColor(0xFFF5F2EA.toInt())
            background = roundedBg(0x66000000, 12f)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            gravity = Gravity.CENTER
            maxLines = 2
        }
        root.addView(
            statusText,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(60)
            }
        )

        processingText = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFF5F2EA.toInt())
            background = roundedBg(0xAA000000.toInt(), 14f)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(
            processingText,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
        )

        permissionButton = TextView(this).apply {
            text = "Grant camera permission"
            textSize = 14f
            setTextColor(Color.BLACK)
            background = roundedBg(0xFFF5F2EA.toInt(), 14f)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            isClickable = true
            visibility = View.GONE
            setOnClickListener {
                ActivityCompat.requestPermissions(
                    this@MainActivity,
                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                    REQUEST_PERMS
                )
            }
        }
        root.addView(
            permissionButton,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
        )

        // Manual (Pro) panel
        manualPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xB3000000.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(8))
            visibility = View.GONE
        }
        buildManualPanel(manualPanel)
        root.addView(
            manualPanel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM
                bottomMargin = dp(158)
            }
        )

        // Bottom stack: zoom chips / mode bar / shutter row
        val bottomStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(12))
        }
        zoomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottomStack.addView(zoomRow)

        modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(9)
            layoutParams = lp
        }
        for (m in Mode.values()) {
            val chip = makeChip(m.label)
            chip.setOnClickListener { setMode(m) }
            modeChips[m] = chip
            styleChip(chip, m == mode)
            modeRow.addView(chip, chipParams())
        }
        bottomStack.addView(modeRow)

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        galleryThumb = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundedBg(0xFF1A1A1E.toInt(), 12f)
            if (Build.VERSION.SDK_INT >= 31) clipToOutline = true
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@MainActivity, GalleryActivity::class.java))
            }
        }
        bottomRow.addView(galleryThumb)
        val sp1 = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bottomRow.addView(sp1)

        val shutterRing = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF111114.toInt())
            setStroke(dp(3), 0xFFF5F2EA.toInt())
        }
        shutterButton = TextView(this).apply {
            text = "●"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(0xFFF5F2EA.toInt())
            background = shutterRing
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(80))
            isClickable = true
            setOnClickListener { onShutter() }
        }
        bottomRow.addView(shutterButton)
        val sp2 = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bottomRow.addView(sp2)

        lensButton = makeChip("LENS").apply {
            setOnClickListener { cycleLens() }
        }
        styleChip(lensButton, false)
        bottomRow.addView(lensButton)
        bottomStack.addView(bottomRow)

        root.addView(
            bottomStack,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.BOTTOM }
        )

        setContentView(root)
    }

    private fun buildManualPanel(panel: LinearLayout) {
        fun row(label: String): Pair<SeekBar, TextView> {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val name = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(0xFFF5F2EA.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(62), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val seek = SeekBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            }
            val value = TextView(this).apply {
                textSize = 12f
                setTextColor(0xFFE8C86A.toInt())
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            r.addView(name); r.addView(seek); r.addView(value)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(2); lp.bottomMargin = dp(2)
            panel.addView(r, lp)
            return seek to value
        }

        val iso = row("ISO"); isoSeek = iso.first; isoValue = iso.second
        val sh = row("SHUTTER"); shutterSeek = sh.first; shutterValue = sh.second
        val fo = row("FOCUS"); focusSeek = fo.first; focusValue = fo.second
        val wb = row("WB"); wbSeek = wb.first; wbValue = wb.second
        val ev = row("EV"); evSeek = ev.first; evValue = ev.second

        val toggles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        rawChip = makeChip("RAW n/a").apply {
            setOnClickListener { onRawChipClicked() }
        }
        peakChip = makeChip("PEAKING").apply {
            setOnClickListener {
                peakingEnabled = !peakingEnabled
                styleChip(peakChip, peakingEnabled)
                peakingView.visibility =
                    if (peakingEnabled && mode == Mode.PRO && !videoMode) View.VISIBLE else View.GONE
                if (!peakingEnabled) peakingView.clear()
            }
        }
        toggles.addView(rawChip, chipParams())
        toggles.addView(peakChip, chipParams())
        styleChip(rawChip, false)
        styleChip(peakChip, false)
        panel.addView(toggles)

        isoSeek.setOnSeekBarChangeListener(sliderListener { applyManualFromSliders() })
        shutterSeek.setOnSeekBarChangeListener(sliderListener { applyManualFromSliders() })
        focusSeek.setOnSeekBarChangeListener(sliderListener { applyManualFromSliders() })
        wbSeek.setOnSeekBarChangeListener(sliderListener { applyManualFromSliders() })
        evSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !updatingUi) {
                    manual.evIndex = progress + evMin
                    evValue.text = String.format(Locale.US, "idx %+d", manual.evIndex)
                    camera?.cameraControl?.setExposureCompensationIndex(manual.evIndex)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun sliderListener(onStop: () -> Unit): SeekBar.OnSeekBarChangeListener {
        return object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!updatingUi) updateManualLabels()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                if (!updatingUi) onStop()
            }
        }
    }

    // ================= preferences / capabilities =================

    private fun granted(perm: String): Boolean =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    /** Camera2 ID for a CameraX CameraInfo (CameraX 1.5 API), or null if unavailable. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun xCameraId(info: CameraInfo): String? {
        return try {
            Camera2CameraInfo.from(info).cameraId
        } catch (e: Exception) {
            null
        }
    }

    private fun currentLens(): LensInfo? = candidates.getOrNull(lensIdx)

    private fun mainIndex(): Int {
        var best = -1
        var bestMp = -1.0
        for ((i, l) in candidates.withIndex()) {
            if (!l.isFront && l.eqFocalMm >= 18f && l.eqFocalMm < 35f && l.maxMegapixels > bestMp) {
                bestMp = l.maxMegapixels
                best = i
            }
        }
        if (best < 0) {
            for ((i, l) in candidates.withIndex()) {
                if (!l.isFront && l.maxMegapixels > bestMp) {
                    bestMp = l.maxMegapixels
                    best = i
                }
            }
        }
        return best
    }

    private fun uwIndex(): Int {
        var best = -1
        var bestEq = Float.MAX_VALUE
        for ((i, l) in candidates.withIndex()) {
            if (!l.isFront && l.eqFocalMm < 20f && l.eqFocalMm < bestEq) {
                bestEq = l.eqFocalMm
                best = i
            }
        }
        return best
    }

    private fun startProvider() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                allLenses = CameraCapabilities.probe(this)
                val xIds = provider.availableCameraInfos.mapNotNull { xCameraId(it) }.toSet()
                var pool = allLenses.filter { it.cameraId in xIds }
                if (pool.isEmpty()) pool = allLenses
                val physical = pool.filter { !it.isLogical }
                if (physical.any { !it.isFront }) pool = physical
                candidates = pool
                if (candidates.isEmpty()) {
                    statusText.text = "No camera available on this device"
                    return@addListener
                }
                lensIdx = mainIndex().takeIf { it >= 0 } ?: 0
                zoomTarget = 1f
                bindCamera()
                loadLatestThumb()
            } catch (e: Exception) {
                Log.e("AETHER", "Camera init failed", e)
                statusText.text = "Camera init failed: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun showCapabilities() {
        val text = if (allLenses.isEmpty()) {
            "Capability probe has not run yet."
        } else {
            CameraCapabilities.describeAll(allLenses) +
                "\n\n---\n\nAETHER only enables controls your HAL reports above. " +
                "Unsupported items are shown as unavailable, never faked."
        }
        AlertDialog.Builder(this)
            .setTitle("Camera capabilities (live HAL probe)")
            .setMessage(text)
            .setPositiveButton("Close", null)
            .show()
    }

    // ================= CameraX binding =================

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindCamera() {
        val provider = cameraProvider ?: return
        val lens = currentLens() ?: return

        val previewBuilder = Preview.Builder()
        val captureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(95)

        // Capture resolution strategy per mode.
        val targetSize: Size? = when (mode) {
            Mode.MP108 -> lens.maxJpegSize ?: lens.typicalSize
            else -> lens.typicalSize ?: lens.maxJpegSize
        }
        if (targetSize != null) {
            val strategy = ResolutionStrategy(
                targetSize,
                if (mode == Mode.MP108) {
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                } else {
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                }
            )
            val selector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(strategy)
                .setAllowedResolutionMode(
                    if (mode == Mode.MP108) {
                        ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                    } else {
                        ResolutionSelector.PREFER_CAPTURE_RATE_OVER_HIGHER_RESOLUTION
                    }
                )
                .build()
            captureBuilder.setResolutionSelector(selector)
        }

        // RAW output format (CameraX 1.5): only when asked and offered.
        currentRawFormat = null
        rawReason = ""
        if (mode == Mode.PRO && manual.rawEnabled) {
            val info = provider.availableCameraInfos.firstOrNull { xCameraId(it) == lens.cameraId }
            if (info == null) {
                rawReason = "camera info unavailable"
            } else {
                try {
                    val formats = ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats
                    currentRawFormat = when {
                        formats.contains(ImageCapture.OUTPUT_FORMAT_RAW_JPEG) ->
                            ImageCapture.OUTPUT_FORMAT_RAW_JPEG
                        formats.contains(ImageCapture.OUTPUT_FORMAT_RAW) ->
                            ImageCapture.OUTPUT_FORMAT_RAW
                        else -> null
                    }
                    if (currentRawFormat == null) rawReason = "RAW format not offered by HAL for this camera"
                } catch (e: Exception) {
                    rawReason = "RAW check failed"
                }
            }
            if (currentRawFormat != null) {
                captureBuilder.setOutputFormat(currentRawFormat!!)
            }
        }

        val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
        previewBuilder.setTargetRotation(rotation)
        captureBuilder.setTargetRotation(rotation)

        val analysisUseCase = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()
            )
            .setTargetRotation(rotation)
            .build()
        analysisUseCase.setAnalyzer(analysisExecutor, ImageAnalysis.Analyzer { image -> analyzeFrame(image) })

        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.UHD))
            .build()
        val videoUseCase = VideoCapture.withOutput(recorder)

        // Manual Camera2 interop (only values the HAL actually supports).
        val hasManual = lens.manualSensor &&
            (manual.iso != null || manual.shutterNs != null ||
                manual.focusDiopter != null || manual.wb != null)
        if (hasManual) {
            applyInteropTo(previewBuilder)
            applyInteropTo(captureBuilder)
        }

        val hasXInfo = provider.availableCameraInfos.any { xCameraId(it) == lens.cameraId }
        val lensCameraFilter = object : CameraFilter {
            override fun filter(cameraInfos: MutableList<CameraInfo>): MutableList<CameraInfo> {
                return cameraInfos.filter { xCameraId(it) == lens.cameraId }.toMutableList()
            }
        }
        val selector = if (hasXInfo) {
            CameraSelector.Builder().addCameraFilter(lensCameraFilter).build()
        } else {
            CameraSelector.Builder()
                .requireLensFacing(
                    if (lens.isFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                )
                .build()
        }

        val previewUseCase = previewBuilder.build()
        previewUseCase.setSurfaceProvider(previewView.surfaceProvider)
        val captureUseCase = captureBuilder.build()

        try {
            provider.unbindAll()
            val bound = provider.bindToLifecycle(
                this, selector, previewUseCase, captureUseCase,
                analysisUseCase, videoUseCase
            )
            onBound(bound, videoUseCase, captureUseCase)
        } catch (e: Exception) {
            Log.e("AETHER", "Full bind failed, retrying minimal", e)
            try {
                provider.unbindAll()
                manual.rawEnabled = false
                val plainCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setJpegQuality(95)
                    .setTargetRotation(rotation)
                    .build()
                val plainVideo = VideoCapture.withOutput(
                    Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.FHD))
                        .build()
                )
                val preview2 = Preview.Builder().setTargetRotation(rotation).build()
                preview2.setSurfaceProvider(previewView.surfaceProvider)
                val bound = provider.bindToLifecycle(
                    this, selector, preview2, plainCapture,
                    analysisUseCase, plainVideo
                )
                currentRawFormat = null
                onBound(bound, plainVideo, plainCapture)
            } catch (e2: Exception) {
                Log.e("AETHER", "Minimal bind failed", e2)
                statusText.text = "Camera failed to start: ${e2.message}"
            }
        }
        refreshZoomChips()
        updateManualPanelForLens(lens)
        updateStatusLine()
        lensButton.text = lens.shortLabel()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applyInteropTo(builder: Any) {
        val ext: Camera2Interop.Extender<*> = when (builder) {
            is Preview.Builder -> Camera2Interop.Extender(builder)
            is ImageCapture.Builder -> Camera2Interop.Extender(builder)
            else -> return
        }
        val lens = currentLens() ?: return
        val m = manual
        if (m.iso != null || m.shutterNs != null) {
            ext.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            m.iso?.let { iso ->
                val clamped = iso.coerceIn(lens.isoMin ?: iso, lens.isoMax ?: iso)
                ext.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, clamped)
            }
            m.shutterNs?.let { ns ->
                val clamped = ns.coerceIn(lens.exposureMinNs.coerceAtLeast(1L), lens.exposureMaxNs)
                ext.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, clamped)
                ext.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, clamped)
            }
        }
        m.focusDiopter?.let { d ->
            if (lens.minFocusDistance > 0f) {
                ext.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                ext.setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    d.coerceIn(0f, lens.minFocusDistance)
                )
            }
        }
        m.wb?.let { wb ->
            if (lens.awbModes.contains(wb)) {
                ext.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wb)
            }
        }
    }

    private fun onBound(
        bound: Camera,
        video: VideoCapture<Recorder>,
        capture: ImageCapture
    ) {
        camera = bound
        videoCapture = video
        imageCapture = capture
        bound.cameraInfo.zoomState.observe(this) { zs ->
            minZoomRatio = zs.minZoomRatio
            maxZoomRatio = zs.maxZoomRatio
            applyZoomLive()
        }
        val range = bound.cameraInfo.exposureState.exposureCompensationRange
        if (range != null) {
            evMin = range.lower
            evMax = range.upper
        }
        if (manual.evIndex != 0) {
            bound.cameraControl.setExposureCompensationIndex(manual.evIndex)
        }
        applyZoomLive()
    }

    // ================= modes / lens / zoom =================

    private fun setMode(m: Mode) {
        if (recording != null) { toast("Stop recording first"); return }
        if (busy) { toast("Processing…"); return }
        mode = m
        for ((key, chip) in modeChips) styleChip(chip, key == m)
        val pro = m == Mode.PRO && !videoMode
        manualPanel.visibility = if (pro) View.VISIBLE else View.GONE
        histogramView.visibility = if (pro) View.VISIBLE else View.GONE
        peakingView.visibility =
            if (pro && peakingEnabled) View.VISIBLE else View.GONE
        if (!pro) peakingView.clear()
        bindCamera()
    }

    private fun toggleVideoMode() {
        if (recording != null) { toast("Stop recording first"); return }
        videoMode = !videoMode
        styleChip(videoToggle, videoMode)
        modeRow.visibility = if (videoMode) View.GONE else View.VISIBLE
        manualPanel.visibility = if (!videoMode && mode == Mode.PRO) View.VISIBLE else View.GONE
        histogramView.visibility = if (!videoMode && mode == Mode.PRO) View.VISIBLE else View.GONE
        peakingView.visibility =
            if (!videoMode && mode == Mode.PRO && peakingEnabled) View.VISIBLE else View.GONE
        updateStatusLine()
    }

    private fun cycleLens() {
        if (recording != null) { toast("Stop recording first"); return }
        if (busy || candidates.isEmpty()) return
        lensIdx = (lensIdx + 1) % candidates.size
        zoomTarget = 1f
        bindCamera()
    }

    private fun refreshZoomChips() {
        zoomRow.removeAllViews()
        zoomChips.clear()
        val lens = currentLens() ?: return
        val values = mutableListOf<Float>()
        if (uwIndex() >= 0 && !lens.isFront) values += 0.5f
        values += 1f
        if (lens.isFront) {
            values += listOf(2f, 5f, 10f)
        } else {
            values += listOf(2f, 5f, 10f, 30f, 60f, 100f, 200f)
        }
        for (v in values) {
            val chip = makeChip(chipText(v))
            chip.setOnClickListener { applyZoomChip(v) }
            zoomChips += v to chip
            zoomRow.addView(chip, chipParams())
        }
        highlightZoomChip()
    }

    private fun chipText(v: Float): String =
        if (v < 1f) "0.5×" else "${v.toInt()}×"

    private fun effectiveMagnification(): Float {
        val lens = currentLens()
        val uwFactor = if (lens != null && !lens.isFront && lens.eqFocalMm < 20f) 0.5f else 1f
        return zoomTarget * uwFactor
    }

    private fun highlightZoomChip() {
        if (zoomChips.isEmpty()) return
        val eff = effectiveMagnification()
        var best: Pair<Float, TextView>? = null
        var bestDiff = Float.MAX_VALUE
        for (pair in zoomChips) {
            val d = abs(ln((eff / pair.first).coerceAtLeast(0.001f)))
            if (d < bestDiff) {
                bestDiff = d
                best = pair
            }
        }
        for ((_, chip) in zoomChips) styleChip(chip, chip == best?.second)
    }

    private fun applyZoomChip(chip: Float) {
        val lens = currentLens() ?: return
        when {
            chip < 1f -> {
                val uw = uwIndex()
                if (uw >= 0 && lensIdx != uw) {
                    lensIdx = uw
                    zoomTarget = 1f
                    bindCamera()
                } else {
                    zoomTarget = 1f
                    applyZoomLive()
                }
            }
            chip == 1f -> {
                if (lens.isFront) {
                    zoomTarget = 1f
                    applyZoomLive()
                } else {
                    val m = mainIndex()
                    if (m >= 0 && lensIdx != m) {
                        lensIdx = m
                        zoomTarget = 1f
                        bindCamera()
                    } else {
                        zoomTarget = 1f
                        applyZoomLive()
                    }
                }
            }
            else -> {
                if (lens.isFront) {
                    zoomTarget = chip
                    applyZoomLive()
                } else {
                    val m = mainIndex()
                    if (m >= 0 && lensIdx != m) {
                        lensIdx = m
                        zoomTarget = chip
                        bindCamera()
                    } else {
                        zoomTarget = chip
                        applyZoomLive()
                    }
                }
            }
        }
    }

    private fun applyZoomLive() {
        val maxKnown = if (maxZoomRatio > minZoomRatio) maxZoomRatio else Float.MAX_VALUE
        zoomTarget = zoomTarget.coerceIn(minZoomRatio, maxKnown)
        try {
            camera?.cameraControl?.setZoomRatio(zoomTarget)
        } catch (e: Exception) {
            // Zoom may be temporarily unavailable during rebind.
        }
        highlightZoomChip()
        val enhanced = zoomTarget > 30f && effectiveMagnification() > 30f
        if (enhanced != wasEnhancedZoom) {
            wasEnhancedZoom = enhanced
            updateStatusLine()
        }
    }

    private fun focusAt(x: Float, y: Float) {
        if (manual.focusDiopter != null) {
            toast("Manual focus active")
            return
        }
        try {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                .addPoint(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            camera?.cameraControl?.startFocusAndMetering(action)
            focusBoxView.showAt(x, y)
        } catch (e: Exception) {
            Log.w("AETHER", "focus failed", e)
        }
    }

    // ================= manual panel =================

    private fun shutterLabel(ns: Long): String {
        return if (ns >= 1_000_000_000L) {
            val s = ns / 1e9
            if (s == s.toLong().toDouble()) "${s.toLong()}s" else String.format(Locale.US, "%.1fs", s)
        } else {
            "1/${(1e9 / ns).roundToInt()}"
        }
    }

    private fun buildShutterOptions(lens: LensInfo): List<Long> {
        val fractions = listOf(8000, 4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2)
            .map { 1_000_000_000L / it }
        val seconds = listOf(1L, 2L, 4L, 8L, 16L, 32L).map { it * 1_000_000_000L }
        return (fractions + seconds)
            .filter { it >= lens.exposureMinNs && it <= lens.exposureMaxNs }
            .sorted()
    }

    private fun updateManualPanelForLens(lens: LensInfo) {
        updatingUi = true
        try {
            // ISO
            if (lens.manualSensor && lens.isoMin != null && lens.isoMax != null) {
                isoSeek.isEnabled = true
                isoSeek.max = (lens.isoMax - lens.isoMin + 1).coerceAtLeast(0)
                isoSeek.progress = manual.iso?.let { (it - lens.isoMin + 1).coerceIn(0, isoSeek.max) } ?: 0
            } else {
                isoSeek.isEnabled = false
                isoSeek.max = 0
                isoSeek.progress = 0
            }

            // Shutter
            shutterOptionsList = if (lens.manualSensor) buildShutterOptions(lens) else emptyList()
            if (shutterOptionsList.isNotEmpty()) {
                shutterSeek.isEnabled = true
                shutterSeek.max = shutterOptionsList.size // +1 for AUTO at 0
                val idx = manual.shutterNs?.let { shutterOptionsList.indexOf(it) } ?: -1
                shutterSeek.progress = if (idx >= 0) idx + 1 else 0
            } else {
                shutterSeek.isEnabled = false
                shutterSeek.max = 0
                shutterSeek.progress = 0
            }

            // Focus
            if (lens.minFocusDistance > 0f) {
                focusSeek.isEnabled = true
                focusSeek.max = 100
                val d = manual.focusDiopter
                focusSeek.progress = if (d == null) 0 else ((d / lens.minFocusDistance) * 100).roundToInt().coerceIn(0, 100)
            } else {
                focusSeek.isEnabled = false
                focusSeek.max = 0
                focusSeek.progress = 0
            }

            // WB
            wbOptions = listOf(null) + lens.awbModes.filter {
                it != CameraMetadata.CONTROL_AWB_MODE_AUTO &&
                    it != CameraMetadata.CONTROL_AWB_MODE_OFF
            }
            if (wbOptions.size > 1) {
                wbSeek.isEnabled = true
                wbSeek.max = wbOptions.size - 1
                val idx = wbOptions.indexOf(manual.wb)
                wbSeek.progress = if (idx >= 0) idx else 0
            } else {
                wbSeek.isEnabled = false
                wbSeek.max = 0
                wbSeek.progress = 0
            }

            // EV
            evSeek.isEnabled = true
            evSeek.max = (evMax - evMin).coerceAtLeast(0)
            evSeek.progress = (manual.evIndex - evMin).coerceIn(0, evSeek.max)

            // RAW chip
            val rawLabel = when {
                currentRawFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG -> "RAW+JPEG"
                currentRawFormat == ImageCapture.OUTPUT_FORMAT_RAW -> "RAW"
                mode == Mode.PRO && manual.rawEnabled -> "RAW n/a"
                !lens.rawCapable -> "RAW n/a"
                else -> "RAW"
            }
            rawChip.text = rawLabel
            styleChip(rawChip, manual.rawEnabled && currentRawFormat != null)
        } finally {
            updatingUi = false
        }
        updateManualLabels()
    }

    private fun updateManualLabels() {
        val lens = currentLens()
        val isoMinNow = lens?.isoMin
        if (isoMinNow == null) {
            isoValue.text = "n/a"
        } else {
            isoValue.text = if (isoSeek.progress == 0) "AUTO" else (isoMinNow + isoSeek.progress - 1).toString()
        }
        shutterValue.text = if (shutterSeek.progress == 0 || shutterOptionsList.isEmpty()) {
            "AUTO"
        } else {
            val idx = (shutterSeek.progress - 1).coerceIn(0, shutterOptionsList.size - 1)
            shutterLabel(shutterOptionsList[idx])
        }
        focusValue.text = when {
            lens == null || lens.minFocusDistance <= 0f -> "fixed"
            focusSeek.progress == 0 -> "AUTO"
            else -> {
                val d = lens.minFocusDistance * focusSeek.progress / 100f
                if (d <= 0.01f) "∞" else String.format(Locale.US, "%.2fm", 1f / d)
            }
        }
        val wb = wbOptions.getOrNull(wbSeek.progress)
        wbValue.text = if (wb == null) "AUTO" else awbLabel(wb)
        evValue.text = String.format(Locale.US, "idx %+d", manual.evIndex)
    }

    private fun applyManualFromSliders() {
        val lens = currentLens() ?: return
        if (lens.isoMin != null && isoSeek.progress == 0) manual.iso = null
        else if (lens.isoMin != null) manual.iso = lens.isoMin + isoSeek.progress - 1

        if (shutterSeek.progress == 0 || shutterOptionsList.isEmpty()) {
            manual.shutterNs = null
        } else {
            manual.shutterNs = shutterOptionsList[(shutterSeek.progress - 1).coerceIn(0, shutterOptionsList.size - 1)]
        }

        manual.focusDiopter = if (lens.minFocusDistance <= 0f || focusSeek.progress == 0) {
            null
        } else {
            lens.minFocusDistance * focusSeek.progress / 100f
        }

        manual.wb = wbOptions.getOrNull(wbSeek.progress)

        bindCamera()
    }

    private fun onRawChipClicked() {
        val lens = currentLens() ?: return
        if (mode != Mode.PRO) return
        if (!manual.rawEnabled) {
            // Turning on: check capability in next bind; if HAL refuses, bind sets n/a.
            if (!lens.rawCapable) {
                toast("RAW not reported by HAL for this camera")
                return
            }
            manual.rawEnabled = true
            bindCamera()
            if (currentRawFormat == null) {
                manual.rawEnabled = false
                styleChip(rawChip, false)
                toast("RAW unavailable: ${rawReason.ifEmpty { "HAL does not offer a RAW output format" }}")
            } else {
                styleChip(rawChip, true)
            }
        } else {
            manual.rawEnabled = false
            bindCamera()
        }
    }

    private fun manualDescription(): String {
        val isoPart = manual.iso?.toString() ?: "AUTO"
        val shutterPart = manual.shutterNs?.let { shutterLabel(it) } ?: "AUTO"
        val focusPart = manual.focusDiopter?.let {
            if (it <= 0.01f) "inf" else String.format(Locale.US, "%.2fm", 1f / it)
        } ?: "AUTO"
        val wbPart = manual.wb?.let { awbLabel(it) } ?: "AUTO"
        return "ISO $isoPart shutter $shutterPart focus $focusPart WB $wbPart EVidx ${manual.evIndex}"
    }

    // ================= capture =================

    private fun onShutter() {
        if (videoMode) {
            if (recording != null) stopRecording() else startRecording()
            return
        }
        if (busy) return
        if (camera == null || imageCapture == null) {
            toast("Camera not ready")
            return
        }
        when (mode) {
            Mode.PHOTO -> shootStack(
                frameCount = 3,
                evStops = listOf(-2f, 0f, 2f),
                maxLongEdge = 3000,
                options = ProcessingEngine.MergeOptions(
                    contrast = if (effectiveMagnification() > 30f) 1.08f else 1.02f,
                    sharpen = if (effectiveMagnification() > 30f) 0.8f else 0.35f
                ),
                fileTag = "HDR",
                description = "AETHER Photo HDR stack 3 frames",
                extraComment = "HDR bracket merged (3 frames, aligned, exposure-weighted)" +
                    zoomHonestyComment()
            )
            Mode.NIGHT -> shootStack(
                frameCount = 6,
                evStops = List(6) { 0f },
                maxLongEdge = 3500,
                options = ProcessingEngine.MergeOptions(
                    shadowGamma = 0.88f,
                    denoise = true,
                    sharpen = 0.3f
                ),
                fileTag = "NIGHT",
                description = "AETHER Night stack 6 frames",
                extraComment = "Night multi-frame stack (6 frames, aligned, robust mean)" +
                    zoomHonestyComment()
            )
            Mode.MP108 -> shoot108()
            Mode.PRO -> shootPro()
        }
    }

    private fun zoomHonestyComment(): String {
        val eff = effectiveMagnification()
        return if (eff > 30f) {
            "; zoom ${trimNum(eff)}x is digital crop beyond 30x - enhancement applied, no fabricated detail"
        } else {
            "; zoom ${trimNum(eff)}x"
        }
    }

    private fun trimNum(v: Float): String =
        if (v == v.toInt().toFloat()) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

    private fun evIndexForStops(stops: Float): Int {
        // CameraX exposure-compensation index units are device specific;
        // 0.5 EV per index is the most common HAL step. Clamped to range.
        val idx = (stops / 0.5f).roundToInt()
        return idx.coerceIn(evMin, evMax)
    }

    private fun setExposureIndex(index: Int, then: () -> Unit) {
        val cc = camera?.cameraControl
        if (cc == null) {
            then()
            return
        }
        try {
            val future = cc.setExposureCompensationIndex(index)
            future.addListener({ then() }, ContextCompat.getMainExecutor(this))
        } catch (e: Exception) {
            then()
        }
    }

    private fun captureJpegBytes(onDone: (ByteArray) -> Unit, onError: (String) -> Unit) {
        val ic = imageCapture
        if (ic == null) {
            onError("Camera not ready")
            return
        }
        ic.takePicture(
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    var bytes: ByteArray? = null
                    var error: String? = null
                    try {
                        val buffer = image.planes[0].buffer
                        bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                    } catch (e: Exception) {
                        error = e.message ?: "capture failed"
                    } finally {
                        image.close()
                    }
                    // Callback after close(): burst sequencing starts the next
                    // capture only once this frame's buffer is released.
                    if (bytes != null) onDone(bytes) else onError(error ?: "capture failed")
                }

                override fun onError(exception: ImageCaptureException) {
                    onError(exception.message ?: "capture error")
                }
            }
        )
    }

    private fun captureSequence(
        count: Int,
        evFor: (Int) -> Int,
        onAll: (List<ByteArray>) -> Unit,
        onError: (String) -> Unit
    ) {
        val acc = mutableListOf<ByteArray>()
        fun step(i: Int) {
            if (i >= count) {
                onAll(acc)
                return
            }
            showProcessing("Capturing ${i + 1}/$count")
            setExposureIndex(evFor(i)) {
                captureJpegBytes(
                    onDone = { bytes ->
                        acc += bytes
                        step(i + 1)
                    },
                    onError = { msg ->
                        if (acc.isEmpty()) onError(msg) else onAll(acc)
                    }
                )
            }
        }
        step(0)
    }

    private fun shootStack(
        frameCount: Int,
        evStops: List<Float>,
        maxLongEdge: Int,
        options: ProcessingEngine.MergeOptions,
        fileTag: String,
        description: String,
        extraComment: String
    ) {
        val lens = currentLens() ?: return
        busy = true
        val baseEv = manual.evIndex
        captureSequence(
            count = frameCount,
            evFor = { i -> (baseEv + evIndexForStops(evStops.getOrElse(i) { 0f })).coerceIn(evMin, evMax) },
            onAll = { frames ->
                setExposureIndex(baseEv) { }
                if (frames.size == 1) {
                    finishDirectBytes(frames[0], fileTag, description, extraComment + "; single-frame fallback", lens)
                    return@captureSequence
                }
                showProcessing("Merging ${frames.size} frames…")
                processingExecutor.execute {
                    val merged = ProcessingEngine.mergeFrames(frames, evStops, maxLongEdge, options)
                    if (merged == null) {
                        if (frames.isNotEmpty()) {
                            finishDirectBytes(frames[0], fileTag, description, extraComment + "; merge fallback single frame", lens)
                        } else {
                            runOnUiThread { onSaved(null, "Capture failed") }
                        }
                        return@execute
                    }
                    val w = merged.width
                    val h = merged.height
                    val name = MediaSaver.imageName("${fileTag}_${zoomFileTag()}")
                    val comment = "$extraComment; processed at ${w}x${h}; lens ${lens.shortLabel()} ${lens.focalMm}mm"
                    val uri = MediaSaver.saveBitmap(
                        contentResolver, merged, name, 92,
                        MediaSaver.exifTags(description, comment, manual.iso,
                            manual.shutterNs?.let { it / 1e9 }, focalMm = lens.focalMm.toDouble())
                    )
                    merged.recycle()
                    runOnUiThread { onSaved(uri, "Saved $fileTag (${frames.size} frames)") }
                }
            },
            onError = { msg ->
                busy = false
                hideProcessing()
                toast("Capture failed: $msg")
            }
        )
    }

    private fun zoomFileTag(): String = trimNum(effectiveMagnification()).replace(".", "p") + "x"

    private fun finishDirectBytes(bytes: ByteArray, fileTag: String, description: String, comment: String, lens: LensInfo) {
        processingExecutor.execute {
            val dims = ProcessingEngine.jpegDimensions(bytes)
            val mp = dims?.let { (it.first.toLong() * it.second.toLong()) / 1_000_000.0 } ?: 0.0
            val name = MediaSaver.imageName("${fileTag}_${zoomFileTag()}")
            val fullComment = "$comment; actual ${dims?.first}x${dims?.second} (${String.format(Locale.US, "%.1f", mp)}MP)"
            val uri = MediaSaver.saveJpegBytes(
                contentResolver, bytes, name,
                MediaSaver.exifTags(description, fullComment, manual.iso,
                    manual.shutterNs?.let { it / 1e9 }, focalMm = lens.focalMm.toDouble())
            )
            runOnUiThread { onSaved(uri, "Saved $fileTag") }
        }
    }

    private fun shoot108() {
        val lens = currentLens() ?: return
        // Smart 108MP (user choice): in very low light, a binned HDR stack is
        // a better photograph than a noisy full-res frame. Never silent.
        if (!lens.isFront && lens.cameraId == candidates.getOrNull(mainIndex())?.cameraId &&
            brightnessMeanY < 45f && lens.maxMegapixels >= 90.0
        ) {
            toast("Low light: 12MP HDR stack instead of 108MP")
            shootStack(
                frameCount = 3,
                evStops = listOf(-2f, 0f, 2f),
                maxLongEdge = 3000,
                options = ProcessingEngine.MergeOptions(contrast = 1.02f, sharpen = 0.35f),
                fileTag = "12MPHDR",
                description = "AETHER smart 108MP fallback to binned HDR",
                extraComment = "Smart108 fallback: low light (mean Y ${brightnessMeanY.toInt()}), binned HDR stack used"
            )
            return
        }
        busy = true
        showProcessing("Capturing ${if (lens.maxMegapixels >= 90.0) "108MP" else "max resolution"}…")
        captureJpegBytes(
            onDone = { bytes ->
                val dims = ProcessingEngine.jpegDimensions(bytes)
                val mp = dims?.let { (it.first.toLong() * it.second.toLong()) / 1_000_000.0 } ?: 0.0
                val tag = if (mp >= 90.0) "108MP" else "MAXRES"
                val honest = if (mp >= 90.0) {
                    "Full-resolution capture from HAL size ${dims?.first}x${dims?.second}"
                } else {
                    "108MP requested but HAL exposes max ${String.format(Locale.US, "%.1f", mp)}MP via Camera2 - saved at true HAL resolution, no upscaling"
                }
                finishDirectBytes(
                    bytes, tag,
                    "AETHER $tag mode",
                    "$honest; direct HAL JPEG, no decode/enhancement" + zoomHonestyComment(),
                    lens
                )
            },
            onError = { msg ->
                busy = false
                hideProcessing()
                toast("Capture failed: $msg")
            }
        )
    }

    private fun shootPro() {
        val lens = currentLens() ?: return
        if (manual.rawEnabled && currentRawFormat != null) {
            shootProRaw(lens)
            return
        }
        busy = true
        showProcessing("Capturing PRO…")
        captureJpegBytes(
            onDone = { bytes ->
                finishDirectBytes(
                    bytes, "PRO",
                    "AETHER PRO",
                    "PRO single frame; ${manualDescription()}; direct HAL JPEG" + zoomHonestyComment(),
                    lens
                )
            },
            onError = { msg ->
                busy = false
                hideProcessing()
                toast("Capture failed: $msg")
            }
        )
    }

    private fun shootProRaw(lens: LensInfo) {
        val ic = imageCapture
        if (ic == null) {
            toast("Camera not ready")
            return
        }
        busy = true
        showProcessing("Capturing PRO RAW…")
        val stamp = MediaSaver.dateStamp()
        val resolver = contentResolver
        val dual = currentRawFormat == ImageCapture.OUTPUT_FORMAT_RAW_JPEG
        val jpegUri = if (dual) {
            MediaSaver.createPendingImage(resolver, "IMG_AETHER_${stamp}_PRO.jpg", "image/jpeg")
        } else null
        val dngUri = MediaSaver.createPendingImage(
            resolver, "IMG_AETHER_${stamp}_PRO_RAW.dng", "image/x-adobe-dng"
        )
        if (dngUri == null || (dual && jpegUri == null)) {
            busy = false
            hideProcessing()
            toast("Could not create output file")
            return
        }
        val rawStream = try { resolver.openOutputStream(dngUri, "w") } catch (e: Exception) { null }
        val jpegStream = jpegUri?.let {
            try { resolver.openOutputStream(it, "w") } catch (e: Exception) { null }
        }
        if (rawStream == null || (dual && jpegStream == null)) {
            busy = false
            hideProcessing()
            toast("Could not open output stream")
            return
        }
        val rawOpts = ImageCapture.OutputFileOptions.Builder(rawStream).build()
        val jpegOpts: ImageCapture.OutputFileOptions? =
            jpegStream?.let { ImageCapture.OutputFileOptions.Builder(it).build() }
        var doneCount = 0
        val expected = if (dual) 2 else 1
        val callback = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                val saved = results.savedUri
                if (saved != null) MediaSaver.publish(resolver, saved)
                doneCount++
                if (doneCount >= expected) {
                    MediaSaver.publish(resolver, dngUri)
                    jpegUri?.let { MediaSaver.publish(resolver, it) }
                    processingExecutor.execute {
                        if (dual && jpegUri != null) {
                            MediaSaver.writeExif(
                                resolver, jpegUri,
                                MediaSaver.exifTags(
                                    "AETHER PRO",
                                    "PRO RAW+JPEG; ${manualDescription()}",
                                    manual.iso,
                                    manual.shutterNs?.let { it / 1e9 },
                                    focalMm = lens.focalMm.toDouble()
                                )
                            )
                        }
                        val finalUri = jpegUri ?: dngUri
                        runOnUiThread {
                            onSaved(finalUri, if (dual) "Saved PRO RAW+JPEG" else "Saved PRO RAW (DNG)")
                        }
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                runOnUiThread {
                    busy = false
                    hideProcessing()
                    toast("PRO RAW failed: ${exception.message}")
                }
            }
        }
        val executor = ContextCompat.getMainExecutor(this)
        if (dual && jpegOpts != null) {
            ic.takePicture(rawOpts, jpegOpts, executor, callback)
        } else {
            ic.takePicture(rawOpts, executor, callback)
        }
    }

    private fun onSaved(uri: Uri?, msg: String) {
        busy = false
        hideProcessing()
        if (uri != null) {
            refreshThumb(uri)
            toast(msg)
        } else {
            toast("Save failed")
        }
        updateStatusLine()
    }

    private fun showProcessing(text: String) {
        processingText.text = text
        processingText.visibility = View.VISIBLE
    }

    private fun hideProcessing() {
        processingText.visibility = View.GONE
    }

    // ================= video =================

    private fun startRecording() {
        val vc = videoCapture
        if (vc == null) {
            toast("Video not ready")
            return
        }
        val name = MediaSaver.videoName()
        val outputOptions = MediaStoreOutputOptions.Builder(
            contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(MediaSaver.videoContentValues(name)).build()

        val pending = vc.output.prepareRecording(this, outputOptions)
        val prepared = if (granted(Manifest.permission.RECORD_AUDIO)) {
            pending.withAudioEnabled()
        } else {
            if (!granted(Manifest.permission.RECORD_AUDIO)) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_PERMS)
            }
            pending
        }
        recordStartMs = SystemClock.elapsedRealtime()
        recording = prepared.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    shutterButton.text = "■"
                    shutterButton.setTextColor(0xFFE84848.toInt())
                    timerHandler.removeCallbacks(timerRunnable)
                    timerHandler.post(timerRunnable)
                }
                is VideoRecordEvent.Finalize -> {
                    timerHandler.removeCallbacks(timerRunnable)
                    recording = null
                    shutterButton.text = "●"
                    shutterButton.setTextColor(0xFFF5F2EA.toInt())
                    if (!event.hasError()) {
                        val uri = event.outputResults.outputUri
                        refreshThumb(uri)
                        toast("Video saved")
                    } else {
                        val causeMsg = event.cause?.message
                        toast(
                            if (causeMsg != null) "Video failed (code ${event.error}): $causeMsg"
                            else "Video failed (code ${event.error})"
                        )
                    }
                    updateStatusLine()
                }
                else -> { }
            }
        }
    }

    private fun stopRecording() {
        try {
            recording?.stop()
        } catch (e: Exception) {
            // Already stopping.
        }
        // Finalize event clears UI state.
    }

    private fun fmtTimer(ms: Long): String {
        val sec = ms / 1000
        return "${sec / 60}:${String.format(Locale.US, "%02d", sec % 60)}"
    }

    // ================= analysis (histogram / metering / peaking) =================

    private fun analyzeFrame(image: ImageProxy) {
        try {
            val plane = image.planes.getOrNull(0)
            if (plane != null) {
                val buffer = plane.buffer
                val rowStride = plane.rowStride
                val w = image.width
                val h = image.height
                val bins = IntArray(32)
                var sum = 0L
                var count = 0
                val limit = buffer.limit()
                var y = 0
                while (y < h) {
                    val rowOff = y * rowStride
                    var x = 0
                    while (x < w) {
                        val idx = rowOff + x
                        if (idx < limit) {
                            val v = buffer.get(idx).toInt() and 0xFF
                            bins[v / 8]++
                            sum += v
                            count++
                        }
                        x += 4
                    }
                    y += 4
                }
                if (count > 0) brightnessMeanY = (sum.toFloat() / count.toFloat())

                val now = SystemClock.uptimeMillis()
                if (now - lastAnalysisUiMs > 180) {
                    lastAnalysisUiMs = now
                    if (mode == Mode.PRO && !videoMode) {
                        histogramView.setData(bins)
                        if (peakingEnabled) {
                            val pts = computePeaking(buffer, rowStride, w, h, limit)
                            peakingView.setPoints(pts, w, h)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // Analysis must never crash the camera.
        } finally {
            image.close()
        }
    }

    private fun computePeaking(buffer: java.nio.ByteBuffer, rowStride: Int, w: Int, h: Int, limit: Int): FloatArray {
        fun lum(x: Int, y: Int): Int {
            val idx = y * rowStride + x
            return if (idx in 0 until limit) buffer.get(idx).toInt() and 0xFF else 0
        }
        val pts = mutableListOf<Float>()
        var y = 3
        while (y < h - 3) {
            var x = 3
            while (x < w - 3) {
                val gx = -lum(x - 1, y - 1) - 2 * lum(x - 1, y) - lum(x - 1, y + 1) +
                    lum(x + 1, y - 1) + 2 * lum(x + 1, y) + lum(x + 1, y + 1)
                val gy = -lum(x - 1, y - 1) - 2 * lum(x, y - 1) - lum(x + 1, y - 1) +
                    lum(x - 1, y + 1) + 2 * lum(x, y + 1) + lum(x + 1, y + 1)
                val mag = kotlin.math.abs(gx) + kotlin.math.abs(gy)
                if (mag > 110) {
                    pts += x.toFloat()
                    pts += y.toFloat()
                    if (pts.size >= 12000) return pts.toFloatArray()
                }
                x += 3
            }
            y += 3
        }
        return pts.toFloatArray()
    }

    // ================= thumbnails / status =================

    private fun refreshThumb(uri: Uri) {
        processingExecutor.execute {
            val bmp = MediaSaver.loadThumbnail(contentResolver, uri, 220)
            if (bmp != null) {
                runOnUiThread { galleryThumb.setImageBitmap(bmp) }
            }
        }
    }

    private fun loadLatestThumb() {
        processingExecutor.execute {
            try {
                val projection = arrayOf(MediaStore.Images.Media._ID)
                val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("IMG_AETHER%"),
                    sortOrder
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val id = cursor.getLong(0)
                        val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                        val bmp = MediaSaver.loadThumbnail(contentResolver, uri, 220)
                        if (bmp != null) runOnUiThread { galleryThumb.setImageBitmap(bmp) }
                    }
                }
            } catch (e: Exception) {
                // No captures yet — thumbnail stays empty.
            }
        }
    }

    private fun updateStatusLine() {
        if (recording != null) return
        val lens = currentLens()
        if (lens == null) {
            statusText.text = "AETHER"
            return
        }
        val parts = mutableListOf<String>()
        parts += lens.shortLabel()
        parts += lens.maxJpegSize?.let {
            "${it.width}×${it.height} · ${fmtMp(lens.maxMegapixels)}MP max via API"
        } ?: "resolution n/a"
        when (mode) {
            Mode.MP108 -> parts += if (lens.maxMegapixels >= 90.0) "108MP" else "108MP→${fmtMp(lens.maxMegapixels)}MP honest max"
            Mode.PHOTO -> parts += "HDR 3-frame stack"
            Mode.NIGHT -> parts += "Night 6-frame stack"
            Mode.PRO -> parts += "PRO"
        }
        if (effectiveMagnification() > 30f) parts += ">30× enhanced crop"
        if (videoMode) parts += "VIDEO"
        statusText.text = parts.joinToString(" · ")
    }

    private fun fmtMp(v: Double): String = String.format(Locale.US, "%.1f", v)

    companion object {
        private const val REQUEST_PERMS = 7
    }
}