# JGit
-keep class org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**

# Apache MINA / sshd (not used at runtime, but pulled transitively)
-dontwarn org.apache.sshd.**
-dontwarn org.slf4j.**

# sora-editor
-keep class io.github.rosemoe.sora.** { *; }
-keep class io.github.dingyi222666.monarch.** { *; }
-dontwarn io.github.rosemoe.sora.**
-dontwarn io.github.dingyi222666.monarch.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kotlin metadata used by reflection-heavy libraries
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
