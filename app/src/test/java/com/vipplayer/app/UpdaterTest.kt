package com.vipplayer.app

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdaterTest {
    private val base = "https://github.com/excelsiorvip/vip-player/releases/download/latest"

    @Test fun picksTheSmallApkFirstThenTheUniversalOne() {
        assertEquals(
            listOf("$base/VIP-Player-arm64-v8a.apk", "$base/VIP-Player.apk"),
            Updater.candidates("$base/VIP-Player.apk", "arm64-v8a"),
        )
        assertEquals(
            listOf("https://x.example/a/VIP-Player-armeabi-v7a.apk?t=1", "https://x.example/a/VIP-Player.apk?t=1"),
            Updater.candidates("https://x.example/a/VIP-Player.apk?t=1", "armeabi-v7a"),
        )
    }

    @Test fun keepsOtherLinksAndUnknownCpus() {
        assertEquals(listOf("$base/VIP-Player.apk"), Updater.candidates("$base/VIP-Player.apk", null))
        assertEquals(listOf("https://x.example/my-app.apk"), Updater.candidates("https://x.example/my-app.apk", "arm64-v8a"))
        assertEquals(listOf("$base/VIP-Player-arm64-v8a.apk"), Updater.candidates("$base/VIP-Player-arm64-v8a.apk", "arm64-v8a"))
    }
}
