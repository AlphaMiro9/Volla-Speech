# JNI entry points are looked up by name from the Rust core (Java_app_vollaspeech_engine_NativeEngine_*).
-keepclasseswithmembernames,includedescriptorclasses class app.vollaspeech.engine.NativeEngine {
    native <methods>;
}
