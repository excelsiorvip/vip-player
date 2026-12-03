package com.vipplayer.app

import android.content.Context
import android.content.pm.PackageManager
import androidx.media3.common.MimeTypes
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

/** Chromecast setup: Google's default receiver app, so no receiver of our own is needed. */
class VipCastOptions : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

object CastSupport {
    /** Phones and tablets with Google Play services. TVs don't cast to other screens. */
    fun available(ctx: Context): Boolean {
        if (ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return false
        val ok = runCatching { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS }.getOrDefault(false)
        return ok && context(ctx) != null
    }

    @Suppress("DEPRECATION")
    fun context(ctx: Context): CastContext? = runCatching { CastContext.getSharedInstance(ctx) }.getOrNull()

    /**
     * Chromecast can't play raw MPEG-TS, so for Xtream live channels ask the
     * provider for the HLS version of the same channel (same login, same channel).
     */
    fun castUrl(url: String): String =
        if (url.contains("/live/") && url.endsWith(".ts")) url.removeSuffix(".ts") + ".m3u8" else url

    fun mime(url: String): String = when {
        url.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
        url.contains(".mpd") -> MimeTypes.APPLICATION_MPD
        url.contains(".mkv") -> MimeTypes.VIDEO_MATROSKA
        url.contains(".webm") -> MimeTypes.VIDEO_WEBM
        url.contains(".ts") -> MimeTypes.VIDEO_MP2T
        else -> MimeTypes.VIDEO_MP4
    }
}
