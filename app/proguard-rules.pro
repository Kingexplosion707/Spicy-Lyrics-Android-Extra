# R8 rules for the release build. Libraries bring their own rules (OkHttp, Retrofit, Coil,
# Compose); these cover what this app does by reflection.

# Gson reads and writes these by field name: the disk cache of picked lyrics and romanizations,
# and LRCLIB's responses.
-keepclassmembers class com.tx24.spicyplayer.lyrics.NextLyricsBackend$StoredPick { <fields>; }
-keepclassmembers class com.tx24.spicyplayer.lyrics.NextLyricsBackend$StoredAttempt { <fields>; }
-keepclassmembers class com.tx24.spicyplayer.lyrics.NextLyricsBackend$StoredRoman { <fields>; }
-keepclassmembers class com.tx24.spicyplayer.network.data.RemoteLyricsPayload { <fields>; }
-keepclassmembers class com.tx24.spicyplayer.network.data.LyricsAttribution { <fields>; }
-keepclassmembers class com.tx24.spicyplayer.network.data.LyricsContributor { <fields>; }
-keep class com.tx24.spicyplayer.network.model.** { <fields>; <init>(...); }

# Translation cache entries are also serialized by field name, including their provider enum.
-keep class com.tx24.spicyplayer.translation.DiskTranslationCache$Entry { <fields>; <init>(...); }
-keep class com.tx24.spicyplayer.translation.TranslationKey { <fields>; <init>(...); }
-keep class com.tx24.spicyplayer.translation.TranslationResult { <fields>; <init>(...); }
-keep enum com.tx24.spicyplayer.translation.TranslationProvider { *; }
-keep enum com.tx24.spicyplayer.translation.TranslationOrigin { *; }
-keep class com.tx24.spicyplayer.translation.DiskGeniusTranslationCache$Entry { <fields>; <init>(...); }
-keep class com.tx24.spicyplayer.translation.GeniusTranslationPair { <fields>; <init>(...); }

# Retrofit builds the LRCLIB client from this interface's annotations and generic signatures.
-keep interface com.tx24.spicyplayer.network.service.LyricsService { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Kuromoji finds its dictionary next to its own classes, so their package names must stay.
-keep class com.atilika.kuromoji.** { *; }

# OkHttp's optional TLS platforms (BouncyCastle, Conscrypt, OpenJSSE) are never used on
# Android, but OkHttp 5.x no longer ships the -dontwarn rules it carried through 4.x
# (META-INF/proguard/okhttp3.pro), so R8 fails on the missing classes without these.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Crash traces stay readable with the mapping file.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# The Essentials island's payloads go over the wire as Gson JSON, read by field name, and its
# binder interfaces are matched by name.
-keep class com.sameerasw.island.sdk.** { *; }
-keepclassmembers class com.sameerasw.island.sdk.** { *; }

# NewPipe Extractor (haptics heard from the song's own audio): Rhino runs YouTube's player
# script by reflection, and the extractor finds its date patterns by class name.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.engine.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

# Started by name in a process of the shell's own, through Shizuku, to name the music nearby.
-keep class com.tx24.spicyplayer.nearby.MusicRecognitionCommand { public static void main(java.lang.String[]); }

# The native library (native/) finds its functions by these names.
-keepclasseswithmembernames class com.tx24.spicyplayer.nativecore.SpicyNative {
    native <methods>;
}

# Started by name in a process of the shell's own, through Shizuku (the control centre's tiles).
-keep class com.tx24.spicyplayer.shade.system.HotspotCommand { public static void main(java.lang.String[]); }
-keep class com.tx24.spicyplayer.shade.system.ShadeHelper { public <init>(); public <init>(android.content.Context); }
