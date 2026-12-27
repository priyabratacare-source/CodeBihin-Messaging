# CodeBihin Messaging — R8 / ProGuard rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Firestore data models
-keep class in.codebihin.messaging.data.** { *; }
-keepclassmembers class in.codebihin.messaging.data.** { *; }

# Keep Firebase / Play Services
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.credentials.**
