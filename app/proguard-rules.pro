# Apache Commons Compress looks up optional codecs reflectively; the ones we do
# not ship (Brotli, Zstandard, ASM for Pack200) are simply absent at runtime.
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn org.slf4j.**
-keep class org.tukaani.xz.** { *; }

# Network drives. JSch picks its ciphers, key exchanges and signatures by class name at runtime,
# smbj and its event bus (mbassador) look up handlers reflectively, and commons-net loads its
# directory listing parsers by name. Shrinking any of these breaks connections only at runtime.
# (Bouncy Castle needs no rule: smbj calls the few classes it uses directly.)
-keep class com.jcraft.jsch.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.apache.commons.net.ftp.parser.** { *; }
# Optional parts of those libraries that need desktop Java and are never used on a phone:
# Windows Pageant (JNA), Kerberos sign-in (GSS-API), Unix sockets, log4j, LDAP certificate
# revocation lists and expression filters on the event bus.
-dontwarn com.sun.jna.**
-dontwarn org.ietf.jgss.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.apache.logging.log4j.**
-dontwarn javax.naming.**
-dontwarn javax.el.**
