# Kotlin serialization supplies its own consumer rules. Retain the generic
# signatures and annotations used to resolve serializers on release builds.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
