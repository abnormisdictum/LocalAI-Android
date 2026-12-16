# Google Play services is left out on purpose (the browser never talks to Google's services);
# only the browser engine's passkey code refers to it, and that code is never reached.
-dontwarn com.google.android.gms.**

# The speech engine's native code reads its settings and returns results by Java class and field
# names, so those classes keep their names.
-keep class com.k2fsa.sherpa.onnx.** { *; }
