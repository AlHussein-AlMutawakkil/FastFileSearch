# Proguard rules for FastFileSearch (:app)

# Apache POI, XMLBeans, and OpenXMLFormats for Excel and Word parsing & export
-keep class org.apache.poi.** { *; }
-dontwarn org.apache.poi.**

-keep class org.apache.xmlbeans.** { *; }
-dontwarn org.apache.xmlbeans.**

-keep class org.openxmlformats.** { *; }
-dontwarn org.openxmlformats.**

-keep class org.apache.commons.** { *; }
-dontwarn org.apache.commons.**

-keep class javax.xml.** { *; }
-dontwarn javax.xml.**

-keep class org.w3c.dom.** { *; }
-dontwarn org.w3c.dom.**

# Licensing Models, Verifier, and Storage
-keep class com.example.fastfilesearch.licensing.** { *; }
-dontwarn com.example.fastfilesearch.licensing.**

# SQLite, SQLCipher, and Room / FTS
-keep class androidx.sqlite.** { *; }
-dontwarn androidx.sqlite.**
-keep,includedescriptorclasses class net.zetetic.database.** { *; }
-keep,includedescriptorclasses interface net.zetetic.database.** { *; }
-keepclasseswithmembernames class net.zetetic.database.** {
    native <methods>;
}
-dontwarn net.zetetic.database.**
-keep class com.example.fastfilesearch.database.** { *; }
-keep class com.example.fastfilesearch.security.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.migration.AutoMigrationSpec { *; }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.work.impl.model.** { *; }
-dontwarn androidx.room.paging.**

# WorkManager Workers & Sync
-keep class com.example.fastfilesearch.sync.** { *; }
-keepclassmembers public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# AndroidViewModel constructors (invoked reflectively by ViewModelProvider)
-keep class com.example.fastfilesearch.SearchViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}

# Enums resolved by name via valueOf()
-keep class com.example.fastfilesearch.security.AppLockMode { *; }
-keep class com.example.fastfilesearch.security.AutoLockTimeout { *; }
-keep class com.example.fastfilesearch.model.SearchMethod { *; }

# PDFBox Android
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**

# JXL (Legacy Excel .xls)
-keep class jxl.** { *; }
-dontwarn jxl.**

# Jackcess (Microsoft Access .mdb / .accdb)
-keep class com.healthmarketscience.jackcess.** { *; }
-dontwarn com.healthmarketscience.jackcess.**
-keep class org.apache.commons.logging.** { *; }
-dontwarn org.apache.commons.logging.**
-keep class org.apache.commons.lang3.** { *; }
-dontwarn org.apache.commons.lang3.**

# Device Info & Hardware Fingerprint (MediaDrm)
-keep class com.example.fastfilesearch.util.ClientDeviceIdProvider { *; }
-keep class com.example.fastfilesearch.util.DeviceInfoHelper { *; }
-dontwarn android.media.MediaDrm
-dontwarn android.media.MediaDrm$*

# Optional JavaSE / OSGi / BND / AWT classes referenced by Apache POI, Log4j, and CurvesAPI
-dontwarn aQute.bnd.annotation.spi.ServiceConsumer
-dontwarn aQute.bnd.annotation.spi.ServiceProvider
-dontwarn java.awt.Shape
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn org.osgi.framework.Bundle
-dontwarn org.osgi.framework.BundleContext
-dontwarn org.osgi.framework.FrameworkUtil
-dontwarn org.osgi.framework.ServiceReference

# Google AI Edge LiteRT-LM & LiteRT JNI callbacks / reflection
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn com.google.ai.edge.litert.**

# Local AI Models, Enums, and Engine
-keep class com.example.fastfilesearch.ai.** { *; }

# C++ llama.cpp JNI Bridge and Callbacks
-keep class com.example.fastfilesearch.ai.LlamaCppNativeBridge { *; }
-keep class com.example.fastfilesearch.ai.LlamaStreamCallback { *; }
-keepclassmembers class com.example.fastfilesearch.ai.LlamaCppNativeBridge {
    native <methods>;
}
-keepclassmembers class * implements com.example.fastfilesearch.ai.LlamaStreamCallback {
    public void onTokenBytes(byte[]);
    public void onComplete();
    public void onError(java.lang.String);
}

# ZXing QR & CameraX (Release compatibility)
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
