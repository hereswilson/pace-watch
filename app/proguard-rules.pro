# Health Services 1.1.0 protobuf-lite schemas access generated fields by name.
# Preserve those fields for Binder parcel decoding without retaining whole libraries.
# https://github.com/protocolbuffers/protobuf/blob/main/java/lite.md
-keepclassmembers class androidx.health.services.client.proto.** extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
