# The face tracker's messages find their own fields by name.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}

# Its native code calls these by name.
-keep class com.google.mediapipe.framework.** { *; }
-keep class com.google.mediapipe.tasks.core.** { *; }

# Its logger works out who is calling from the names on the stack.
-keep class com.google.common.flogger.** { *; }

# Annotations and optional parts of the tracker that are not in the app.
-dontwarn com.google.mediapipe.proto.**
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**
