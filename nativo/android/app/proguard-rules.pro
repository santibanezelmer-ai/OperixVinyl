# El puente JavaScript del WebView de MakerWorld se llama por reflexión.
-keepclassmembers class cl.calculadora3d.app.MakerWorldBridge {
    @android.webkit.JavascriptInterface <methods>;
}
