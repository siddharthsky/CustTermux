# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in android-sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

-dontobfuscate
#-renamesourcefileattribute SourceFile
#-keepattributes SourceFile,LineNumberTable

# Preserve generic signatures
-keepattributes Signature

# Preserve Gson TypeToken
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Preserve model fields for Gson
-keep class com.termux.sky.plugins_utils.Plugin { *; }
-keepclassmembers class com.termux.sky.plugins_utils.Plugin {
    <fields>;
}

-keep class com.termux.sky.plugin_parser.ChannelModel { *; }
-keepclassmembers class com.termux.sky.plugin_parser.ChannelModel { <fields>; }

-keep class com.termux.sky.hanaplayer.MultiViewGroupManager** { *; }
-keepclassmembers class com.termux.sky.hanaplayer.MultiViewGroupManager** { <fields>; }

-keep class com.termux.sky.hanaplayer.CatchupActivity** { *; }
-keepclassmembers class com.termux.sky.hanaplayer.CatchupActivity** { <fields>; }

-keep class com.hzy.lib7z.** { *; }

-keep class com.startapp.** { *; }

-keep class com.truenet.** { *; }

-keepattributes Exceptions, InnerClasses, Signature, Deprecated, SourceFile,
LineNumberTable, *Annotation*, EnclosingMethod
-dontwarn android.webkit.JavascriptInterface
-dontwarn com.startapp.**

-dontwarn org.jetbrains.annotations.**
