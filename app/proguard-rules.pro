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

# Preserve @Keep annotated classes and all JNI native entrypoints for libdraftrig_native.so
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.example.engine.model.NativeTurboBatchBridge { *; }
-keep class com.example.engine.model.NativeMathBridge { *; }
-keep class com.example.engine.model.NativeModelingBridge { *; }
-keep class com.example.engine.model.NativeUvBakerBridge { *; }
-keep class com.example.engine.gl.NativePbrBakerBridge { *; }
-keep class com.example.engine.scripting.NativePythonBridge { *; }
-keep class com.example.engine.io.NativeDracoBridge { *; }
-keep class com.example.engine.physics.NativePhysicsBridge { *; }

