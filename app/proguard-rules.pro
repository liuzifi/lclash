# JNI bridge: keep class and callback interfaces reachable by name.
-keep class com.lclash.core.Core { *; }
-keep interface com.lclash.core.InvokeInterface { *; }
-keep interface com.lclash.core.TunInterface { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
