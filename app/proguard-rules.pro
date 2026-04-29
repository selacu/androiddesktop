# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep all public classes and methods
-keep public class * {
    public *;
}

# Keep remote desktop related classes
-keep class com.example.remotedesktop.** { *; }

# Keep ConnectionManager and its inner classes/interfaces
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.example.remotedesktop.ConnectionManager {
    *;
}
-keep class com.example.remotedesktop.ConnectionManager$* {
    *;
}

# Keep RemoteDesktopView
-keep class com.example.remotedesktop.RemoteDesktopView {
    *;
}

# Keep MainActivity
-keep class com.example.remotedesktop.MainActivity {
    *;
}

# Keep ViewBinding
-keep class * implements androidx.viewbinding.ViewBinding {
    public static * inflate(android.view.LayoutInflater);
    public static * inflate(android.view.LayoutInflater, android.view.ViewGroup, boolean);
    public static * bind(android.view.View);
}

# Keep Material Components
-keep class com.google.android.material.** { *; }
-dontwarn com.google.android.material.**

# Keep AndroidX libraries
-keep class androidx.** { *; }
-keep interface androidx.** { *; }
-dontwarn androidx.**

# Keep Kotlin
-keep class kotlin.** { *; }
-keep class org.jetbrains.kotlin.** { *; }
-dontwarn kotlin.**
-dontwarn org.jetbrains.kotlin.**

# Keep coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Optimization rules
-dontoptimize
-dontpreverify
