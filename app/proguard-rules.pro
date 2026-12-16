# 保留 WorkManager 反射实例化的 Worker
-keep class com.parcel.redesign.worker.NotificationListenerHealthWorker { *; }

# 保留四大组件（Manifest 注册 + 通知监听服务按类名比较）
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends androidx.work.ListenableWorker
-keep class com.parcel.redesign.service.ParcelNotificationListenerService { *; }

# 保留注解、泛型签名、内部类和行号（Compose/SaltUI/WorkManager 依赖）
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-keepclasseswithmembernames class * {
    native <methods>;
}

# Compose runtime / SaltUI 通过反射与元信息工作，保留其类成员
-keep class com.moriafly.salt.ui.** { *; }
-keep class androidx.compose.** { *; }

# 保留 Kotlin 元数据与枚举（IdentityCodeLauncher 等枚举）
-keep class kotlin.Metadata { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 保留数据模型（org.json 手动序列化字段）
-keep class com.parcel.redesign.data.** { *; }

# 忽略库类缺失的警告
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.compose.**
