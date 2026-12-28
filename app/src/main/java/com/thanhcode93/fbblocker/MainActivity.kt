package com.thanhcode93.fbblocker

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.appcompat.app.AppCompatActivity
import com.thanhcode93.fbblocker.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.swReelsFeed.isChecked = Prefs.isReelsFeedBlocked(this)
        binding.swReelsTab.isChecked = Prefs.isReelsTabBlocked(this)
        binding.swFriendSuggest.isChecked = Prefs.isFriendSuggestBlocked(this)
        binding.swAds.isChecked = Prefs.isAdsBlocked(this)
        binding.etReelsKeywords.setText(Prefs.getReelsKeywords(this).joinToString("\n"))
        binding.etFriendKeywords.setText(Prefs.getFriendKeywords(this).joinToString("\n"))
        binding.etAdKeywords.setText(Prefs.getAdKeywords(this).joinToString("\n"))

        binding.btnOpenSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnSave.setOnClickListener {
            Prefs.setFlags(
                this,
                binding.swReelsFeed.isChecked,
                binding.swReelsTab.isChecked,
                binding.swFriendSuggest.isChecked,
                binding.swAds.isChecked
            )
            Prefs.setKeywords(
                this,
                binding.etReelsKeywords.text.toString(),
                binding.etFriendKeywords.text.toString(),
                binding.etAdKeywords.text.toString()
            )
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val enabled = isAccessibilityServiceEnabled()
        binding.tvStatus.text = if (enabled) {
            "Trạng thái: đã bật (đang hoạt động)"
        } else {
            "Trạng thái: CHƯA bật quyền Accessibility — bấm nút bên dưới để bật"
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabledServices = am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        )
        return enabledServices.any { it.resolveInfo.serviceInfo.packageName == packageName }
    }
}
