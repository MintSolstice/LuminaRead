# Rhino JS 引擎
-keep class org.mozilla.javascript.** { *; }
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

# 在线书源、数据模型、偏好配置与数据库实体
-keep class com.luminaread.app.core.source.** { *; }
-keep class com.luminaread.app.core.model.** { *; }
-keep class com.luminaread.app.data.prefs.** { *; }
-keep class com.luminaread.app.data.db.** { *; }

# Haze / Kyant Backdrop AGSL 液态玻璃 / Capsule
-keep class dev.chrisbanes.haze.** { *; }
-dontwarn dev.chrisbanes.haze.**
-keep class com.kyant.backdrop.** { *; }
-dontwarn com.kyant.backdrop.**
-keep class com.kyant.capsule.** { *; }
-dontwarn com.kyant.capsule.**

# 繁简转换（quick-chinese-transfer）、TTS 朗读服务与 AI 伴读
-keep class com.github.liuyueyi.** { *; }
-dontwarn com.github.liuyueyi.**
-keep class com.luminaread.app.core.tts.** { *; }
-dontwarn com.luminaread.app.core.tts.**
-keep class com.luminaread.app.core.ai.** { *; }
-dontwarn com.luminaread.app.core.ai.**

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
