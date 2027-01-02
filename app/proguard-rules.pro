# CodeBihin Messaging — R8 / ProGuard rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Firestore data models & API helpers
-keep class in.codebihin.messaging.data.** { *; }
-keepclassmembers class in.codebihin.messaging.data.** { *; }

# Keep WebRTC native/Java classes
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Keep AndroidX FileProvider & core service/receiver entrypoints
-keep class androidx.core.content.FileProvider { *; }
-keep class in.codebihin.messaging.CodeBihinSyncService { *; }
-keep class in.codebihin.messaging.CodeBihinMessagingService { *; }
-keep class in.codebihin.messaging.CodeBihinBootReceiver { *; }

# Keep Firebase / Play Services
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.credentials.**
