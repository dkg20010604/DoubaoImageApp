# ---------------------------------------------------------------------------
# 崩溃栈可读性：保留源文件名与行号（release 也能定位到具体行）
# ---------------------------------------------------------------------------
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# kotlinx.serialization：@Serializable 的序列化器由编译器插件生成，
# R8 需要知道这些成员被反射/间接引用，不能删改名。
# ---------------------------------------------------------------------------
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keep,includedescriptorclasses class com.doubao.imageapp.**$$serializer { *; }
-keepclassmembers class com.doubao.imageapp.** {
    *** Companion;
}
-keepclasseswithmembers class com.doubao.imageapp.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 通用兜底：任何类里带 serializer() 的伴生对象都保留
-if class **$$serializer
-keep class **$$serializer { *; }

# ---------------------------------------------------------------------------
# OkHttp：以下平台相关依赖在 Android 上不存在，属正常缺失，避免 R8 报错
# ---------------------------------------------------------------------------
-dontwarn org.conicrypt.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---------------------------------------------------------------------------
# 协程：内部实现含大量反射入口，官方建议保留
# ---------------------------------------------------------------------------
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# ---------------------------------------------------------------------------
# 保留本 App 的入口与数据模型（后续接入 Room/序列化时避免被裁掉）
# ---------------------------------------------------------------------------
-keep class com.doubao.imageapp.data.model.** { *; }
