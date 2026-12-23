# Preserve line numbers and anonymized source filenames for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Optional compile-time annotation packages referenced by third-party libraries.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Optional TLS/crypto providers checked dynamically by OkHttp on JVM/non-standard platforms.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Optional desktop/JVM packages referenced by pdfbox-android (unused on Android).
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn org.apache.commons.logging.**
-dontwarn org.apache.fontbox.**
-dontwarn org.spongycastle.**
-dontwarn com.gemalto.jp2.**

# Note: OkHttp, Coil, Compose, AndroidX, and Play Services ML Kit OCR bundle their own
# consumer ProGuard rules inside their AARs, which R8 applies automatically.
