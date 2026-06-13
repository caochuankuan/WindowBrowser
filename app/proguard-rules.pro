# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ============ Gson ============
-keepattributes Signature
-keepattributes *Annotation*

# Gson 使用的 TypeToken
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# 保留使用 @SerializedName 注解的字段
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# 保留项目中被 Gson 序列化/反序列化的 data class
-keep class com.compose.windowbrowser.WindowState { *; }
-keep class com.compose.windowbrowser.BrowserConfig { *; }

# ============ WebView JS Interface ============
-keepclassmembers class com.compose.windowbrowser.SyncJsInterface {
    @android.webkit.JavascriptInterface <methods>;
}