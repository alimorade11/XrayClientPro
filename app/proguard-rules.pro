# Keep Xray core (gomobile) classes and JNI entry points
-keep class libv2ray.** { *; }
-keep class go.** { *; }
-keepclassmembers class * { native <methods>; }
# Room / DataStore generated code
-keep class com.myname.xrayclient.data.** { *; }
-dontwarn libv2ray.**
-dontwarn go.**
