# JNA's JNI dispatcher looks up classes and members by their original names.
-keep class com.sun.jna.* { *; }

# JNA resolves native YandexPdfLib symbols by the Java interface method names.
-keep interface io.github.audiz.core.JnaYandexLib {
    <methods>;
}

# JNA also ships desktop window helpers, which are unavailable on Android.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window
