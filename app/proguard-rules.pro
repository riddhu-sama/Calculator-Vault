# Keep SQLCipher for Android classes, JNI hooks, and SupportOpenHelperFactory constructors
-keep class net.zetetic.database.sqlcipher.** { *; }
-keep interface net.zetetic.database.sqlcipher.** { *; }

-keep public class net.zetetic.database.sqlcipher.SupportOpenHelperFactory {
    public <init>(...);
}
-keep public class net.zetetic.database.sqlcipher.SupportHelper {
    public <init>(...);
}

# Preserve native method bindings
-keepclasseswithmembernames class * {
    native <methods>;
}

-keepclassmembers class * extends android.database.sqlite.SQLiteOpenHelper {
    <init>(...);
}

# Room entities / generated code safety
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep Biometric callbacks intact
-keepclassmembers class * extends androidx.biometric.BiometricPrompt$AuthenticationCallback {
    public *;
}

# Strip debug/verbose/info logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
