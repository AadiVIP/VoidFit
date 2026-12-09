# Keep the Ktor engine and serialization metadata used by the OFF client.
-keep class io.ktor.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepattributes *Annotation*, InnerClasses
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
