# DraftRig 3D — Hardened R8 / ProGuard Rules for previewRelease & Release Builds
# Preserves all 11 C++17 JNI bridges, Room DB v3 (MIGRATION_2_3), Scene JSON models, and FileProvider.
# Intentionally avoids blanket `-keep class androidx.compose.**` so R8 strips unused Material/Compose bytecode.

-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,SourceFile,LineNumberTable

# 1. Preserve @Keep annotated classes and all JNI native entrypoints for libdraftrig_native.so
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Explicit keep rules for all 14 JNI bridge classes (called across C++ <-> Kotlin boundary)
-keep class com.example.engine.audio.NativeLipSyncBridge { *; }
-keep class com.example.engine.gl.NativePbrBakerBridge { *; }
-keep class com.example.engine.gl.NativePbrUvKitBridge { *; }
-keep class com.example.engine.io.NativeDracoBridge { *; }
-keep class com.example.engine.mesh.NativeMeshUvProBridge { *; }
-keep class com.example.engine.model.NativeMathBridge { *; }
-keep class com.example.engine.model.NativeModelingBridge { *; }
-keep class com.example.engine.model.NativeTurboBatchBridge { *; }
-keep class com.example.engine.model.NativeTurboV2Bridge { *; }
-keep class com.example.engine.model.NativeUvBakerBridge { *; }
-keep class com.example.engine.physics.CharacterClothNativeBridge { *; }
-keep class com.example.engine.physics.NativePhysicsBridge { *; }
-keep class com.example.engine.scripting.NativePythonBridge { *; }
-keep class com.example.engine.vfx.NativeVfxBridge { *; }

# 2. Preserve Room Database v3, generated _Impl classes, DAOs, Entities, and MIGRATION_2_3
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.room.migration.Migration { *; }
-keep class com.example.data.StudioDatabase { *; }
-keep class com.example.data.StudioDatabase_Impl { *; }
-keep class com.example.data.StudioDatabase$* { *; }
-keep class com.example.data.StudioDao { *; }
-keep class com.example.data.StudioDao_Impl { *; }
-keep class com.example.data.ProjectEntity { *; }
-keep class com.example.data.LibraryAssetEntity { *; }
-keep class com.example.data.SavedPoseEntity { *; }
-keep class com.example.data.SavedMaterialEntity { *; }

# 3. Preserve Scene JSON serialization, enums, org.json, FileProvider, and Parcelables
-keep class com.example.data.SceneSerializer { *; }
-keep class com.example.engine.model.** { *; }
-keep class com.example.engine.model.OnionSkinConfig { *; }
-keep class com.example.engine.model.VfxEmitterConfig { *; }
-keep class com.example.engine.model.VfxParticlePreset { *; }
-keep class com.example.engine.model.KeyframeEasingPreset { *; }
-keep class com.example.engine.physics.** { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class org.json.** { *; }
-keep class androidx.core.content.FileProvider { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# 4. Preserve Google Filament 1.82.0 native JNI bridge classes & inner fields (e.g. Renderer$FrameInfo #10756)
-keep class com.google.android.filament.** { *; }
-keepclassmembers class com.google.android.filament.** { *; }

