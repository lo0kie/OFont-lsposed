-keep class com.lookie.ofont.OFontModule { *; }

-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
