<p align="center">
  <img src="docs/icon.png" width="88" alt="YamSync Omni">
</p>

<h1 align="center">YamSync Omni</h1>

<p align="center">
  Ваша коллекция и Яндекс Музыка в одном плеере.<br>
  <sub>Android · Android Auto · Windows · Linux</sub>
</p>

<p align="center">
  <a href="https://github.com/flashpoint563-del/YamSync-Omni/releases"><b>Скачать</b></a>
  &nbsp; · &nbsp; <a href="CHANGELOG.md">Что нового в 1.1.19</a>
</p>

<p align="center">
  <img src="docs/screenshots/main_screen.jpg" width="29%" alt="Главная и Моя волна">
  <img src="docs/screenshots/player.jpg" width="29%" alt="Плеер Liquid Glass">
  <img src="docs/screenshots/lyrics.jpg" width="29%" alt="Синхронный текст песни">
</p>

## 🎧 Слушайте как привыкли

Соберите главную из любимых плейлистов, выберите тему «Моей волны» или откройте папку с музыкой. Треки можно сохранить для дороги и синхронизировать с компьютером по Wi-Fi.

В плеере есть синхронные тексты, эквалайзер, эффекты ViPER и таймер сна. Выбирайте между Liquid Glass с «Жидкими красками» и ретроплеером Deja Vu.

## 🛋 Музыка дома

Откройте **«Устройства воспроизведения»** в плеере. Если музыка уже звучит, нажмите **«Подключиться»** — очередь сохранится. Чтобы продолжить текущий трек в другой комнате, выберите **«Перенести воспроизведение»**.

- **На ТВ** откройте Яндекс Музыку в Кинопоиске под тем же аккаунтом. При переносе с телефона сохраняются позиция и очередь. Исправили остановку «Моей волны» после пяти треков.
- **Для Яндекс Станции** подключите Android-телефон к той же сети Wi-Fi. Запустите волну или плейлист с телефона и меняйте порядок треков прямо в очереди. Телефон передаёт их по одному, поэтому сохраняйте соединение с колонкой.
- **На ПК** запустите Omni в той же локальной сети и выберите компьютер на телефоне. Сверьте код на обоих экранах и подтвердите подключение. Можно управлять текущим сеансом или перенести трек с позицией и очередью. При закрытии Omni карточка ПК исчезает.
- **На Android** можно переключаться между динамиком телефона, подключёнными наушниками и Bluetooth-колонками прямо во время трека.

На Android ставьте музыку на паузу из шторки, следите за текстом песни и задавайте таймер для выбранного устройства. Громкость Станции регулируется кнопками телефона.

## Первый запуск

Для локальной музыки выберите папку с записями. Для доступа к своей коллекции Яндекс Музыки откройте **Настройки → Авторизация**, войдите через браузер и сохраните в приложении ссылку после входа или токен. Для загрузки в высоком качестве нужен Яндекс Плюс.

<details>
<summary>Ещё скриншоты</summary>

<p align="center">
  <img src="docs/screenshots/Deja_vu.jpg" width="30%" alt="Плеер Deja Vu">
  <img src="docs/screenshots/album_screen.jpg" width="30%" alt="Альбом">
  <img src="docs/screenshots/tracks_list.jpg" width="30%" alt="Плейлист Мне нравится">
</p>
<p align="center">
  <img src="docs/screenshots/android_auto_browse.png" width="47%" alt="Каталог Android Auto">
  <img src="docs/screenshots/android_auto_player.png" width="47%" alt="Плеер Android Auto">
</p>
<p align="center">
  <img src="docs/screenshots/desktop.png" width="95%" alt="YamSync Omni на компьютере">
</p>

</details>

<details>
<summary>Сборка из исходников</summary>

Понадобятся JDK 17+ и Android SDK для сборки APK. На Windows используйте `gradlew.bat` вместо `./gradlew`.

| Задача | Команда |
| --- | --- |
| Запустить на компьютере | `./gradlew :desktopApp:run` |
| Собрать установщик для текущей ОС | `./gradlew :desktopApp:packageDistributionForCurrentOS` |
| Собрать APK | `./gradlew :androidApp:assembleDebug` |
| Установить на Android | `./gradlew :androidApp:installDebug` |

Для кроссфейда и поддержки дополнительных форматов на компьютере рекомендуется FFmpeg.

</details>

<details>
<summary>Авторы и благодарности</summary>

YamSync Omni — самостоятельный форк [YamSync](https://github.com/audiz/YamSync) от [@audiz](https://github.com/audiz). Последняя синхронизация с оригиналом — версия 1.0.12.

Спасибо [Slopless](https://slopless.art) за ИИ-метки, [ViPER4Android](https://forum.xda-developers.com/c/viper4android.2456/) и [RootlessViPER4Android](https://github.com/alienware377/RootlessViPER4Android/tree/viper-extras) за алгоритмы обработки баса, [RootlessJamesDSP](https://github.com/jamesmcm/RootlessJamesDSP) за идеи для звукового процессора.

</details>

---

[GPL-3.0](LICENSE) · Неофициальный проект. Права на музыку и товарные знаки принадлежат их владельцам.
