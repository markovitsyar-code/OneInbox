# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class com.oneinbox.app.**$$serializer { *; }
-keepclassmembers class com.oneinbox.app.** { *** Companion; }
-keepclasseswithmembers class com.oneinbox.app.** { kotlinx.serialization.KSerializer serializer(...); }
# AppAuth
-keep class net.openid.appauth.** { *; }
