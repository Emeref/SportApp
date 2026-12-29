# SportApp :wear — ProGuard / R8 rules

# Preserve line numbers and annotations for diagnostics, Gson, Room, Hilt
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-keepattributes *Annotation*

# @Keep classes & members
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Enum values() and valueOf(String) used by Gson / DataStore / Room
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Gson & TypeToken reflection
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * extends com.google.gson.reflect.TypeToken { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# App Room entities, Data Layer payloads & DataStore models
-keep class com.example.sportapp.data.db.** { *; }
-keep class com.example.sportapp.data.model.** { *; }
-keep class com.example.sportapp.presentation.settings.HealthData { *; }
-keep class com.example.sportapp.presentation.settings.Gender { *; }
-keep class com.example.sportapp.presentation.settings.WidgetItem { *; }
-keep class com.example.sportapp.presentation.settings.ReportingPeriod { *; }
-keep class com.example.sportapp.presentation.settings.ScreenBehavior { *; }
-keep class com.example.sportapp.presentation.settings.AppLanguage { *; }
-keep class com.example.sportapp.presentation.settings.UserSettings { *; }
-keep class com.example.sportapp.presentation.workout.LiveMetricsPayload { *; }
-keep class com.example.sportapp.presentation.workout.LiveTraceBackfillPayload { *; }
-keep class com.example.sportapp.presentation.workout.LiveMetricsBackfillPayload { *; }

# Wear OS Tiles / Complications / Horologist / Ongoing Activity
-keep class androidx.wear.tiles.** { *; }
-keep class androidx.wear.watchface.** { *; }
-keep class androidx.wear.ongoing.** { *; }
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.StringConcatFactory
