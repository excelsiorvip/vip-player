-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# VLC engine: the native library calls back into these classes by name.
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.**
