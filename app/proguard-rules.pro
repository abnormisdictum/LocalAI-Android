# Google Play services is left out on purpose (the browser never talks to Google's services);
# only the browser engine's passkey code refers to it, and that code is never reached.
-dontwarn com.google.android.gms.**
