# Випуск застосунку: збірка, підпис, перевірка

Цей документ описує повний шлях від вихідного коду до підписаного APK/AAB, який можна
встановити на пристрій або завантажити в Google Play.

## 1. Що потрібно

| Інструмент | Версія |
|---|---|
| JDK | 21 (його ж використовує Android Studio) |
| Android SDK | платформа 37, build-tools (дають `apksigner`) |
| Gradle | 9.7.1 (див. `gradle/wrapper/gradle-wrapper.properties`) |
| Ключ Google Maps | `MAPS_API_KEY` у `local.properties`; без нього карта порожня, решта працює |

У репозиторії немає скриптів `gradlew`, тому нижче скрізь `gradle …`. В Android Studio те саме:
вкладка Gradle → `app` → `Tasks` → `build` / `verification`.

## 2. Ключ підпису (один раз)

Ключ створюється командою keytool з JDK. Шлях до файлу — поза репозиторієм:

```
keytool -genkeypair -v -keystore C:\keys\energymonitor-release.jks ^
        -alias energymonitor -keyalg RSA -keysize 2048 -validity 10000
```

(у bash замість `^` — `\`). Команда запитає пароль сховища, пароль ключа та дані власника.

> Файл `.jks` і паролі потрібно зберегти в надійному місці окремо від проєкту. Без цього ключа
> неможливо випустити оновлення вже опублікованого застосунку. Якщо вмикати Play App Signing,
> Google тримає ключ підпису сам, а цей ключ стає ключем завантаження, і його втрату можна
> компенсувати через підтримку.

Відбиток сертифіката (знадобиться для перевірки збірки нижче):

```
keytool -list -v -keystore C:\keys\energymonitor-release.jks -alias energymonitor
```

Рядок `SHA256:` у виводі — еталонний відбиток.

## 3. Підключення ключа до Gradle

1. Скопіюйте `keystore.properties.example` у `keystore.properties` (файл у `.gitignore`).
2. Заповніть `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

На CI замість файлу задаються змінні середовища `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Без жодного з джерел release збирається
**непідписаним** і Gradle виводить попередження.

Підпис налаштований у `app/build.gradle.kts` (`signingConfigs.release`); паролі в коді не
зберігаються.

## 4. Збірка

```
gradle assembleRelease      # app/build/outputs/apk/release/app-release.apk
gradle bundleRelease        # app/build/outputs/bundle/release/app-release.aab
```

Версія за замовчуванням 1.0 (1). Для наступного випуску збільшуйте `versionCode`, інакше
Google Play відхилить завантаження:

```
gradle bundleRelease -PappVersionCode=2 -PappVersionName=1.1
```

### Що робить release-збірка

- **R8** (`isMinifyEnabled`): видаляє невикористаний код, скорочує й перейменовує класи.
  Пакет менший, а декомпільований код важче читати.
- **Стиснення ресурсів** (`isShrinkResources`): прибирає невикористані ресурси.
- **Правила збереження** (`app/proguard-rules.pro`): Gson читає моделі за іменами полів, а
  MPAndroidChart звертається до класів за іменами; без правил R8 зламав би розбір JSON і
  графіки саме в release, а в debug все працювало б.
- **Резервне копіювання**: токен сесії й створені звіти виключені з автоматичного бекапу
  (`backup_rules.xml`, `data_extraction_rules.xml`).

Файл `app/build/outputs/mapping/release/mapping.txt` потрібно **зберігати для кожної
випущеної версії**: без нього стек аварії з release нечитабельний. Розшифрування:

```
retrace mapping.txt stacktrace.txt
```

(`retrace` лежить у Android SDK `cmdline-tools/latest/bin`). Google Play також приймає
mapping.txt разом із AAB і розшифровує аварії самостійно.

## 5. Перевірка артефактів

Автоматично:

```
python scripts/check_release.py . --expect-sha256 AB:CD:...:EF
```

Скрипт перевіряє підпис APK (`apksigner`) і AAB (`keytool`), порівнює відбиток підпису з
еталоном, друкує розміри та перевіряє наявність `mapping.txt`. Код завершення 1, якщо
щось не так, наприклад, якщо файл `app-release-unsigned.apk` або підпис чужим ключем.

Вручну:

```
apksigner verify --print-certs -v app\build\outputs\apk\release\app-release.apk
keytool -printcert -jarfile app\build\outputs\bundle\release\app-release.aab
```

## 6. Установка на пристрої

APK:

```
adb devices
adb install -r app\build\outputs\apk\release\app-release.apk
```

AAB (це те, що отримає Google Play) перевіряється через bundletool, який збирає з нього
набір APK саме під підключений пристрій:

```
java -jar bundletool.jar build-apks --bundle=app-release.aab --output=app.apks ^
     --ks=C:\keys\energymonitor-release.jks --ks-key-alias=energymonitor --connected-device
java -jar bundletool.jar install-apks --apks=app.apks
```

На пристрої відкрийте **Профіль → Про застосунок**: там видно версію, тип збірки (має бути
`release`) і початок відбитка підпису, який потрібно порівняти з еталоном із розділу 2.

## 7. Перевірка на пристроях

Мінімум два пристрої з різними версіями Android (застосунок підтримує від Android 7.0, API 24):
старий або повільний і сучасний. Порядок перевірки та таблиця результатів лежать у
`docs/RELEASE_CHECKLIST.md`.

Тест відбувається саме на **release-збірці**: типові помилки R8 (відсутній клас, порожні
поля після розбору JSON, краш при відкритті екрана з графіком) у debug не відтворюються.

## 8. Публікація в Google Play

Метадані для картки застосунку (назви, описи, категорія, відповіді на анкети) підготовлені в
`docs/PLAY_LISTING.md`. Порядок: Play Console → Створити застосунок → Внутрішнє тестування →
завантажити `app-release.aab` разом із `mapping.txt` → заповнити розділи «Контент
застосунку» → перевести на закрите/відкрите тестування й лише потім у виробництво.

## 9. Відомі обмеження випуску

- Застосунок працює з **вбудованим мок-сервером**: дані симулюються, а облікові записи
  `admin`/`operator` та їхні паролі зашиті в код. Для публікації як реального продукту
  потрібно підключити справжній API та прибрати тестові облікові записи; для навчальної
  демонстрації й тестового треку цього достатньо.
- Без `MAPS_API_KEY` у `local.properties` екран «Точки обліку» показує порожню карту.
