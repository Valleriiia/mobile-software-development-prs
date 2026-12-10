# Правила R8 для release-збірки. Усе, що не перелічено тут, R8 стискає й перейменовує вільно.

# Рядки у стеках аварій лишаються, ім'я файлу ховається; разом із mapping.txt
# стек відновлюється назад у читабельний вигляд (див. docs/RELEASE.md).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Gson читає й пише поля моделей через рефлексію за іменами з @SerializedName.
# Якщо R8 перейменує поле чи прибере клас, JSON від сервера перестане розбиратися,
# і ця помилка проявиться лише в release.
-keepattributes Signature,*Annotation*
-keep class * { @com.google.gson.annotations.SerializedName <fields>; }
-keep class app.energymonitor.data.remote.dto.** { *; }

# MPAndroidChart звертається до своїх класів за іменами й не постачає власних правил.
-keep class com.github.mikephil.charting.** { *; }
-dontwarn com.github.mikephil.charting.**
