package com.swiftfox.browser.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.swiftfox.browser.R
import com.swiftfox.browser.databinding.ActivityTextBinding

class LicensesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTextBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTextBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.btnBack.setIcon(Icons.BACK)
        binding.toolbarTitle.text = getString(R.string.licenses_title)
        binding.btnBack.setOnClickListener { finish() }

        val builder = StringBuilder()
        builder.append(getString(R.string.licenses_intro)).append("\n\n")
        builder.append(getString(R.string.licenses_app)).append("\n\n")
        builder.append(read("licenses/NOTICE.txt"))
        builder.append("\n\n")
        builder.append(read("licenses/APACHE-2.0.txt"))
        builder.append("\n\n")
        builder.append(read("licenses/MPL-2.0.txt"))
        builder.append("\n\n")
        builder.append(read("licenses/MIT-ERUDA.txt"))
        builder.append("\n\n")
        builder.append(read("licenses/BSD-CHROMIUM.txt"))
        binding.textContent.text = builder.toString()
    }

    private fun read(name: String): String = try {
        assets.open(name).bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        ""
    }
}
