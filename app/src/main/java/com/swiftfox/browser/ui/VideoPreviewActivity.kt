package com.swiftfox.browser.ui

import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.MediaController
import androidx.appcompat.app.AppCompatActivity
import com.swiftfox.browser.R
import com.swiftfox.browser.databinding.ActivityVideoPreviewBinding

class VideoPreviewActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_NAME = "name"
    }

    private lateinit var binding: ActivityVideoPreviewBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVideoPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnClose.setIcon(Icons.CLOSE, R.color.white)
        binding.previewName.text = intent.getStringExtra(EXTRA_NAME) ?: ""
        binding.btnClose.setOnClickListener { finish() }
        val uri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) }
        if (uri == null) {
            finish()
            return
        }
        val controller = MediaController(this)
        binding.videoView.setMediaController(controller)
        controller.setAnchorView(binding.videoView)
        binding.videoView.setVideoURI(uri)
        binding.videoView.setOnPreparedListener { mp: MediaPlayer ->
            mp.isLooping = false
            binding.videoView.start()
            controller.show()
        }
        binding.videoView.setOnErrorListener { _, _, _ ->
            toast(getString(R.string.download_open_failed))
            true
        }
        binding.videoView.requestFocus()
    }

    override fun onPause() {
        super.onPause()
        try {
            if (binding.videoView.isPlaying) binding.videoView.pause()
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        try {
            binding.videoView.stopPlayback()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
