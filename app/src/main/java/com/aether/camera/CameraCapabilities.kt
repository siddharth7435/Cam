package com.aether.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Size
import kotlin.math.abs

/**
 * Runtime probe of Camera2 characteristics for every physical camera.
 *
 * AETHER never assumes capabilities: manual control, RAW, maximum resolution,
 * ISO/shutter ranges and focus distance are all read from the HAL of the
 * specific device running the app, and unsupported controls are reported as
 * unavailable in the UI instead of being faked.
 */
data class LensInfo(
    val cameraId: String,
    val facing: Int,
    val focalMm: Float,
    val eqFocalMm: Float,
    val maxJpegSize: Size?,
    val typicalSize: Size?,
    val hardwareLevel: Int,
    val manualSensor: Boolean,
    val rawCapable: Boolean,
    val rawSizeCount: Int,
    val isoMin: Int?,
    val isoMax: Int?,
    val exposureMinNs: Long,
    val exposureMaxNs: Long,
    val minFocusDistance: Float, // diopters; 0 = fixed focus
    val awbModes: IntArray,
    val isLogical: Boolean
) {
    val isFront: Boolean get() = facing == CameraMetadata.LENS_FACING_FRONT
    val maxMegapixels: Double
        get() = maxJpegSize?.let { (it.width.toLong() * it.height.toLong()) / 1_000_000.0 } ?: 0.0

    fun shortLabel(): String {
        if (isFront) return "FRONT"
        return when {
            eqFocalMm < 18f -> "0.5× UW"
            eqFocalMm < 35f -> "1× MAIN"
            else -> {
                val r = eqFocalMm / 26f
                if (r >= 9.5f) "TELE ${r.toInt()}×" else "TELE ${String.format("%.1f", r)}×"
            }
        }
    }

    fun magnificationOf(chip: Float): Float = chip // chips are relative to 1× main

    fun describe(): String {
        val sb = StringBuilder()
        sb.append("Camera ").append(cameraId)
            .append(if (isFront) " · FRONT" else " · BACK")
            .append(if (isLogical) " · LOGICAL" else "")
            .append("\n")
        sb.append("Focal: ${focalMm}mm (full-frame eq ~${"%.0f".format(eqFocalMm)}mm)")
            .append(" · ").append(shortLabel()).append("\n")
        sb.append("Hardware level: ").append(CameraCapabilities.hardwareLevelName(hardwareLevel)).append("\n")
        sb.append("Max JPEG: ")
            .append(maxJpegSize?.let { "${it.width}×${it.height} (${String.format("%.1f", maxMegapixels)} MP)" } ?: "n/a")
            .append("\n")
        sb.append("Typical still: ")
            .append(typicalSize?.let { "${it.width}×${it.height}" } ?: "n/a").append("\n")
        sb.append("Manual sensor (ISO/shutter): ").append(if (manualSensor) "YES" else "NO").append("\n")
        sb.append("RAW_SENSOR stream: ")
            .append(if (rawCapable) "YES ($rawSizeCount sizes)" else "NO").append("\n")
        sb.append("ISO range: ").append(isoMin?.let { "$it..$isoMax" } ?: "n/a").append("\n")
        sb.append("Exposure time range: ${exposureMinNs}ns..${exposureMaxNs}ns").append("\n")
        sb.append("Min focus distance: ")
            .append(if (minFocusDistance > 0f) "${"%.2f".format(minFocusDistance)} diopters" else "fixed focus")
            .append("\n")
        sb.append("AWB modes: ").append(awbModes.joinToString { awbLabel(it) })
        return sb.toString()
    }
}

fun awbLabel(mode: Int): String = when (mode) {
    CameraMetadata.CONTROL_AWB_MODE_OFF -> "OFF"
    CameraMetadata.CONTROL_AWB_MODE_AUTO -> "AUTO"
    CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "INCANDESCENT"
    CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "FLUORESCENT"
    CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "DAYLIGHT"
    CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "CLOUDY"
    CameraMetadata.CONTROL_AWB_MODE_TWILIGHT -> "TWILIGHT"
    CameraMetadata.CONTROL_AWB_MODE_SHADE -> "SHADE"
    else -> "MODE$mode"
}

object CameraCapabilities {

    fun hardwareLevelName(level: Int): String = when (level) {
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        else -> "EXTERNAL/other($level)"
    }

    fun probe(context: Context): List<LensInfo> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return emptyList()
        val out = mutableListOf<LensInfo>()
        for (id in manager.cameraIdList) {
            try {
                val ch = manager.getCameraCharacteristics(id)
                out += buildLensInfo(id, ch)
            } catch (e: Exception) {
                // A HAL that throws for one camera must not kill the probe.
            }
        }
        // Back cameras first (by equivalent focal), then front.
        return out.sortedWith(
            compareBy<LensInfo> { it.isFront }.thenBy { it.eqFocalMm }
        )
    }

    private fun buildLensInfo(id: String, ch: CameraCharacteristics): LensInfo {
        val facing = ch.get(CameraCharacteristics.LENS_FACING)
            ?: CameraMetadata.LENS_FACING_BACK
        val focals = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focal = focals?.firstOrNull() ?: 26f
        val phys = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val eqFocal = if (phys != null && phys.width > 0f) {
            focal * 36f / phys.width
        } else {
            focal * 2.9f // typical ~1/1.7" sensor crop fallback
        }

        val streamMap = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpegSizes: Array<Size> = try {
            streamMap?.getOutputSizes(ImageFormat.JPEG) ?: emptyArray()
        } catch (e: Exception) {
            emptyArray()
        }
        val maxJpeg = jpegSizes.maxByOrNull { it.width.toLong() * it.height.toLong() }
        val typical = pickTypicalSize(jpegSizes)

        val capabilities = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?: IntArray(0)
        val manualSensor = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val rawCapable = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val rawCount = if (rawCapable) {
            try {
                streamMap?.getOutputSizes(ImageFormat.RAW_SENSOR)?.size ?: 0
            } catch (e: Exception) {
                0
            }
        } else 0

        val isoRange = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val awb = ch.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0)

        val isLogical = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ch.physicalCameraIds.isNotEmpty()
            } catch (e: Exception) {
                false
            }
        } else false

        return LensInfo(
            cameraId = id,
            facing = facing,
            focalMm = focal,
            eqFocalMm = eqFocal,
            maxJpegSize = maxJpeg,
            typicalSize = typical,
            hardwareLevel = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                ?: CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED,
            manualSensor = manualSensor,
            rawCapable = rawCapable,
            rawSizeCount = rawCount,
            isoMin = isoRange?.lower,
            isoMax = isoRange?.upper,
            exposureMinNs = expRange?.lower ?: 0L,
            exposureMaxNs = expRange?.upper ?: 0L,
            minFocusDistance = minFocus,
            awbModes = awb,
            isLogical = isLogical
        )
    }

    /** 4:3-ish size closest to 12 MP (the binned still size on quad-Bayer sensors). */
    private fun pickTypicalSize(jpegSizes: Array<Size>): Size? {
        if (jpegSizes.isEmpty()) return null
        val fourThree = jpegSizes.filter { s ->
            abs(s.width * 3 - s.height * 4) <= 8 || abs(s.height * 3 - s.width * 4) <= 8
        }
        val pool = fourThree.ifEmpty { jpegSizes.toList() }
        return pool.minByOrNull { s ->
            val area = s.width.toLong() * s.height.toLong()
            abs(area - 12_000_000L)
        }
    }

    fun megapixels(size: Size?): Double =
        size?.let { (it.width.toLong() * it.height.toLong()) / 1_000_000.0 } ?: 0.0

    fun describeAll(lenses: List<LensInfo>): String {
        if (lenses.isEmpty()) return "No cameras reported by the HAL."
        return lenses.joinToString("\n\n---\n\n") { it.describe() }
    }
}
