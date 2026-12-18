# Keep the extractor's runtime-loaded JS environment and serialization models intact.
-keep class org.schabi.newpipe.** { *; }
-keep class org.mozilla.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class org.json.** { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
