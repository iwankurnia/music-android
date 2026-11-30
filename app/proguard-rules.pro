# Music's R8 rules. Libraries that ship consumer rules (Compose, Media3, Coil, DataStore, OkHttp,
# kotlinx-serialization) cover themselves; these cover what Music relies on.

-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepclassmembers @kotlinx.serialization.Serializable class com.iwankurnia.music.** {
    *** Companion;
    static <fields>;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.iwankurnia.music.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.iwankurnia.music.**$$serializer { *; }
-keepclassmembers enum com.iwankurnia.music.** { *; }

# BouncyCastle: JCA providers look algorithms up by class name at runtime (SFTP).
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# sshj and smbj build their ciphers, key exchanges, signatures and SMB messages by name/factory.
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-dontwarn net.engio.mbassy.**
-dontwarn net.schmizz.**
-dontwarn com.hierynomus.**
-dontwarn org.slf4j.**
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.security.**
-dontwarn com.jcraft.jzlib.**
-dontwarn net.i2p.crypto.eddsa.**
-keep class net.i2p.crypto.eddsa.** { *; }

# jaudiotagger picks tag and frame classes by name; it also references desktop-only classes.
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.swing.**

# NanoHTTPD (serves songs to network speakers) is small and partly reflective; keep it whole.
-keep class org.nanohttpd.** { *; }
-keep class fi.iki.elonen.** { *; }
-dontwarn fi.iki.elonen.**

# Crash reports stay readable without shipping a mapping file.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
