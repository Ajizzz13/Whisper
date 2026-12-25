# Preserve JNI entry points and callback invoked from libwhisper_core.so.
-keep class app.whisper.messenger.bridge.WhisperNative { *; }
-keep interface app.whisper.messenger.bridge.WhisperCallback { *; }
-keepclassmembers class * implements app.whisper.messenger.bridge.WhisperCallback {
    public void onNativeEvent(java.lang.String);
}
