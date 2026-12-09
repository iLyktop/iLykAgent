# Keep JSBridge methods
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
