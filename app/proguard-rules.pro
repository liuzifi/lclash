# JNI bridge: keep class and callback interfaces reachable by name.
-keep class com.lclash.core.Core { *; }
-keep interface com.lclash.core.InvokeInterface { *; }
-keep interface com.lclash.core.TunInterface { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# QuickJS is loaded reflectively by JsOverrideEngine for JS config overrides.
-keep class app.cash.quickjs.** { *; }
-dontwarn app.cash.quickjs.**

# SnakeYAML resolves constructors and classes reflectively in some code paths.
-keep class org.yaml.snakeyaml.** { *; }
-dontwarn org.yaml.snakeyaml.**
