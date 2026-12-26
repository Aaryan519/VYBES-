# VYBES Production R8 / ProGuard Rules
# Preserves stack trace line numbers for Play Console / diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin Metadata & Annotations
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlin.Metadata { *; }

# Keep AndroidX / Compose / @Keep models
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Moshi JSON adapters & generated classes
-keepclassmembers class * {
    @com.squareup.moshi.* <fields>;
    @com.squareup.moshi.* <methods>;
}
-keep class com.squareup.moshi.** { *; }
-keep class **JsonAdapter { *; }

# Retrofit & OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Firebase Firestore / Auth / Messaging POJOs & models
-keep class com.example.data.model.** { *; }
-keepclassmembers class com.example.data.model.** {
    public <init>(...);
    <fields>;
}
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# Media3 / ExoPlayer
-keepclassmembers class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# LiveKit Android SDK (2.32.0) & prefixed WebRTC
# Note: livekit-ffi-android-0.13.2.aar ships an empty consumer proguard.txt and
# android-prefixed-150.7871.10.aar ships none. Keep rules below mirror verified
# consumer rules from livekit-android-2.32.0.aar; isMinifyEnabled stays false
# in app/build.gradle.kts until a signed release build is verified on physical devices.
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.livekit.android.**$$serializer { *; }
-keepclasseswithmembers class io.livekit.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembernames,includedescriptorclasses class livekit.org.webrtc.** {
    native <methods>;
}
-keepclasseswithmembers,includedescriptorclasses class * {
    @livekit.**.CalledByNative <methods>;
}
-keepclasseswithmembers,includedescriptorclasses class * {
    @livekit.**.CalledByNativeUnchecked <methods>;
}
-keep class android.gov.nist.javax.sdp.parser.*Parser { *; }
-keep class android.gov.nist.javax.sdp.parser.ParserFactory { *; }
