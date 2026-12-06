# Тестування

Набір складається з трьох рівнів. Кожен перевіряє те, чого не бачать інші.

| Рівень | Де лежить | Що перевіряє | Де виконується |
|---|---|---|---|
| Unit | `app/src/test` | чисті правила (домен), ViewModel із підробками, сховища на файлах | JVM, без емулятора |
| Інтеграційні | `app/src/test/.../LayerIntegrationTest.kt` | ViewModel + справжні файлові сховища + побудова звіту | JVM |
| UI та база | `app/src/androidTest` | екрани Compose, Room у пам'яті | емулятор або пристрій |

## Запуск

```
gradle verifyAll                    # unit-тести + покриття JaCoCo + lint
gradle testDebugUnitTest            # лише unit-тести
gradle createDebugUnitTestCoverageReport
gradle connectedDebugAndroidTest    # UI-тести (потрібен емулятор чи пристрій)
```

У репозиторії немає `gradlew`, тому команди запускаються через встановлений Gradle
(версія з `gradle/wrapper/gradle-wrapper.properties`) або з Android Studio
(вкладка Gradle → app → Tasks → verification).

## Звіти

| Що | Де |
|---|---|
| HTML-звіт unit-тестів | `app/build/reports/tests/testDebugUnitTest/index.html` |
| JUnit XML | `app/build/test-results/testDebugUnitTest/` |
| Покриття коду (HTML) | `app/build/reports/coverage/test/debug/index.html` |
| Покриття коду (XML) | `app/build/reports/coverage/test/debug/report.xml` |
| UI-тести | `app/build/reports/androidTests/connected/debug/index.html` |

Зведення в одну таблицю (кількість тестів, провали, покриття за пакетами):

```
python scripts/summarize_tests.py .
python scripts/summarize_tests.py . --min-coverage 60   # код завершення 1, якщо покриття нижче
```

## Автоматизація

`.github/workflows/tests.yml` запускає `gradle verifyAll` на кожен push і pull request,
додає зведення у вкладку запуску й зберігає HTML-звіти як артефакти. UI-тести на
емуляторі (API 34) запускаються на pull request і вручну (Actions → Tests → Run workflow).

## Як влаштовані тести з корутинами

ViewModel працюють у `viewModelScope`, який вимагає `Dispatchers.Main`. У JVM-тестах
`MainDispatcherRule` (див. `TestSupport.kt`) підміняє його на `UnconfinedTestDispatcher`:
корутини виконуються одразу, тож стан можна перевіряти відразу після виклику методу.
Потік `state` оголошений через `stateIn(WhileSubscribed)`, тому тест підписується на нього
у `backgroundScope`. Диспетчер для обчислень (`computation`) передається в
конструктор ViewModel, щоб тест не залежав від реальних потоків.
