<p align="center">
  <img src="docs/icon.png?v=2" width="128" height="128" alt="YamSync Omni Logo" style="border-radius: 28px;">
</p>

<h1 align="center">YamSync Omni</h1>

<p align="center">
  <b>Автономный кроссплатформенный аудиоплеер, менеджер локальной медиатеки и загрузчик для Яндекс Музыки (Offline-First)</b><br>
  Создан на базе <b>Kotlin Multiplatform (KMP)</b> и <b>Compose Multiplatform</b> для Desktop (Linux, Windows), Android (+ Android Auto).
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.4.10-7F52FF.svg?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Compose-Multiplatform-4285F4.svg?logo=jetpackcompose&logoColor=white" alt="Compose Multiplatform">
  <img src="https://img.shields.io/badge/Platforms-Desktop_%7C_Android_%7C_Auto-2ea44f" alt="Platforms">
  <img src="https://img.shields.io/badge/Storage-Offline--First_%7C_Local_Playlists-blue" alt="Offline-First">
  <img src="https://img.shields.io/badge/Sync-YamSync_P2P_%7C_Local_Wi--Fi-success" alt="P2P Sync">
  <img src="https://img.shields.io/badge/Audio-10--Band_EQ_%7C_ViPER_DSP-orange" alt="Audio Features">
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg" alt="License: GPL v3">
  </a>
</p>

> [!NOTE]
> **О происхождении и развитии форка:**
> **YamSync Omni** является самостоятельным ответвлением (форком) оригинального проекта **[YamSync](https://github.com/audiz/YamSync)** (автор — [@audiz](https://github.com/audiz)). Последняя синхронизация с кодовой базой upstream-репозитория была выполнена на уровне версии **1.0.12**. Вследствие масштабных архитектурных доработок (миграция Android-плеера на Media3 ExoPlayer, интеграция с Android Auto, дизайн-система Liquid Glass, DSP-процессор ViPER, синхронизированные тексты песен и др.) дальнейшее развитие проектов продолжается независимо.
>
> Выражаю искреннюю благодарность автору оригинального **[YamSync](https://github.com/audiz/YamSync)** за проделанную работу, продуманную архитектуру Offline-First и прочную основу, сделавшую создание этого форка возможным.

---

## 📸 Скриншоты

<details>
<summary><strong>📱 Мобильный интерфейс (Liquid Glass)</strong></summary>

<p align="center">
  <table align="center">
    <tr align="center" valign="top">
      <td align="center" width="25%">
        <img src="docs/screenshots/main_screen.jpg" width="195" alt="Главная и Моя Волна (Bento)"><br>
        <sub><b>🌊 Главная</b></sub>
      </td>
      <td align="center" width="25%">
        <img src="docs/screenshots/player.jpg" width="195" alt="Плеер Liquid Glass"><br>
        <sub><b>🎵 Плеер</b></sub>
      </td>
      <td align="center" width="25%">
        <img src="docs/screenshots/lyrics.jpg" width="195" alt="Синхронизированный текст"><br>
        <sub><b>🎤 Тексты песен</b></sub>
      </td>
      <td align="center" width="25%">
        <img src="docs/screenshots/album_screen.jpg" width="195" alt="Экран альбома и треклист"><br>
        <sub><b>💿 Альбом и треклист</b></sub>
      </td>
    </tr>
    <tr align="center" valign="top">
      <td align="center" width="25%">
        <img src="docs/screenshots/search_results.jpg" width="195" alt="Результаты поиска"><br>
        <sub><b>🔍 Результаты поиска</b></sub>
      </td>
      <td align="center" width="25%">
        <img src="docs/screenshots/tracks_list.jpg" width="195" alt="Плейлисты, пакетная загрузка и ИИ-метки"><br>
        <sub><b>📜 Мне нравится и ИИ-метки</b></sub>
      </td>
      <td align="center" width="25%">
        <img src="docs/screenshots/settings.jpg" width="195" alt="Настройки и темы"><br>
        <sub><b>⚙️ Настройки</b></sub>
      </td>
      <td align="center" width="25%">
        <img src="docs/screenshots/Deja_vu.jpg" width="195" alt="Стиль оформления Deja Vu"><br>
        <sub><b>📼 Стиль оформления Deja Vu</b></sub>
      </td>
    </tr>
  </table>
</p>

</details>

<details>
<summary><strong>🚗 Android Auto</strong></summary>

<p align="center">
  <table align="center">
    <tr align="center" valign="top">
      <td align="center" width="50%">
        <img src="docs/screenshots/android_auto_player.png" width="420" alt="Android Auto — Плеер"><br>
        <sub><b>🚗 Android Auto — Экран воспроизведения</b></sub>
      </td>
      <td align="center" width="50%">
        <img src="docs/screenshots/android_auto_browse.png" width="420" alt="Android Auto — Каталог и Моя Волна"><br>
        <sub><b>🧭 Android Auto — Каталог и Моя Волна</b></sub>
      </td>
    </tr>
  </table>
</p>

</details>

<details>
<summary><strong>🖥️ Desktop</strong></summary>

<p align="center">
  <img src="docs/screenshots/desktop.png?v=1.1.2" width="680" alt="YamSync Omni Desktop"><br>
  <sub><b>🖥️ Десктоп-приложение (Windows / Linux)</b></sub>
</p>

</details>

---

### 📜 Что нового в YamSync Omni

- **«Жидкие краски» (v1.1.17).** Краски плавнее перетекают друг в друга, на складках видны тонкие прожилки и золотистая пыль. В полноэкранном плеере цвет верхних значков и цвет подписей трека подстраиваются под обложку независимо друг от друга.
- **Плеер и Android Auto (v1.1.17).** Ускорено переключение треков в «Моей волне». Исправлена ошибка, из-за которой после переключения в плеере и Android Auto могли оставаться данные предыдущего трека.
- **Таймер сна (v1.1.16).** Переработан диалог установки таймера сна. Теперь он запоминает последнюю выбранную длительность. Добавлена возможность быстро добавить к таймеру 5 или 15 минут.
- **Качество загрузки и обновление плейлистов (v1.1.15).** Выбирайте качество перед пакетным скачиванием и обновляйте открытый плейлист жестом вниз с виброоткликом. Android умеет запрашивать подтверждение для удаления загрузок, оставшихся после переустановки.
- **Плеер и настройки (v1.1.15).** Плеер запоминает позицию воспроизведения. Переработаны настройки, аудиоэффекты и фон Liquid Ink. На Desktop поддерживается воспроизведение FLAC в родном формате и в контейнере MP4 без FFmpeg.
- **Обновление из приложения (v1.1.14).** Когда появится новая версия, нажмите «Обновить» в баннере или настройках. Omni скачает установщик и предложит установить его на Android, Windows и Debian-совместимых Linux.
- **Настраиваемая Главная и темы «Моей волны» (v1.1.13).** Растягивайте, перемещайте плитки и скрывайте разделы на главной. Добавлены темы волны по настроению и занятию, языковой фильтр и быстрый сброс. Оптимизирован холодный старт Главной в Liquid Glass.
- **Подстройка синхронизации текста (v1.1.12).** Удерживайте строку, чтобы открыть ползунок и сдвинуть подсветку раньше или позже. На Android поправка сохраняется отдельно для каждого аудиовыхода.
- **🎤 Синхронизированные тексты песен (v1.1.11).** Добавлен AMLL как резервный источник текстов с построчными таймингами. Пословная разметка LRCLIB включает автоматическую подсветку слов с плавным переходом за 65 мс. Порядок выбора текста — пословные тайминги, сетевые построчные тайминги, локальный LRC, обычный текст.
- **❄️ Исправления свайпа возврата, снег на фоне плеера (v1.1.10).** Улучшено поведение свайпа назад. В полноэкранном плеере снежинки падают в шести слоях. При переключении трека их подхватывает ветер. Эффект включается в **Настройки → Внешний вид → Снег на фоне**.
- **🚀 Оптимизация, пакетная загрузка (v1.1.9).** Добавлен Baseline Profile, оптимизация плейлистов, Liquid Glass и кеш обложек, добавлен интерфейс пакетных загрузок, улучшения стиля Deja Vu.
- **📁 Локальные подмены (ЛОК) и интеграция FkCensorData (v1.1.8):** умный пропуск скачивания локальных треков в плейлистах, нормализация и нечёткое сопоставление (Fuzzy matching), чтение тегов FLAC/M4A, подмена треков/текстов/обложек через объединенную базу FkCensorData, индикаторы `ЛОК` / `FCK` / `ЯНД`, модальный диалог переопределения `TrackSourceDialog`, фоновый прогрев бейджей и O(1) скроллинг.
- **🌊 Фильтрация ИИ и пропуск тишины (v1.1.8):** автоматический пропуск ИИ-треков в Моей волне (`SKIP_AI_TRACKS_IN_WAVE`) на базе Slopless, фильтр тишины в начале композиций (`LeadingSilenceFilter`) и автопропуск тихих концовок (`SKIP_TRACK_SILENCE`).
- **⚙️ Группировка настроек и адаптивный UI (v1.1.7):** фреймворк микроанимаций (`FluidUiMotion`), связано-составные формы (`ConnectedShapes`), реструктурированный хаб настроек с живым поиском (`SETTINGS_SEARCH_CATALOG`) и переносом строк без обрезки текста.
- **🔍 Группировка поиска, локализация жанров и очереди «Далее» (v1.1.6):** структурированная группировка поиска по разделам, русская локализация жанров (`GenreLocalization`), доработанное управление очередью воспроизведения.
- **🎛️ Стиль оформления «Deja Vu» (v1.1.4):** переключаемый ретро-интерфейс в духе классического Winamp 2.x.
- **⬇️ Пакетное скачивание**.
- **🚗 Поддержка Android Auto (`MediaLibraryService`):** разделы «Моя Волна», «Медиатека», «Скачанное», «Мне нравится», «Плейлисты», «История», «Очередь».
- **💎 Дизайн Liquid Glass & Predictive Back**
- **⏱️ Таймер сна (Sleep Timer)**
- **🤖 Маркировка ИИ-контента ([Slopless](https://slopless.art)):** автоматическое определение и отображение бейджей `ИИ` у треков и исполнителей (включая `[ИИ]` в Android Auto) с переключателем в настройках.
- **🎛️ [ViPER Bass](https://github.com/alienware377/RootlessViPER4Android/blob/viper-extras/vst/src/BassExciterDsp.h) & [Dynamic Bass](https://github.com/alienware377/RootlessViPER4Android/blob/viper-extras/vst/src/DynamicBassDsp.h):** психоакустическая обработка низких частот (Bass Exciter) и динамический бас на чистом Kotlin Multiplatform, лимитер и софт-клиппер.
- **🚀 Media3 ExoPlayer на Android:** полный переход с `MediaPlayer` на ExoPlayer с нативной поддержкой DSP через `YamAudioProcessor` и плавным кроссфейдом.

Полный список изменений и историю всех версий смотрите в документе **[CHANGELOG.md](CHANGELOG.md)**.

---

## 📥 Скачать (Готовые сборки)

Готовые установочные пакеты доступны на странице **[GitHub Releases](https://github.com/flashpoint563-del/YamSync-Omni/releases)**:

| Платформа | Формат | Описание | Ссылка на загрузку |
| :--- | :--- | :--- | :--- |
| 🤖 **Android** | `.apk` | Смартфоны, планшеты и Android Auto (Android 8.0+) | [Скачать APK](https://github.com/flashpoint563-del/YamSync-Omni/releases) |
| 🪟 **Windows** | `.msi` / `.exe` | Windows 10 / 11 (x64) | [Скачать для Windows](https://github.com/flashpoint563-del/YamSync-Omni/releases) |
| 🐧 **Linux** | `.deb` / `.rpm` | Ubuntu, Debian, Fedora, Arch и др. | [Скачать для Linux](https://github.com/flashpoint563-del/YamSync-Omni/releases) |
---

## 🔑 Авторизация (Подключение аккаунта)

Для загрузки треков в высоком качестве, доступа к персональной медиатеке и облачным плейлистам требуется авторизация с аккаунтом Яндекс Плюс.

### Способ 1: Быстрая авторизация через браузер (Рекомендуемый)
1. Откройте **Настройки** (иконка шестерёнки в приложении).
2. В разделе **«Авторизация в Яндекс Музыке (OAuth)»** нажмите кнопку **«🌐 1. Получить токен в браузере»**.
3. В открывшемся окне браузера войдите в свой аккаунт Яндекс и подтвердите доступ.
4. После перенаправления скопируйте всю ссылку из адресной строки браузера (содержит `#access_token=AQAAAA...`) или только сам токен.
5. Вставьте ссылку или токен в поле ввода приложения и нажмите **«💾 2. Сохранить токен»**.

### Способ 2: Прямая ссылка на получение OAuth-токена
```text
https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabb9da7144e6792942475a3b68078
```
После подтверждения скопируйте `access_token` из адресной строки и сохраните в настройках YamSync Omni.

---

## 🛠 Стек технологий

- **Язык:** [Kotlin 2.x](https://kotlinlang.org/)
- **UI:** [Compose Multiplatform](https://www.jetbrains.com/lp/compose-multiplatform/) (Material 3, Haze Liquid Glass, AGSL Shaders)
- **Сетевой слой:** Ktor Client, OkHttp, Kotlinx Serialization, Ynison WebSocket, [Slopless API](https://slopless.art)
- **P2P синхронизация:** встроенный легковесный HTTP/REST движок, Diff Engine, генератор QR-кодов (ZXing)
- **Аудио-движки:**
- **Desktop (JVM):** JavaFX Media + программный fallback (JLayer / JFlac) + IIR DSP фильтры
- **Android:** AndroidX Media3 ExoPlayer & `MediaLibraryService`, Storage Access Framework (SAF)
- **Системные сервисы:** Android Auto, Linux MPRIS2 (D-Bus), Windows SystemMediaTransportControls

---

## 📦 Сборка и запуск

Для сборки проекта требуются **JDK 17+** и установленные средства платформы (Android SDK для Android).

### 🖥 Desktop (Windows / Linux)

> [!TIP]
> **Требование для качественного звука на ПК (FFmpeg):**  
> Для полноценной работы аудиодвижка на Desktop (программный бесшовный кроссфейд треков, воспроизведение форматов FLAC / AAC / M4A) рекомендуется наличие **FFmpeg** в системе:
> - **Linux (Ubuntu / Debian / Mint):** `sudo apt install ffmpeg`
> - **Linux (Arch / Manjaro):** `sudo pacman -S ffmpeg`
> - **Linux (Fedora):** `sudo dnf install ffmpeg`
> - **Windows:** `winget install Gyan.FFmpeg` *(или `choco install ffmpeg`)*

**Запуск в режиме разработки:**
```bash
./gradlew :desktopApp:run
```

**Сборка нативного установщика / дистрибутива под текущую ОС:**
```bash
./gradlew :desktopApp:packageDistributionForCurrentOS
```
> Готовые пакеты (`.deb` / `.rpm` для Linux, `.msi` / `.exe` для Windows) будут сформированы в:  
> `desktopApp/build/compose/binaries/main/`

---

### 🤖 Android

**Сборка Debug APK:**
```bash
./gradlew :androidApp:assembleDebug
```
> Готовый APK файл:  
> `androidApp/build/outputs/apk/debug/androidApp-debug.apk`

**Установка на подключенное Android-устройство:**
```bash
./gradlew :androidApp:installDebug
```

---

## 🤝 Атрибуция и благодарности (Credits & Acknowledgments)

При создании и развитии **YamSync Omni** использовались исходный код, публичные API, математические модели и архитектурные решения следующих проектов:

- **[YamSync](https://github.com/audiz/YamSync)** (*[@audiz](https://github.com/audiz)*) — оригинальный проект, ставший фундаментом для данного форка. Искренняя благодарность автору за проделанную работу, продуманную Offline-First архитектуру, локальный P2P-движок и кроссплатформенную основу приложения (синхронизация кодовой базы выполнена до версии **1.0.12**).
- **[Slopless](https://slopless.art)** — публичный сервис и API для выявления ИИ-сгенерированных треков и исполнителей, используемый в форке для автоматической маркировки AI-контента.
- **[ViPER4Android](https://forum.xda-developers.com/c/viper4android.2456/)** (*Euphony / ViPER's Audio*) — легендарный проект звукового процессора для Android, оригинальные алгоритмы психоакустической обработки низких частот (**ViPER Bass Exciter**) и динамического баса (**ViPER Dynamic System**).
- **[RootlessViPER4Android](https://github.com/alienware377/RootlessViPER4Android/tree/viper-extras)** (*[@alienware377](https://github.com/alienware377)*) — C++ VST-реализация фильтров психоакустического баса [`BassExciterDsp.h`](https://github.com/alienware377/RootlessViPER4Android/blob/viper-extras/vst/src/BassExciterDsp.h) и динамического баса [`DynamicBassDsp.h`](https://github.com/alienware377/RootlessViPER4Android/blob/viper-extras/vst/src/DynamicBassDsp.h), послужившая основой для переноса DSP-алгоритмов на чистый Kotlin Multiplatform.
- **[RootlessJamesDSP](https://github.com/jamesmcm/RootlessJamesDSP)** (*[@jamesmcm](https://github.com/jamesmcm)*) — архитектурные концепции и опыт интеграции сложных DSP-эффекторов в пользовательское пространство Android без использования Root-прав.

---

## 📄 Лицензия

Проект распространяется под свободной лицензией **GNU General Public License v3.0 (GPL-3.0)**. Полный текст лицензии доступен в файле [LICENSE](LICENSE).

---

## ⚖️ Дисклеймер

Проект создан исключительно в ознакомительных и образовательных целях. Все права на товарные знаки и медиаконтент принадлежат их правообладателям и ООО «Яндекс».
