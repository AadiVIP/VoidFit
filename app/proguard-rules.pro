# ---------------------------------------------------------------------------
# VoidFit R8 rules
#
# The app is reflection-light on purpose, but three libraries are not: Room,
# Kotlinx Serialization and ML Kit all resolve members by name at runtime. The
# rules below are the minimum needed to keep those working in a minified release
# build, and nothing broader — an over-broad `-keep class **` would make R8
# pointless and inflate the APK.
# ---------------------------------------------------------------------------

# Keep Kotlin metadata used by reflection in Room and Hilt generated code.
-keep class kotlin.Metadata { *; }
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, MethodParameters

# --------------------------------------------------------------------- Room
# Generated DAO/_Impl classes and entity classes: Room reads column names and
# field names reflectively through generated code.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep,allowobfuscation class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# Room's generated code references these at runtime.
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**

# ----------------------------------------------------------------- Hilt/Dagger
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# ------------------------------------------------------------------ Entities
# Room's entities are POJOs whose *field names* are part of the schema. The
# annotation rule above covers `@Entity`, but the mappers and DTOs that travel
# through the database layer need their properties too.
-keep class com.voidstack.fitness.database.mapper.** { *; }
-keep class com.voidstack.fitness.database.entity.** { *; }

# ------------------------------------------------------- Kotlinx Serialization
# Serializers are looked up by generated code, and the `Companion.serializer()`
# accessor is the lookup entry point.
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault
-keep,includedescriptorclasses class com.voidstack.fitness.**$$serializer { *; }
-keepclassmembers class com.voidstack.fitness.** {
    *** Companion;
}
-keepclasseswithmembers class com.voidstack.fitness.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Serializable classes themselves: R8 must not strip their constructor params.
-keep,includedescriptorclasses class com.voidstack.fitness.** implements kotlinx.serialization.Serializable { *; }
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# ------------------------------------------------------------- AI wire types
# The AI layer builds its JSON by hand for requests, but it *decodes* provider
# envelopes and is the one place a release build could silently lose an enum
# constant (AiRole's `wireName`). Keep the whole AI surface plus its enums.
-keep class com.voidstack.fitness.domain.ai.** { *; }
-keep class com.voidstack.fitness.data.ai.** { *; }
-keepclassmembers enum com.voidstack.fitness.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---------------------------------------------------------------- Health Connect
-keep class androidx.health.connect.client.** { *; }
-dontwarn androidx.health.connect.client.**

# ----------------------------------------------------------------------- Ktor
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.coroutines.**

# ---------------------------------------------------------------------- ML Kit
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# ---------------------------------------------------------------------- ZXing
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# ------------------------------------------------------------- Compose runtime
# Compose generates lambda classes that reference themselves; R8's default rules
# handle most of it, but the runtime's reflection over `@Composable` signatures
# needs the annotation retained.
-keep @androidx.compose.runtime.Composable class * { *; }

# Strip debug logging from release builds without changing control flow.
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}
