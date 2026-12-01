# Keep JavascriptInterface methods on SmftaApkBridge
-keepclassmembers class com.smfta.aipro.bridge.SmftaApkBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
