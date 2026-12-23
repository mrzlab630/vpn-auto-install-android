# Kotlin serialization supplies its own consumer rules. Retain the generic
# signatures and annotations used to resolve serializers on release builds.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable

# JSch resolves the SSH registry (including SshSessionFactory's BC overrides)
# by name and calls getDeclaredConstructor(). Some constructors are package-private.
-keep class com.jcraft.jsch.** { <init>(); }

# Optional JSch integrations not used on Android: GSS, desktop agents and loggers.
-dontwarn org.ietf.jgss.**
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.slf4j.**
-dontwarn org.apache.logging.log4j.**
