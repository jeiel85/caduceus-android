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
