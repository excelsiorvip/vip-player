-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# VLC engine: the native library calls back into these classes by name.
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.**

# Smaller code: move all kept-but-renamable classes into one package with short names.
-repackageclasses ''
