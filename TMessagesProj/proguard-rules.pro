-keep public class com.google.android.gms.* { public *; }
-keepnames @com.google.android.gms.common.annotation.KeepName class *
-keepclassmembernames class * {
    @com.google.android.gms.common.annotation.KeepName *;
}

-keep @interface androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers class * { @androidx.annotation.Keep *; }

# R8 removes the constructor call of an unused library object but keeps its new-instance.
# ART registers the finalizer at allocation, so such a Path is finalized with mNativePath == 0,
# and on Android 6-7.1 the native Path finalizer dereferences it (SIGSEGV in FinalizerDaemon).
# Calls to kept constructors are never dropped, and kept Path fields keep their constructed values.
-keepclassmembers class * extends android.graphics.Path {
    <init>(...);
}
-keepclassmembers,allowobfuscation class * {
    android.graphics.Path *;
    android.graphics.Path[] *;
}

# org.webrtc and org.jni_zero: TMessagesProj_Modules/webrtc/consumer-rules.pro
# org.telegram.messenger: only the names that native code and reflection resolve at runtime.
# Before changing these rules see TMessagesProj/proguard-checklist.md and run Tools/r8_keep_check.py.
# Static JNI exports Java_org_telegram_messenger_<Class>_<method> (Utilities, Intro, MediaController, MrzRecognizer).
-keepclasseswithmembers,includedescriptorclasses class org.telegram.messenger.* {
    native <methods>;
}
# glassGram: the music player's time-stretch (jni/glassgram_audio/stretch_jni.cpp)
-keepclasseswithmembers class org.telegram.messenger.glassgramaudio.GlassgramAudioNative {
    native <methods>;
}
# gifvideo.cpp: FindClass + GetMethodID, called from the native reader.
-keep class org.telegram.messenger.AnimatedFileDrawableStream {
    int read(int, int);
    void cancel();
    boolean isFinishedLoadingFile();
    boolean isCanceled();
    java.lang.String getFinishedFilePath();
}
# NotificationBadge.BADGERS holds class literals, instances are made with Class.newInstance().
-keep class org.telegram.messenger.NotificationBadge$* implements org.telegram.messenger.NotificationBadge$Badger {
    <init>();
}
-keep class org.telegram.messenger.camera.* { *; }
# glassGram: the heap analysis finds the closed screens by this class's name (GlassgramLeakScan)
-keep class org.telegram.messenger.GlassgramLeakScan$Closed
-keep class org.telegram.messenger.secretmedia.* { *; }
-keep class org.telegram.messenger.support.* { *; }
-keep class org.telegram.messenger.support.* { *; }
-keep class org.telegram.messenger.time.* { *; }
-keep class org.telegram.messenger.video.* { *; }
-keep class org.telegram.messenger.voip.* { *; }
-keep class org.telegram.SQLite.** { *; }
-keep class org.telegram.tgnet.ConnectionsManager { *; }
-keep class org.telegram.tgnet.NativeByteBuffer { *; }
-keep class org.telegram.tgnet.RequestTimeDelegate { *; }
-keep class org.telegram.tgnet.RequestDelegate { *; }
-keep class org.telegram.ui.Stories.recorder.FfmpegAudioWaveformLoader { *; }
-keep class androidx.mediarouter.app.MediaRouteButton { *; }
-keepclassmembers class ** {
    @android.webkit.JavascriptInterface <methods>;
}

-keep class org.telegram.utils.code.highlight.PrismaHighlighter {
    private static native <methods>;
}

# https://developers.google.com/ml-kit/known-issues#android_issues
-keep class com.google.mlkit.nl.languageid.internal.LanguageIdentificationJni { *; }

# WidgetSandbox: JNI_OnLoad uses RegisterNatives; backend methods are called by native workers.
-keep class org.telegram.utils.twidget.WidgetSandboxNative { *; }
# The client's share (filters, gesture arbiter) in the client library: static Java_* exports, resolved by name.
-keepclasseswithmembers,includedescriptorclasses class org.telegram.utils.twidget.WidgetClientNative {
    native <methods>;
}
-keep class org.telegram.utils.twidget.WidgetSandboxBackend { *; }
# The isolated engine process's backend (WidgetEngineService): the same JNI callbacks.
-keep class org.telegram.utils.twidget.WidgetEngineBackend { *; }
# The app zygote instantiates it by the name in the manifest (android:zygotePreloadName).
-keep class org.telegram.utils.twidget.WidgetEnginePreload { *; }

# Huawei Services
-keep class com.huawei.hianalytics.**{ *; }
-keep class com.huawei.updatesdk.**{ *; }
-keep class com.huawei.hms.**{ *; }

# Don't warn about checkerframework and Kotlin annotations
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**

-keep class io.nano.tex.** {*;}

-keep class org.telegram.tgnet.** { *; }

# JLatexMath: macro/atom classes are loaded reflectively by Class.forName
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
-dontwarn org.scilab.forge.jlatexmath.**

# Use -keep to explicitly keep any other classes shrinking would remove
#-dontoptimize
#-dontobfuscate

# Glassgram plugins: Python plugins reach app classes, fields and methods by name
-keep class org.telegram.** { *; }
# exteraGram's plugin engine and the classes plugins made for it import (ExteraConfig, AppUtils, ...),
# reached from Python by name
-keep class com.exteragram.** { *; }
# The Java code plugins carry (a dex of their own, like NoForwardLimit's, built with Kotlin) links
# to the app's Kotlin library and to androidx classes by name, as exteraGram has them
-keep class kotlin.** { *; }
-dontwarn kotlin.**
-keepnames class androidx.** { *; }
-keep class com.chaquo.python.** { *; }
-keep class de.robv.android.xposed.** { *; }
-keep class com.aliucord.hook.** { *; }
-keep class com.android.dx.** { *; }
-dontwarn com.android.dx.**
-dontwarn com.chaquo.python.**

# Vosk (offline transcription) binds its native functions through JNA by name
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# glassGram's tunnel: libXray's gomobile bindings, called by reflection and from Go
-keep class libXray.** { *; }
-keep class go.** { *; }

# ElyxCore imports org.mvel2.MVEL from Python (Chaquopy), so R8 cannot see the
# entry points or the reflective expression evaluator's references. Keep the
# Android-compatible MVEL runtime, including its dynamically loaded optimizers.
# The optional desktop JSR-223 integration is not used on Android.
-keep class !org.mvel2.jsr223.**,org.mvel2.** { *; }

# MVEL's optional Java SE JSR-223 bridge references javax.script, which Android does not
# provide. Plugins call MVEL.compileExpression/executeExpression directly instead.
# Suppress only these missing desktop scripting API references during release R8.
-dontwarn javax.script.**

# Keep the platform callbacks that R8 cannot see in the API 37 stubs.
-keepclassmembers class androidx.biometric.internal.FingerprintManagerCompat$Api23Impl$1 {
    <methods>;
}
