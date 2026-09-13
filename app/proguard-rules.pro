-keep class com.callvault.pro.database.** { *; }
-keepattributes *Annotation*
-keep class * extends androidx.room.RoomDatabase

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers @androidx.room.Entity class * { *; }

# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }

# Media3 ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Kotlin coroutines
-keep class kotlinx.coroutines.** { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}

# DataStore
-keep class androidx.datastore.** { *; }

# CallVaultPro models (Room entities must be kept)
-keep class com.callvault.pro.database.** { *; }
-keep class com.callvault.pro.domain.model.** { *; }
