# JNI entry points and SDL's Java glue are called from native code by name.
-keep class dev.boltnative.core.NativeCore { *; }
-keep class org.libsdl.app.** { *; }
-keep class dev.boltnative.game.EngineActivity { *; }
# SafeHouse's Java layer (Sly): its native code calls NativeBridge and the activities by name.
-keep class org.safehouse.android.** { *; }
-dontwarn org.safehouse.android.**
