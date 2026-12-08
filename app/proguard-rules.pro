# DWIX Remote Controller ProGuard / R8 Rules
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes *Annotation*

# Kotlinx Serialization
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.dwixlabs.remotecontroller.core.network.protocol.**$$serializer { *; }
-keepclassmembers class com.dwixlabs.remotecontroller.core.network.protocol.** {
    *** Companion;
}

# Retrofit / OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes Exceptions
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}

# WebRTC native JNI bindings
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Strip debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
