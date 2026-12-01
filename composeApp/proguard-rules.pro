# GymPro Android ProGuard / R8 Rules

# Keep line numbers & source files for readable crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Kotlin & Coroutines
-keepclassmembers class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# kotlinx.serialization
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.gympro.domain.**$$serializer { *; }
-keepclassmembers class com.gympro.domain.** { *** Companion; }
-keepclasseswithmembers class com.gympro.domain.** { kotlinx.serialization.KSerializer serializer(...); }
-keep class com.gympro.domain.dto.** { *; }
-keep class com.gympro.domain.model.** { *; }

# Ktor Client & CIO
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**

# Room KMP & Bundled SQLite
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.RoomDatabaseConstructor { *; }
-keep class androidx.room.** { *; }
-keep class androidx.sqlite.** { *; }
-keep class com.gympro.data.local.** { *; }
-dontwarn androidx.room.**

# Koin DI
-keep class org.koin.** { *; }
-keepclassmembers class * {
    @org.koin.core.annotation.* <methods>;
}
-dontwarn org.koin.**
