# All-in 上游大量使用反射且关闭了自身混淆；内嵌进 EtaX（release 开启 R8）时必须完整保留。
-keep class com.gaeul.allin.** { *; }
-keep class fi.iki.elonen.** { *; }
-keep class com.github.luben.zstd.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn com.gaeul.allin.**
-dontwarn fi.iki.elonen.**
