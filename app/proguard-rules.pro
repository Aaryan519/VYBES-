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
