# Rhino JS 引擎与书源 JS 桥接对象（供脚本反射调用，必须保留）
-keep class org.mozilla.javascript.** { *; }
-keep class com.luminaread.app.core.source.RhinoJsBridge { *; }
-keep class com.luminaread.app.core.source.RhinoJsBridge$* { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**

# JsonPath
-keep class com.jayway.jsonpath.** { *; }
-keep class net.minidev.json.** { *; }
-dontwarn com.jayway.jsonpath.**
-dontwarn net.minidev.json.**
-dontwarn org.slf4j.**
-dontwarn org.codehaus.jackson.**
-dontwarn com.fasterxml.jackson.**
-dontwarn com.google.gson.**

# JsoupXpath & Jsoup
-keep class org.seimicrawler.xpath.** { *; }
-keep class cn.wanghaomiao.xpath.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn org.seimicrawler.xpath.**
-dontwarn cn.wanghaomiao.xpath.**
-dontwarn org.jsoup.**

# 数据模型、偏好配置与 Room 数据库实体（其余纯 Kotlin 业务/UI 库交由 R8 深度内联与无用代码剪枝）
-keep class com.luminaread.app.core.model.** { *; }
-keep class com.luminaread.app.data.prefs.** { *; }
-keep class com.luminaread.app.data.db.** { *; }

# 第三方液态玻璃与繁简转换库（仅压制可选告警，不整包锁死以允许 R8 瘦身 DEX）
-dontwarn dev.chrisbanes.haze.**
-dontwarn com.kyant.backdrop.**
-dontwarn com.kyant.capsule.**
-keep class com.github.liuyueyi.** { *; }
-dontwarn com.github.liuyueyi.**
-dontwarn com.luminaread.app.core.tts.**
-dontwarn com.luminaread.app.core.ai.**

# Release 无损剥离低级别调试日志调用
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# kotlinx.serialization 全量防护（修复 Release R8 下 enum / Serializable / $$serializer 反射失败）
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers @kotlinx.serialization.Serializable class * {
    *** Companion;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers enum com.luminaread.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}
-keepclassmembers class com.luminaread.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.luminaread.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 屏蔽可选桌面 / JNA / AWT / Jakarta 类警告
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn com.sun.jna.**
-dontwarn jakarta.**
-dontwarn org.apache.commons.lang3.**
-dontwarn org.jetbrains.annotations.**
