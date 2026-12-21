# AGENTS.md — контекст проекта для агентов

Файл для того, кто продолжит работу. Здесь всё, что нельзя вывести из кода:
как собрать, как поставить на телефон, где лежат доступы и на какие грабли
уже наступали.

---

## Что это

Android-приложение **SMS → MAX**: принимает входящие SMS на рабочем телефоне и
пересылает их в чат мессенджера MAX.

Ключевая особенность: **бота в MAX у физического лица создать нельзя** (только
ИП, ООО, самозанятые). Поэтому приложение не использует Bot API, а работает как
обычный пользователь: держит веб-версию MAX (`web.max.ru`) в WebView и вставляет
текст в поле ввода, эмулируя вставку из буфера.

Никаких серверов, прокси и сторонних сервисов. Всё на телефоне.

---

## Репозиторий и доступы

| Что | Значение |
|---|---|
| Репозиторий | `github.com/MayorovAL/sms-to-max` (публичный) |
| Ветка | `main` |
| Доступ на запись | deploy key `agent`, приватная часть: `%USERPROFILE%\.ssh\sms_to_max_deploy` |
| Публичная часть ключа | `ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHsfurBgkOGt9vrRjDtC1rThv2JLLelh1CqwRUTp4zP8 sms-to-max-deploy` |
| Ключ подписи APK | GitHub Actions secret `KEYSTORE_B64` (base64 от JKS) |
| Пароль/alias ключа | `smsmax2026` / `smtomax` (в `app/build.gradle.kts`) |
| Сборка | GitHub Actions, workflow `build-apk`, артефакт `SmsToMax-debug` |

**Важно про ключ подписи.** JKS лежит только в секрете. Если он утечёт —
посторонний сможет подписать APK, который Android примет как обновление
приложения. В репозиторий ключ не класть никогда.

Пароль к ключу в коде — сознательный компромисс: без самого JKS он бесполезен.

## Рабочая машина (на момент написания)

| Что | Где |
|---|---|
| adb | `C:\ADB\adb.exe` (старый, 1.0.36 — работает) |
| git | `...\default-workspace\.tmp\git\cmd\git.exe` (MinGit, в PATH нет) |
| Телефон | Xiaomi M2006C3MNG (Redmi 9C), Android 10 / API 29, armeabi-v7a |
| SSH для git | `GIT_SSH_COMMAND="...git\usr\bin\ssh.exe -i %USERPROFILE%\.ssh\sms_to_max_deploy -o StrictHostKeyChecking=no -o BatchMode=yes"` |

Клонировать так:

```powershell
$env:GIT_SSH_COMMAND = "`"...\git\usr\bin\ssh.exe`" -i `"$env:USERPROFILE\.ssh\sms_to_max_deploy`" -o StrictHostKeyChecking=no -o BatchMode=yes"
& "...\git\cmd\git.exe" clone git@github.com:MayorovAL/sms-to-max.git repo
```

---

## Сборка и установка

Пуш в `main` запускает сборку (~1.5 минуты). Узнать результат и id артефакта:

```
GET https://api.github.com/repos/MayorovAL/sms-to-max/actions/runs?per_page=1
GET https://api.github.com/repos/MayorovAL/sms-to-max/actions/runs/{id}/artifacts
```

**Скачивание артефакта требует авторизации** (даже для публичного репозитория
API отдаёт 401). Рабочий способ — открыть в браузере с активной сессией:
`https://github.com/MayorovAL/sms-to-max/actions/runs/{run_id}/artifacts/{artifact_id}`
Файл падает в `default-workspace\mcp-playwright\output\SmsToMax-debug.zip`.

Установка на телефон:

```powershell
& C:\ADB\adb.exe push app-debug.apk /sdcard/Download/SmsToMax.apk
```

Дальше **пользователь тапает APK в «Проводнике»**. `adb install` на MIUI
невозможен: `INSTALL_FAILED_USER_RESTRICTED` (нужен Mi-аккаунт + SIM для
тумблера «Установка через USB»). Play Protect тоже ругается — это нормально
для самоподписанного APK с доступом к SMS.

---

## Архитектура

Один файл `app/src/main/java/ru/smsmax/Main.kt` (AndroidX не подключён
намеренно — меньше зависимостей и сюрпризов при сборке).

| Компонент | Роль |
|---|---|
| `Prefs` | настройки: чат, фильтры, вид сообщения, вкл/выкл |
| `Rule` / `Rules` | маршрутизация: список правил, первое совпадение выигрывает |
| `Journal` | журнал событий (ПРИНЯТО / ПРОПУЩЕНО / ОТПРАВЛЕНО / ОШИБКА) |
| `PendingSms` / `Queue` | очередь в SharedPreferences, переживает перезагрузку |
| `SmsReceiver` | `SMS_RECEIVED` → фильтр → очередь → будит окно |
| `ForwardService` | foreground-сервис, постоянное уведомление, держит процесс |
| `BootReceiver` | автозапуск после перезагрузки |
| `MainActivity` | киоск: WebView с MAX + панель управления + мост в JS |

Поток отправки:

```
SMS → фильтр/правила → Queue → drain()
     → wakeUp() (будим экран) → открыть чат по ID
     → evaluateJavascript(SEND_JS) → Bridge.onResult → Journal → следующее
```

Страховки: сторож на 45 секунд (сбрасывает зависшую отправку), тик каждые
20 секунд (добирает очередь), будильник экрана на время отправки.

---

## Специфика MAX (проверено на живом сайте)

ID чата есть в адресе: `web.max.ru/<id>`. «Избранное» = `web.max.ru/0` —
используется для безопасных тестов.

| Элемент | Селектор |
|---|---|
| Поле ввода | `[data-lexical-editor="true"]` (редактор **Lexical**) |
| Кнопка отправки | `[aria-label="Отправить сообщение"]`, появляется только при непустом поле |
| Заголовок чата | `h2` = «Окно чата с …» |

**Ключевой нюанс:** Lexical игнорирует прямое присваивание текста. Работает
только эмуляция вставки — `ClipboardEvent('paste')` с `DataTransfer`.
`execCommand('insertText')` ненадёжен.

---

## Грабли, на которые уже наступали

1. **MIUI замораживает приложение при погашенном экране.** Foreground-сервис не
   спасает: WebView перестаёт исполнять JS, `evaluateJavascript` уходит в
   никуда. Лечится `WakeLock` с `ACQUIRE_CAUSES_WAKEUP` на время отправки.
   Симптом без этого: первое SMS уходит, остальные висят до разблокировки.
2. **Веб-редактор GitHub не принимает `Main.kt`** (34 КБ): заливка падает по
   таймауту. Править только через git.
3. **Не добавляйте проверок «текст вставился?» с повтором.** Уже пробовали:
   `innerText` в Lexical отдаёт не то, проверка не проходит, вставка
   зацикливается, сообщение не отправляется. Достаточно очистить поле →
   вставить → нажать кнопку.
4. **`adb shell input tap` заблокирован** на MIUI (`INJECT_EVENTS`), `pm grant`
   тоже. Разрешения выдаются только руками на телефоне.
5. **Debug-подпись.** Раньше каждая сборка подписывалась новым ключом, и
   обновление поверх было невозможно. Теперь ключ постоянный (секрет).

---

## Что не сделано

- Дизайн: выдвижная панель слева, тёмная тема, цветной индикатор состояния.
- Автообновление через GitHub Releases (репозиторий публичный, токен не нужен).
- Экран «здоровья»: расширенная статистика, алерт при долгом простое.
