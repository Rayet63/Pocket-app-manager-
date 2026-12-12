# Keep the reflection- and JNI-heavy libraries intact.
-keep class io.github.muntashirakon.adb.** { *; }
-keep class org.conscrypt.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

-keepattributes Signature,*Annotation*,EnclosingMethod,InnerClasses

-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn io.github.muntashirakon.adb.**
-dontwarn moe.shizuku.**
-dontwarn rikka.shizuku.**
