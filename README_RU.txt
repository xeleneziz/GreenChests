GREEN CHESTS — исправленный проект Fabric для Minecraft Java 26.3

Что исправлено:
1. Исправлена ошибка компиляции Java: запрещённый параметр лямбды "_" заменён на "context".
2. Добавлены файлы Gradle для Minecraft 26.3 / Java 25.
3. Добавлен GitHub Actions workflow для автоматической сборки JAR на сервере GitHub.
4. Установлена версия Fabric API 0.169.0+26.3.

Сборка:
Проект рассчитан на Java 25, Gradle 9.6.0 и Fabric Loom 1.19-SNAPSHOT.
Команда локальной сборки: gradle build
Готовый файл появится в build/libs/greenchests-1.0.0.jar

Для игры положи JAR в .minecraft/mods. Также установи Fabric Loader и Fabric API версии для Minecraft 26.3.
Mod Menu нужен для экрана переключателя.
