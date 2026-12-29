# SportApp :mobile — ProGuard / R8 rules

# Preserve line numbers and annotations for diagnostics, Gson, Retrofit, Room, Hilt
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

# App Room entities, Data Layer payloads, DataStore models & Strava DTOs
-keep class com.example.sportapp.data.db.** { *; }
-keep class com.example.sportapp.data.model.** { *; }
-keep class com.example.sportapp.data.strava.model.** { *; }
-keep class com.example.sportapp.data.strava.api.** { *; }
-keep class com.example.sportapp.presentation.settings.HealthData { *; }
-keep class com.example.sportapp.presentation.settings.Gender { *; }
-keep class com.example.sportapp.presentation.settings.WidgetItem { *; }
-keep class com.example.sportapp.presentation.settings.ReportingPeriod { *; }
-keep class com.example.sportapp.presentation.settings.ThemeMode { *; }
-keep class com.example.sportapp.presentation.settings.AppMapType { *; }
-keep class com.example.sportapp.presentation.settings.ExportFormat { *; }
-keep class com.example.sportapp.presentation.livetracking.LiveMetricsPayload { *; }
-keep class com.example.sportapp.presentation.livetracking.LiveTraceBackfillPayload { *; }
-keep class com.example.sportapp.presentation.livetracking.LiveMetricsBackfillPayload { *; }

# Garmin FIT SDK (uses reflection on message definitions and fields)
-keep class com.garmin.fit.** { *; }
-dontwarn com.garmin.fit.**

# Retrofit / OkHttp / optional TLS providers
-keepattributes Exceptions
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.StringConcatFactory

# Health Connect
-keep class androidx.health.connect.client.** { *; }

# Google Play Billing
-keep class com.android.billingclient.api.** { *; }
