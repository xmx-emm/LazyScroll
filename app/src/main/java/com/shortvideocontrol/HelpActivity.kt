package com.shortvideocontrol

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.shortvideocontrol.databinding.ActivityHelpBinding
import com.shortvideocontrol.util.UpdatePrompt

/** 应用内帮助：上手流程、键位速查、页面模式说明、常见问题与检查更新 */
class HelpActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityHelpBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.help_page_title)

        binding.btnOpenGuide.setOnClickListener {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }

        binding.tvHelpVersion.text = getString(R.string.help_version_format, BuildConfig.VERSION_NAME)

        binding.btnCheckUpdate.setOnClickListener {
            binding.btnCheckUpdate.isEnabled = false
            UpdatePrompt.manualCheck(this) { binding.btnCheckUpdate.isEnabled = true }
        }
        binding.switchAutoUpdate.isChecked = UpdatePrompt.isAutoCheckEnabled(this)
        binding.switchAutoUpdate.setOnCheckedChangeListener { _, checked ->
            UpdatePrompt.setAutoCheckEnabled(this, checked)
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
