# JNI names are part of the contract with Rust and TDLib.
-keep class mx.nexa.Engine { *; }
-keep class org.drinkless.tdlib.** { *; }
-keepnames class * extends androidx.work.ListenableWorker
-keep class mx.nexa.IndexDb_Impl { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
