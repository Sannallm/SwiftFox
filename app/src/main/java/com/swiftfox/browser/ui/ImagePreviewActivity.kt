package com.swiftfox.browser.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.swiftfox.browser.R
import com.swiftfox.browser.databinding.ActivityImagePreviewBinding

class ImagePreviewActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_NAME = "name"
    }

    private lateinit var binding: ActivityImagePreviewBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImagePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnClose.setIcon(Icons.CLOSE, R.color.white)
        binding.previewName.text = intent.getStringExtra(EXTRA_NAME) ?: ""
        binding.btnClose.setOnClickListener { finish() }
        val uri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) }
        if (uri == null) {
            finish()
            return
        }
        Thread {
            val bitmap = decode(uri)
            runOnUiThread {
                if (bitmap == null) {
                    toast(getString(R.string.download_open_failed))
                    finish()
                } else {
                    binding.previewImage.setImageBitmap(bitmap)
                }
            }
        }.start()
    }

    private fun decode(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val target = resources.displayMetrics.widthPixels * 2
            var sample = 1
            while (bounds.outWidth / sample > target) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: Exception) {
            null
        }
    }
}
