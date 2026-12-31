package com.uxlancher.launcher.core

import android.content.pm.ApplicationInfo

/** Sorts apps for the App Library: the developer's declared category first, then words in the package name. */
object AppCategorizer {
    private val words: List<Pair<AppCategory, List<String>>> = listOf(
        AppCategory.SOCIAL to listOf("whatsapp", "telegram", "messag", "mms", "facebook", "instagram", "snapchat", "twitter", "discord", "signal", "social", "chat", "dialer", "contacts", "linkedin", "reddit", "threads", "phone", "skype", "viber"),
        AppCategory.PHOTOS to listOf("camera", "photo", "gallery", "video", "snapseed", "lightroom"),
        AppCategory.AUDIO to listOf("music", "spotify", "audio", "podcast", "sound", "radio", "recorder"),
        AppCategory.FINANCE to listOf("bank", "wallet", "pay", "finance", "money", "invest", "crypto", "upi"),
        AppCategory.SHOPPING to listOf("shop", "amazon", "ebay", "store", "vending", "market", "food", "grocery"),
        AppCategory.TRAVEL to listOf("maps", "travel", "uber", "lyft", "airline", "flight", "hotel", "airbnb", "booking", "transit", "waze"),
        AppCategory.HEALTH to listOf("health", "fitness", "workout", "medical", "meditat", "sleep", "strava"),
        AppCategory.NEWS to listOf("news", "reader", "kindle", "magazine", "feed", "books"),
        AppCategory.ENTERTAINMENT to listOf("youtube", "netflix", "disney", "hulu", "twitch", "tv", "movie", "stream"),
        AppCategory.GAMES to listOf("game", "chess", "puzzle", "arcade"),
        AppCategory.PRODUCTIVITY to listOf("mail", "gm", "calendar", "docs", "drive", "office", "note", "keep", "slack", "teams", "task", "todo", "meet", "zoom", "word", "excel", "notion"),
        AppCategory.UTILITIES to listOf("settings", "calculator", "clock", "deskclock", "file", "documentsui", "browser", "chrome", "firefox", "weather", "tools", "launcher", "vpn", "scanner", "flashlight"),
    )
    // Split on dots and separators so "com.pay" matches but "com.display" does not.
    private val separators = Regex("[._\\-0-9]+")

    fun categorize(pkg: String, declared: Int, flags: Int = 0): AppCategory {
        fromDeclared(declared)?.let { return it }
        val parts = pkg.lowercase().split(separators).drop(1)
        words.firstOrNull { (_, w) -> parts.any { p -> w.any { if (it.length <= 3) p == it else p.startsWith(it) || (it.length >= 5 && it in p) } } }?.let { return it.first }
        return if (flags and ApplicationInfo.FLAG_SYSTEM != 0) AppCategory.UTILITIES else AppCategory.OTHER
    }

    private fun fromDeclared(c: Int) = when (c) {
        ApplicationInfo.CATEGORY_GAME -> AppCategory.GAMES
        ApplicationInfo.CATEGORY_AUDIO -> AppCategory.AUDIO
        ApplicationInfo.CATEGORY_VIDEO -> AppCategory.ENTERTAINMENT
        ApplicationInfo.CATEGORY_IMAGE -> AppCategory.PHOTOS
        ApplicationInfo.CATEGORY_SOCIAL -> AppCategory.SOCIAL
        ApplicationInfo.CATEGORY_NEWS -> AppCategory.NEWS
        ApplicationInfo.CATEGORY_MAPS -> AppCategory.TRAVEL
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppCategory.PRODUCTIVITY
        else -> null
    }
}
