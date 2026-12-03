# JNI регистрирует методы по имени класса — не переименовывать
-keep class com.nativebeat.app.data.NativeBridge { *; }
-keepclasseswithmembernames class * { native <methods>; }
