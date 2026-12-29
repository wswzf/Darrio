# gomobile JNI symbol lookup uses generated class names.
-keep class go.** { *; }
-keep class libv2ray.** { *; }
-keep class app.darrio.guard.NativeSession$* implements libv2ray.CoreCallbackHandler { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
# SafeConstructor discovers scalar constructors and types through reflection.
-keep class org.yaml.snakeyaml.** { *; }
-dontwarn java.beans.**
-dontwarn java.awt.**
-dontwarn javax.xml.bind.**
-dontwarn org.joda.time.**
