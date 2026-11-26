-keep class ai.onnxruntime.** { *; }
-keep class com.trnzdeus.reed.ocrbench.** { *; }
# ML Kit finds its parts by name at run time: shrinking them away crashes its first use (seen 26 Nov 2026)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
