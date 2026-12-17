# Keep enum metadata and names used by the material registry/catalog.
-keepclassmembers,allowoptimization enum dev.thebox.core.** { *; }
-keep class dev.thebox.core.MaterialDefinition { *; }
-keep class dev.thebox.core.MaterialPhase { *; }

# Preserve source/line metadata for useful crash reports.
-keepattributes SourceFile,LineNumberTable,*Annotation*
-renamesourcefileattribute SourceFile
