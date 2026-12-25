package com.aether.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class MediaItem(val uri: Uri, val name: String, val width: Int, val height: Int)

class GalleryActivity : AppCompatActivity() {

    private val loader = Executors.newFixedThreadPool(4)
    private lateinit var recycler: RecyclerView
    private lateinit var emptyText: TextView
    private var items: List<MediaItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val header = TextView(this).apply {
            text = "AETHER — recent captures"
            setTextColor(0xFFF5F2EA.toInt())
            textSize = 15f
            setPadding(dp(16), dp(18), dp(16), dp(10))
        }
        recycler = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@GalleryActivity, 3)
            setBackgroundColor(Color.BLACK)
        }
        emptyText = TextView(this).apply {
            text = "No captures yet. Photos you take with AETHER will appear here."
            setTextColor(0xFFAAAAAA.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(recycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(emptyText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        ensureReadPermission()
        loadItems()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun ensureReadPermission() {
        val perm = if (android.os.Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(perm), REQUEST_READ)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_READ) loadItems()
    }

    private fun loadItems() {
        Thread {
            val found = mutableListOf<MediaItem>()
            try {
                val projection = arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.WIDTH,
                    MediaStore.Images.Media.HEIGHT
                )
                val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"
                contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection, null, null, sortOrder
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                    val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                    while (cursor.moveToNext() && found.size < 60) {
                        val id = cursor.getLong(idCol)
                        val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                        found += MediaItem(
                            uri = uri,
                            name = cursor.getString(nameCol) ?: "image",
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol)
                        )
                    }
                }
            } catch (e: Exception) {
                // Without media permission we still see our own captures on modern Android.
            }
            runOnUiThread {
                items = found
                emptyText.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
                recycler.adapter = ThumbAdapter(found)
            }
        }.start()
    }

    inner class ThumbAdapter(private val data: List<MediaItem>) :
        RecyclerView.Adapter<ThumbAdapter.Holder>() {

        inner class Holder(val image: ImageView) : RecyclerView.ViewHolder(image)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val iv = ImageView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(118)
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(0xFF222222.toInt())
            }
            return Holder(iv)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = data[position]
            holder.image.setImageBitmap(null)
            holder.image.tag = item.uri
            holder.itemView.setOnClickListener {
                val intent = Intent(this@GalleryActivity, ViewerActivity::class.java).apply {
                    putExtra(ViewerActivity.EXTRA_URI, item.uri.toString())
                }
                startActivity(intent)
            }
            loader.execute {
                val bmp: Bitmap? = MediaSaver.loadThumbnail(contentResolver, item.uri, 360)
                holder.image.post {
                    if (holder.image.tag == item.uri && bmp != null) {
                        holder.image.setImageBitmap(bmp)
                    }
                }
            }
        }

        override fun getItemCount(): Int = data.size
    }

    override fun onDestroy() {
        loader.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_READ = 42
    }
}

class ViewerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uriString = intent.getStringExtra(EXTRA_URI)
        val uri: Uri = uriString?.let { Uri.parse(it) } ?: run {
            finish()
            return
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xCC000000.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val info = TextView(this).apply {
            setTextColor(0xFFF5F2EA.toInt())
            textSize = 13f
            text = "Loading…"
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        fun actionButton(label: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 14f
                setPadding(dp(16), dp(10), dp(16), dp(10))
                isClickable = true
                setOnClickListener { onClick() }
            }
        }
        val openBtn = actionButton("Open") {
            try {
                val mime = contentResolver.getType(uri) ?: "image/*"
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(intent)
            } catch (e: Exception) {
                info.text = "No app can open this file."
            }
        }
        val shareBtn = actionButton("Share") {
            try {
                val mime = contentResolver.getType(uri) ?: "image/*"
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "Share capture"))
            } catch (e: Exception) {
                info.text = "Sharing failed."
            }
        }
        buttons.addView(openBtn)
        buttons.addView(shareBtn)
        panel.addView(info)
        panel.addView(buttons)
        val panelParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.BOTTOM }
        root.addView(imageView)
        root.addView(panel, panelParams)
        setContentView(root)

        Thread {
            val infoText = buildInfoText(uri)
            val bytes: ByteArray? = try {
                contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } catch (e: Exception) {
                null
            }
            val bmp = bytes?.let { ProcessingEngine.decodeUpright(it, 1600) }
            runOnUiThread {
                info.text = infoText
                if (bmp != null) imageView.setImageBitmap(bmp)
                else info.text = infoText + "\n\n(preview unavailable — use Open)"
            }
        }.start()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildInfoText(uri: Uri): String {
        val sb = StringBuilder()
        try {
            val projection = arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED
            )
            contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    sb.append(c.getString(0) ?: "image")
                    sb.append("\n${c.getInt(1)} × ${c.getInt(2)}")
                    val sizeKb = c.getLong(3) / 1024
                    sb.append(" · ${sizeKb} KB")
                    val dateMs = c.getLong(4) * 1000
                    val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(dateMs))
                    sb.append(" · $dateStr")
                }
            }
        } catch (e: Exception) {
            sb.append(uri.lastPathSegment ?: "image")
        }

        try {
            contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val exposure = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)
                val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
                val focal = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)
                val fnum = exif.getAttribute(ExifInterface.TAG_F_NUMBER)
                val parts = mutableListOf<String>()
                if (!exposure.isNullOrEmpty()) parts += exposureLabel(exposure) + "s"
                if (!iso.isNullOrEmpty()) parts += "ISO $iso"
                if (!fnum.isNullOrEmpty()) parts += "f/$fnum"
                if (!focal.isNullOrEmpty()) parts += focalLabel(focal) + "mm"
                if (parts.isNotEmpty()) sb.append("\n").append(parts.joinToString(" · "))
                val comment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT)
                if (!comment.isNullOrEmpty()) sb.append("\n").append(comment)
            }
        } catch (e: Exception) {
            // EXIF unavailable for this file type — info above still stands.
        }
        return sb.toString()
    }

    private fun exposureLabel(rational: String): String {
        val v = parseRational(rational) ?: return rational
        return if (v >= 1.0) String.format(Locale.US, "%.1f", v)
        else "1/${(1.0 / v).toInt()}"
    }

    private fun focalLabel(rational: String): String {
        val v = parseRational(rational) ?: return rational
        return String.format(Locale.US, "%.1f", v)
    }

    private fun parseRational(s: String): Double? {
        return try {
            if (s.contains("/")) {
                val (n, d) = s.split("/")
                n.toDouble() / d.toDouble().coerceAtLeast(1.0)
            } else {
                s.toDouble()
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val EXTRA_URI = "extra_uri"
    }
}
