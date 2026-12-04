# ProGuard rules for SafeSearch Desktop (:desktop)
# Protects encrypted SQLite JDBC driver (io.github.willena:sqlite-jdbc / SQLCipher),
# JNA Windows DPAPI bindings (Crypt32Util), and desktop database/licensing components.

-keep class org.sqlite.** { *; }
-keepclassmembers class org.sqlite.** {
    native <methods>;
}
-dontwarn org.sqlite.**

-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Library { *; }
-dontwarn com.sun.jna.**

-keep class com.example.fastfilesearch.desktop.database.** { *; }
-keep class com.example.fastfilesearch.desktop.licensing.** { *; }
-keep class com.example.fastfilesearch.desktop.storage.** { *; }
