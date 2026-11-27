# Исходники движка и повторная сборка

В релизе находится **NeonTorr-0.7.2-dependency-sources.tar**: архивы соответствующих исходников libmpv, FFmpeg, зависимостей native-движка, подмодулей libplacebo и FreeType, а также yt-dlp и Android-обвязки. Точные адреса, ревизии и SHA256 — в [NATIVE-SOURCES.json](NATIVE-SOURCES.json).

Native-библиотеки не изменены относительно mpv-android 2026-09-17. Скрипты сборки, JNI и исправления upstream находятся в vendor/upstream/mpv-android-2026-09-17/buildscripts. Версии перечислены в UPSTREAM-RELEASE.txt. Распакуйте архивы зависимостей в соответствующие каталоги buildscripts/deps без верхней папки архива; исходники подмодулей — по путям из .gitmodules. Для native-сборки используется Android NDK r30 и upstream buildall.sh. При публикации движок не пересобирался с нуля: проверены готовые библиотеки официального выпуска.

## Полная версия Android

Нужны JDK 17, Android SDK 35, Python 3 и доступ к Maven Central / Google Maven.

```powershell
python bootstrap.py
.\gradlew.bat :app:exportDebugApks :app:testDebugUnitTest
```

bootstrap.py загружает официальный APK mpv-android по зафиксированному адресу, проверяет SHA256 и извлекает только библиотеки трёх нужных ABI. Свои исходники, шейдеры и обвязка уже находятся в репозитории: внешние папки Windows/Lite не требуются. APK появляются в dist/. Для модифицированной сборки используйте собственную подпись — закрытые ключи автора не публикуются.


## TorrServer

Неизменённый исходный код MatriX.151 находится в vendor/torrserver-MatriX.151 вместе с LICENSE, go.mod/go.sum и upstream-скриптами сборки. Ревизия и хеши бинарников — в docs/TORRSERVER-INTEGRATION.md и docs/TORRSERVER-MATRIX-BINARIES.json. После bootstrap.py выполните `python tools/fetch_torrserver.py --fresh`. Библиотеки libtorrserver.so не являются JNI: это официальные исполняемые файлы сервера.
