# Keep Kotlin metadata used by reflection in Room and Hilt generated code.
-keep class kotlin.Metadata { *; }
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod

# Room generated implementations
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }

# Kotlinx serialization
-keepattributes RuntimeVisibleAnnotations
-keep,includedescriptorclasses class com.voidstack.fitness.**$$serializer { *; }
-keepclassmembers class com.voidstack.fitness.** {
    *** Companion;
}
-keepclasseswithmembers class com.voidstack.fitness.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Ktor / OkHttp
-dontwarn org.slf4j.**
-dontwarn kotlinx.coroutines.**
-keep class io.ktor.** { *; }

# Health Connect
-keep class androidx.health.connect.client.** { *; }

# ML Kit
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
