# Reglas ProGuard/R8 específicas de FlujoControl Pro 5.0 (Sección 3.7.3)
# Se eliminaron los -keep amplios sobre domain.** y la clase inexistente AndroidNativeBridge.

# Entidades de Room requeridas para reflexión/cursores de SQLite y SQLCipher
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}

# Reglas necesarias para SQLCipher JNI
-keep class net.sqlcipher.** { *; }
-keep class net.sqlcipher.database.** { *; }

# Tink / AndroidX Security annotations de compile-time
-dontwarn com.google.errorprone.annotations.**

# Apache POI / XMLBeans (exportación .xlsx en Preventas y deseos)
-keep class org.openxmlformats.schemas.spreadsheetml.** { *; }
-keep class schemaorg_apache_xmlbeans.** { *; }
-keepclassmembers class * extends org.apache.xmlbeans.XmlObject {
    *;
}
-dontwarn org.openxmlformats.schemas.**
-dontwarn org.apache.poi.**
-dontwarn org.apache.xmlbeans.**
-dontwarn org.w3c.dom.**
-dontwarn javax.xml.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**
-dontwarn org.apache.commons.codec.**
-dontwarn org.apache.commons.collections4.**


