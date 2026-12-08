# Keep Android components referenced from the manifest.
-keep class com.aol.calculator.MainActivity { *; }
-keep class com.aol.calculator.SettingsActivity { *; }
-keep class com.aol.calculator.OverlayService { *; }
-keep class com.aol.calculator.GlyphAccessibilityService { *; }

-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**

# BouncyCastle nur fuer den selbstsignierten Repack-Schluessel. Die ASN.1-Tabellen
# werden nachgeladen, also komplett behalten; die javax-/management-Klassen fehlen auf
# Android absichtlich und sind fuer unsere Nutzung irrelevant.
-keep class org.bouncycastle.asn1.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn org.slf4j.**
