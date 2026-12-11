# ONNX Runtime uses JNI callbacks into these classes.
-keep class ai.onnxruntime.** { *; }
# kotlinx.serialization keeps model classes via the plugin rules.
