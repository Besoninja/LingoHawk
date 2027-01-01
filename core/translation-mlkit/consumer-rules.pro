# ML Kit creates its registrars by name with their empty constructor. Its own rules (written for
# firebase-components 16) keep the classes but not the constructor, which R8 now removes. The
# app crashes at start-up without this one.
-keep class * implements com.google.firebase.components.ComponentRegistrar { void <init>(); }

# JNA works by name at run time and ships no shrinker rules. NativeLogFloor needs it; if it breaks,
# translation refuses to run.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
-keep class com.sun.jna.** { *; }
-keepclasseswithmembers class * { native <methods>; }
# JNA's desktop-only helpers reference AWT, which Android does not have.
-dontwarn java.awt.**
