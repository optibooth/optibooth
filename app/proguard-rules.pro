# Add project specific ProGuard rules here.
-keep class com.caverock.androidsvg.** { *; }
-dontwarn com.caverock.androidsvg.**
-keep class com.google.zxing.** { *; }
-dontwarn java.lang.management.**
# libgraphics-core.so looks these up when it loads and refuses to load if one is missing. The library's own
# rules only apply once its surface classes are in use. Without them: CAMERAX_GPU_FAIL, no Ultra HDR photos.
-keep class androidx.graphics.surface.JniBindings { *; }
-keep class androidx.graphics.surface.SurfaceControlCompat$TransactionCommittedListener { *; }
-keep class androidx.graphics.surface.SurfaceControlCompat$TransactionCompletedListener { *; }
-keep class androidx.hardware.SyncFenceBindings { *; }
-keep class androidx.hardware.SyncFenceV19 { *; }
-keep class androidx.opengl.EGLBindings { *; }
