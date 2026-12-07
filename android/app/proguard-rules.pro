# Sherpa-ONNX JNI
-keep class com.k2fsa.sherpa.onnx.** { *; }

# LiteRT-LM
-keep class com.google.ai.edge.litertlm.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Dictated text and window titles are logged below warning level; strip those calls.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# litertlm 0.20 pulls a newer WorkManager/Room; without these R8 drops the generated database implementation.
-keep class * extends androidx.room.RoomDatabase { <init>(...); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
