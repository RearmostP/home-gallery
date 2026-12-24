# Compose + org.json בלבד, בלי reflection שדורש keep rules.

# gomobile bindings של tsnet נקראים מ-Kotlin וקוראים חזרה לממשקי Kotlin;
# לשמור שלמים תחת R8 (consumer-rules של הספרייה, מועתק לכאן כי אין מודול).
-keep class tsnetandroid.** { *; }
-keep class go.** { *; }
-keep interface dev.tsnetandroid.** { *; }
