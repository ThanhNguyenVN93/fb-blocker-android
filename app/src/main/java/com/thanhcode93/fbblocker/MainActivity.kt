package com.thanhcode93.fbblocker

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.thanhcode93.fbblocker.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Needed so the "FB Blocker: Đã bật/Đã tắt" status notification can actually be
        // shown on Android 13+ — without this runtime grant, NotificationManagerCompat
        // silently drops it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001
            )
        }

        binding.swReelsFeed.isChecked = Prefs.isReelsFeedBlocked(this)
        binding.swReelsTab.isChecked = Prefs.isReelsTabBlocked(this)
        binding.swFriendSuggest.isChecked = Prefs.isFriendSuggestBlocked(this)
        binding.swAds.isChecked = Prefs.isAdsBlocked(this)
        binding.swTikTokAds.isChecked = Prefs.isTikTokAdsBlocked(this)
        binding.swDebugLog.isChecked = Prefs.isDebugLogEnabled(this)
        binding.etReelsKeywords.setText(Prefs.getReelsKeywords(this).joinToString("\n"))
        binding.etFriendKeywords.setText(Prefs.getFriendKeywords(this).joinToString("\n"))
        binding.etAdKeywords.setText(Prefs.getAdKeywords(this).joinToString("\n"))
        binding.etTikTokAdKeywords.setText(Prefs.getTikTokAdKeywords(this).joinToString("\n"))

        binding.btnOpenSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnSave.setOnClickListener {
            Prefs.setFlags(
                this,
                binding.swReelsFeed.isChecked,
                binding.swReelsTab.isChecked,
                binding.swFriendSuggest.isChecked,
                binding.swAds.isChecked,
                binding.swTikTokAds.isChecked,
                binding.swDebugLog.isChecked
            )
            Prefs.setKeywords(
                this,
                binding.etReelsKeywords.text.toString(),
                binding.etFriendKeywords.text.toString(),
                binding.etAdKeywords.text.toString(),
                binding.etTikTokAdKeywords.text.toString()
            )
            Toast.makeText(this, "Đã lưu cài đặt", Toast.LENGTH_SHORT).show()
        }

        binding.btnResetKeywords.setOnClickListener {
            Prefs.resetKeywordsToDefaults(this)
            binding.etReelsKeywords.setText(Prefs.getReelsKeywords(this).joinToString("\n"))
            binding.etFriendKeywords.setText(Prefs.getFriendKeywords(this).joinToString("\n"))
            binding.etAdKeywords.setText(Prefs.getAdKeywords(this).joinToString("\n"))
            binding.etTikTokAdKeywords.setText(Prefs.getTikTokAdKeywords(this).joinToString("\n"))
            Toast.makeText(this, "Đã khôi phục từ khóa mặc định", Toast.LENGTH_SHORT).show()
        }

        binding.btnRefreshLog.setOnClickListener {
            refreshLogView()
        }

        binding.btnCopyLog.setOnClickListener {
            val logText = DebugLog.readAll(this)
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("FBBlocker Log", logText))
            Toast.makeText(this, "Đã copy log", Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLog.setOnClickListener {
            DebugLog.clear(this)
            refreshLogView()
            Toast.makeText(this, "Đã xóa log", Toast.LENGTH_SHORT).show()
        }

        binding.btnReportIssue.setOnClickListener {
            openGitHubIssueWithLog()
        }
    }

    private fun openGitHubIssueWithLog() {
        val fullLog = DebugLog.readAll(this)
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("FBBlocker Log", fullLog))

        val versionName = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }

        val logLines = fullLog.lines()
        val trimmedLog = logLines.takeLast(50).joinToString("\n").takeLast(2200)
        val body = buildString {
            appendLine("### Thông tin thiết bị")
            appendLine("- App: FB Blocker v$versionName")
            appendLine("- Thiết bị: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("- Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("- Accessibility đang bật: ${isAccessibilityServiceEnabled()}")
            appendLine()
            appendLine("### Mô tả lỗi")
            appendLine("(Gặp lỗi ở Facebook hay TikTok? Ở màn hình nào?)")
            appendLine()
            appendLine("### Log gần nhất")
            appendLine("```")
            appendLine(trimmedLog)
            appendLine("```")
        }

        val issueUri = Uri.parse("https://github.com/ThanhNguyenVN93/fb-blocker-android/issues/new")
            .buildUpon()
            .appendQueryParameter("title", "[Bug] ")
            .appendQueryParameter("body", body)
            .build()

        try {
            startActivity(Intent(Intent.ACTION_VIEW, issueUri))
            Toast.makeText(
                this,
                "Đã mở GitHub Issues (và copy đầy đủ log vào bộ nhớ tạm)",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Không tìm thấy trình duyệt; đã copy log vào bộ nhớ tạm",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        refreshLogView()
    }

    private fun refreshLogView() {
        binding.tvDebugLog.text = DebugLog.readAll(this)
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
