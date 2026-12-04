# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class com.oneinbox.app.**$$serializer { *; }
-keepclassmembers class com.oneinbox.app.** { *** Companion; }
-keepclasseswithmembers class com.oneinbox.app.** { kotlinx.serialization.KSerializer serializer(...); }
# JavaMail (email accounts)
-keep class javax.mail.** { *; }
-keep class com.sun.mail.** { *; }
-keep class javax.activation.** { *; }
-dontwarn java.awt.**
-dontwarn javax.security.**
# AppAuth
-keep class net.openid.appauth.** { *; }
