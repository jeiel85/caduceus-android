# JSch loads its ciphers, KEX and key classes by name (com.jcraft.jsch.JSch.config).
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
# Bouncy Castle providers are looked up through java.security.Provider.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-dontwarn org.bouncycastle.**
# JSch optional integrations that are not on Android.
-dontwarn org.apache.logging.log4j.**
-dontwarn org.slf4j.**
-dontwarn org.newsclub.net.unix.**
-dontwarn com.sun.jna.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
# WorkManager opens its Room database by reflection (Room.databaseBuilder instantiates
# androidx.work.impl.WorkDatabase_Impl through its no-arg constructor). With AGP 9 / R8 and
# work-runtime 2.10.1 the library's own rules did not keep that constructor, so every release
# build crashed at start in androidx.startup.InitializationProvider (v0.2.1 GitHub, v0.3.0 Play).
# tools/check_r8_keep.py verifies the release mappings in CI.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
