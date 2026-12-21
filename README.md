# Лабораторная работа № 7. Работа с базами данных через JDBC

**Автор:** Буров Егор  
**Группа:** КБ-251  
**СУБД:** H2 (локальный файл `data/lab7db.mv.db`, JDBC-драйвер `com.h2database:h2:2.2.224`)

## Подготовка базы данных
1. Поместить `music-create.sql` и `books.json` в каталог `data/`.
2. При запуске приложение автоматически создаёт схему `study`, таблицу `study.music` (если её ещё нет), выполняет `music-create.sql`, а также создаёт и в конце удаляет таблицы `visitors`, `books` и `visitor_books`.

## Сборка и запуск
```bash
mvn clean compile exec:java -Dexec.mainClass=app.Main
