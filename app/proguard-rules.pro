-dontwarn org.commonmark.ext.gfm.strikethrough.Strikethrough

# ML Kit creates its components using reflection
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
