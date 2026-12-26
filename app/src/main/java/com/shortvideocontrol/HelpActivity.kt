package com.shortvideocontrol

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.shortvideocontrol.databinding.ActivityHelpBinding
import com.shortvideocontrol.util.UpdateChecker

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

        // 发布清单地址未配置时隐藏入口（应用默认完全离线）
        if (BuildConfig.UPDATE_MANIFEST_URL.isEmpty()) {
            binding.btnCheckUpdate.visibility = View.GONE
        } else {
            binding.btnCheckUpdate.visibility = View.VISIBLE
            binding.btnCheckUpdate.setOnClickListener { checkUpdate(binding) }
        }
    }

    private fun checkUpdate(binding: ActivityHelpBinding) {
        binding.btnCheckUpdate.isEnabled = false
        UpdateChecker.check(BuildConfig.UPDATE_MANIFEST_URL, BuildConfig.VERSION_CODE) { result ->
            binding.btnCheckUpdate.isEnabled = true
            when (result) {
                is UpdateChecker.Result.UpToDate ->
                    Toast.makeText(this, R.string.update_latest, Toast.LENGTH_SHORT).show()
                is UpdateChecker.Result.Failed ->
                    Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                is UpdateChecker.Result.Available -> {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(getString(R.string.update_available_title, result.info.versionName))
                        .setMessage(result.info.notes.ifEmpty { getString(R.string.update_available_default) })
                        .setPositiveButton(R.string.update_download) { _, _ ->
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, result.info.url.toUri()))
                            } catch (_: Exception) {
                                Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                            }
                        }
                        .setNegativeButton(R.string.action_cancel, null)
                        .show()
                }
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
