# Keep Android framework components cleanly for release builds
-keep public class com.example.ScreenshotsApp
-keep public class com.example.MainActivity
-keep public class com.example.capture.CaptureRequestActivity
-keep public class com.example.capture.PartialCaptureActivity
-keep public class com.example.service.ScreenshotTileService
-keep public class com.example.service.ScreenCaptureService
-keep public class com.example.service.ScreenshotAccessibilityService

# Keep DataStore protobuf runtime if shrinking is enabled in release builds
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Preserve Compose & coroutine line numbers for clean crash reports if ever needed
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
