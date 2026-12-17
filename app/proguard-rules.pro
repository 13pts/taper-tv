# R8 rules for TaperTV. The libraries bring their own; these are the app's.

# TaperTV is sideloaded, never published to a store, so crash traces that read plainly are worth
# more than the few hundred KB renaming would save. R8 still shrinks and optimizes everything.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Annotation-only libraries that Guava (pulled in by Media3) points at but doesn't ship.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**

# The live cam player's page calls back into the app by these method names.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
