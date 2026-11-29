package com.z150x.app

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Share one ride as a picture: choose the shape (post or story), optionally one of your own photos
 * for the background, and what to leave out. The picture is made on the phone and handed to the
 * system share sheet or saved to the gallery; nothing is uploaded by the app.
 *
 * The start and end of the ride are hidden unless the rider turns that off, and the top speed is
 * left out unless the rider turns it on.
 */
class TripShareActivity : AppCompatActivity() {

    private lateinit var preview: ImageView
    private lateinit var photoButton: MaterialButton

    private var format = TripShare.Format.CARD
    private var hideEnds = true
    private var showTopSpeed = false
    private var photoUri: Uri? = null

    /** Decoding, drawing and file writing happen here, one job at a time. */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    // Touched only on [worker].
    private var trip: Trip? = null
    private var photo: Bitmap? = null

    /** Bumped for every preview asked for, so a slow older one cannot replace a newer one. */
    private var previewAsk = 0

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) usePhoto(uri, announceFailure = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContentView(R.layout.activity_trip_share)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.share_root)) { v, insets ->
            val b = insets.getInsets(SafeInsets.BARS)
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        val tripId = intent.getStringExtra(EXTRA_TRIP_ID)
        savedInstanceState?.let { s ->
            format = TripShare.Format.entries.getOrElse(s.getInt(KEY_FORMAT)) { TripShare.Format.CARD }
            hideEnds = s.getBoolean(KEY_HIDE_ENDS, true)
            showTopSpeed = s.getBoolean(KEY_TOP_SPEED, false)
        }

        preview = findViewById(R.id.share_preview)
        preview.clipToOutline = true
        preview.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 16 * resources.displayMetrics.density)
            }
        }
        photoButton = findViewById(R.id.share_photo_btn)
        photoButton.setOnClickListener {
            if (photoUri == null) {
                pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            } else {
                photoUri = null
                worker.execute { photo = null }
                renderControls()
                askPreview()
            }
        }
        findViewById<View>(R.id.share_fmt_card).setOnClickListener { setFormat(TripShare.Format.CARD) }
        findViewById<View>(R.id.share_fmt_story).setOnClickListener { setFormat(TripShare.Format.STORY) }
        findViewById<MaterialSwitch>(R.id.share_hide_ends).apply {
            isChecked = hideEnds
            setOnCheckedChangeListener { _, on -> hideEnds = on; askPreview() }
        }
        findViewById<MaterialSwitch>(R.id.share_top_speed).apply {
            isChecked = showTopSpeed
            setOnCheckedChangeListener { _, on -> showTopSpeed = on; askPreview() }
        }
        findViewById<View>(R.id.share_send).setOnClickListener { export(toGallery = false) }
        findViewById<View>(R.id.share_save).setOnClickListener { export(toGallery = true) }

        val app = applicationContext
        worker.execute {
            val loaded = tripId?.let { TripStore.get(app, it) }
            trip = loaded
            if (loaded == null) {
                runOnUiThread {
                    Toast.makeText(this, R.string.share_no_trip, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
        // The photo picker's grant can be gone after the app was killed: then the photo is dropped.
        savedInstanceState?.getString(KEY_PHOTO)?.let { usePhoto(Uri.parse(it), announceFailure = false) }
        renderControls()
        askPreview()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_FORMAT, format.ordinal)
        outState.putBoolean(KEY_HIDE_ENDS, hideEnds)
        outState.putBoolean(KEY_TOP_SPEED, showTopSpeed)
        photoUri?.let { outState.putString(KEY_PHOTO, it.toString()) }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun setFormat(f: TripShare.Format) {
        if (format == f) return
        format = f
        renderControls()
        askPreview()
    }

    private fun usePhoto(uri: Uri, announceFailure: Boolean) {
        photoUri = uri
        renderControls()
        worker.execute {
            val decoded = decodePhoto(uri)
            photo = decoded
            if (decoded == null) {
                runOnUiThread {
                    if (photoUri == uri) {
                        photoUri = null
                        renderControls()
                    }
                    if (announceFailure) Toast.makeText(this, R.string.share_photo_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
        askPreview()
    }

    private fun renderControls() {
        segment(R.id.share_fmt_card, format == TripShare.Format.CARD)
        segment(R.id.share_fmt_story, format == TripShare.Format.STORY)
        photoButton.setText(if (photoUri == null) R.string.share_photo_choose else R.string.share_photo_remove)
    }

    private fun segment(id: Int, on: Boolean) {
        findViewById<TextView>(id).apply {
            setBackgroundResource(if (on) R.drawable.bg_z_seg_on else R.drawable.bg_z_seg_off)
            setTextColor(ContextCompat.getColor(context, if (on) R.color.white else R.color.text_primary))
            isSelected = on
        }
    }

    /** What the rider has chosen, captured on the main thread for a job on [worker]. */
    private class Choice(
        val format: TripShare.Format,
        val hideEnds: Boolean,
        val showTopSpeed: Boolean,
    )

    private fun choice() = Choice(format, hideEnds, showTopSpeed)

    /** Runs on [worker]. Null when the ride could not be loaded. */
    private fun draw(c: Choice): Bitmap? {
        val t = trip ?: return null
        return TripShareCard.render(
            format = c.format,
            segments = TripShare.visibleSegments(t.points, c.hideEnds),
            markEnds = !c.hideEnds,
            text = TripShareCard.text(this, t, c.showTopSpeed),
            fonts = TripShareCard.fonts(this),
            palette = TripShareCard.palette(this),
            photo = photo,
        )
    }

    private fun askPreview() {
        val ask = ++previewAsk
        val c = choice()
        worker.execute {
            val bitmap = try { draw(c) } catch (e: Exception) {
                LogBus.log("[share] preview failed: $e")
                null
            } ?: return@execute
            runOnUiThread { if (ask == previewAsk && !isDestroyed) preview.setImageBitmap(bitmap) }
        }
    }

    /** Draws the picture again with the current choices, then shares it or saves it. */
    private fun export(toGallery: Boolean) {
        val c = choice()
        worker.execute {
            try {
                val bitmap = draw(c) ?: return@execute
                // A photo compresses far better as JPEG; the plain dark card stays sharp as PNG.
                val jpeg = photo != null
                val name = "z150x-ride-" +
                    SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) +
                    if (jpeg) ".jpg" else ".png"
                if (toGallery) {
                    saveToGallery(bitmap, name, jpeg)
                    runOnUiThread { Toast.makeText(this, R.string.share_saved, Toast.LENGTH_LONG).show() }
                } else {
                    val uri = writeToCache(bitmap, name, jpeg)
                    runOnUiThread { if (!isDestroyed) openShareSheet(uri, name, jpeg) }
                }
                LogBus.log("[share] ride picture ${if (toGallery) "saved" else "shared"}: ${c.format} photo=$jpeg hideEnds=${c.hideEnds}")
            } catch (e: Exception) {
                LogBus.log("[share] export failed: $e")
                runOnUiThread {
                    Toast.makeText(this, getString(R.string.share_failed, e.message ?: e.toString()), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun writeToCache(bitmap: Bitmap, name: String, jpeg: Boolean): Uri {
        val dir = File(cacheDir, "trip-export").apply { mkdirs() }
        // Earlier pictures are only needed while the app they were shared to reads them.
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        dir.listFiles { f -> f.name.startsWith("z150x-ride-") && f.lastModified() < dayAgo }?.forEach { it.delete() }
        val file = File(dir, name)
        file.outputStream().use { compress(bitmap, jpeg, it) }
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }

    private fun saveToGallery(bitmap: Bitmap, name: String, jpeg: Boolean) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime(jpeg))
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Z150X")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("no gallery entry")
        try {
            (contentResolver.openOutputStream(uri) ?: error("gallery entry not writable")).use { compress(bitmap, jpeg, it) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun compress(bitmap: Bitmap, jpeg: Boolean, out: java.io.OutputStream) {
        val ok = bitmap.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 92, out)
        check(ok) { "picture could not be written" }
    }

    private fun mime(jpeg: Boolean) = if (jpeg) "image/jpeg" else "image/png"

    private fun openShareSheet(uri: Uri, name: String, jpeg: Boolean) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime(jpeg)
            putExtra(Intent.EXTRA_STREAM, uri)
            // Some apps only read the shared file through ClipData, which also carries the grant.
            clipData = ClipData.newUri(contentResolver, name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_send)))
    }

    /**
     * The chosen photo, upright (ImageDecoder applies the camera's rotation) and no larger than a
     * story needs, as a software bitmap so it can be drawn onto the picture.
     */
    private fun decodePhoto(uri: Uri): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_PHOTO_PX) {
                val scale = MAX_PHOTO_PX.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    } catch (e: Exception) {
        LogBus.log("[share] photo could not be opened: $e")
        null
    }

    companion object {
        private const val EXTRA_TRIP_ID = "trip_id"
        private const val KEY_FORMAT = "format"
        private const val KEY_HIDE_ENDS = "hide_ends"
        private const val KEY_TOP_SPEED = "top_speed"
        private const val KEY_PHOTO = "photo"
        private const val MAX_PHOTO_PX = 2160

        fun start(ctx: Context, tripId: String) {
            ctx.startActivity(Intent(ctx, TripShareActivity::class.java).putExtra(EXTRA_TRIP_ID, tripId))
        }
    }
}
