# The Kotlin declaration of the terminal JNI surface; native code resolves these names.
-keepclasseswithmembers,includedescriptorclasses class com.cleanssh.app.ssh.v2.VtNative {
    native <methods>;
}

# sshj builds its transport, key-exchange, cipher, MAC and signature factories by class name.
-keep class net.schmizz.** { *; }
-dontwarn net.schmizz.**

# Android's bundled BC provider lacks X25519; the app installs this provider explicitly.
# BC's JCA services and provider factory are looked up by name rather than through direct calls.
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-dontwarn org.bouncycastle.**

# Optional dependencies referenced by sshj/BC that Android does not ship.
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn org.slf4j.**
-dontwarn com.jcraft.**
-dontwarn sun.security.x509.X509Key

# BC and sshj expose generic signature/annotation information through reflection.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*