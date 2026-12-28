package com.thanhcode93.fbblocker

import android.content.Context

/**
 * Simple SharedPreferences wrapper holding all user-configurable settings.
 * Shared between MainActivity (UI) and FbAccessibilityService (enforcement).
 */
object Prefs {
    private const val FILE = "fbblocker_prefs"

    private const val KEY_BLOCK_REELS_FEED = "block_reels_feed"
    private const val KEY_BLOCK_REELS_TAB = "block_reels_tab"
    private const val KEY_BLOCK_FRIEND_SUGGEST = "block_friend_suggest"
    private const val KEY_REELS_KEYWORDS = "reels_keywords"
    private const val KEY_FRIEND_KEYWORDS = "friend_keywords"

    val DEFAULT_REELS_KEYWORDS = listOf(
        "Reels",
        "Reels và video ngắn",
        "Video ngắn"
    )

    val DEFAULT_FRIEND_KEYWORDS = listOf(
        "People You May Know",
        "People you may know",
        "Những người bạn có thể biết",
        "Có thể bạn biết",
        "Gợi ý kết bạn",
        "Suggested for you",
        "Add Friend",
        "Kết bạn"
    )

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isReelsFeedBlocked(ctx: Context) =
        prefs(ctx).getBoolean(KEY_BLOCK_REELS_FEED, true)

    fun isReelsTabBlocked(ctx: Context) =
        prefs(ctx).getBoolean(KEY_BLOCK_REELS_TAB, true)

    fun isFriendSuggestBlocked(ctx: Context) =
        prefs(ctx).getBoolean(KEY_BLOCK_FRIEND_SUGGEST, true)

    fun setFlags(ctx: Context, reelsFeed: Boolean, reelsTab: Boolean, friendSuggest: Boolean) {
        prefs(ctx).edit()
            .putBoolean(KEY_BLOCK_REELS_FEED, reelsFeed)
            .putBoolean(KEY_BLOCK_REELS_TAB, reelsTab)
            .putBoolean(KEY_BLOCK_FRIEND_SUGGEST, friendSuggest)
            .apply()
    }

    fun getReelsKeywords(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY_REELS_KEYWORDS, null)
            ?: return DEFAULT_REELS_KEYWORDS
        return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun getFriendKeywords(ctx: Context): List<String> {
        val raw = prefs(ctx).getString(KEY_FRIEND_KEYWORDS, null)
            ?: return DEFAULT_FRIEND_KEYWORDS
        return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun setKeywords(ctx: Context, reelsRaw: String, friendRaw: String) {
        prefs(ctx).edit()
            .putString(KEY_REELS_KEYWORDS, reelsRaw)
            .putString(KEY_FRIEND_KEYWORDS, friendRaw)
            .apply()
    }
}
