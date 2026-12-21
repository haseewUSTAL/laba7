package app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class Main {

    private static final String JDBC_URL = "jdbc:h2:./data/lab7db;AUTO_SERVER=FALSE";
    private static final String DB_USER = "sa";
    private static final String DB_PASS = "";

    private static final Path MUSIC_SQL_PATH = Path.of("data/music-create.sql");
    private static final Path BOOKS_JSON_PATH = Path.of("data/books.json");

    private static final String AUTHOR_NAME = "Буров Егор";
    private static final String FAVORITE_SONG = "Nude";

    public static void main(String[] args) throws Exception {
        try (Connection conn = DriverManager.getConnection(JDBC_URL, DB_USER, DB_PASS)) {
            initMusicSchemaAndData(conn);

            section("№ 1. Все композиции");
            printAllMusic(conn);

            section("№ 2. Композиции без 'm' и 't'");
            printMusicWithoutLetters(conn);

            section("№ 3. Добавление композиции");
            insertMusicIfMissing(conn, FAVORITE_SONG);
            printAllMusic(conn);

            section("№ 4. Создание таблиц и загрузка books.json");
            createBookTables(conn);
            try {
                loadBooksFromJson(conn, BOOKS_JSON_PATH);

                section("№ 5. Книги, отсортированные по году издания");
                printBooksSortedByYear(conn);

                section("№ 6. Книги до 2000 года");
                printBooksBeforeYear(conn, 2000);

                section("№ 7. Добавление себя и любимых книг");
                addSelfAndBooks(conn);
                printVisitorBooks(conn, AUTHOR_NAME);
            } finally {
                section("№ 8. Удаление таблиц посетителей и книг");
                dropBookTables(conn);
                System.out.println("Таблицы visitor_books, books и visitors удалены.");
            }
        }
    }

    private static void section(String title) {
        System.out.println("\n=== " + title + " ===");
    }

    private static void initMusicSchemaAndData(Connection conn) throws Exception {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE SCHEMA IF NOT EXISTS study");
        }

        if (!Files.exists(MUSIC_SQL_PATH)) {
            throw new IllegalStateException("Не найден файл: " + MUSIC_SQL_PATH);
        }

        String rawSql = Files.readString(MUSIC_SQL_PATH, StandardCharsets.UTF_8);
        for (String statement : splitSqlStatements(rawSql)) {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute(statement);
            }
        }
    }

    private static List<String> splitSqlStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                String stmt = current.toString().trim();
                statements.add(stmt.substring(0, stmt.length() - 1).trim());
                current.setLength(0);
            }
        }

        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            statements.add(tail);
        }
        return statements;
    }

    // № 1
    private static void printAllMusic(Connection conn) throws SQLException {
        String sql = "SELECT id, name FROM study.music ORDER BY id";
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                System.out.printf("%d: %s%n", rs.getInt("id"), rs.getString("name"));
            }
        }
    }

    // № 2
    private static void printMusicWithoutLetters(Connection conn) throws SQLException {
        String sql = """
            SELECT id, name
            FROM study.music
            WHERE LOWER(name) NOT LIKE '%m%'
              AND LOWER(name) NOT LIKE '%t%'
            ORDER BY id
            """;
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                System.out.printf("%d: %s%n", rs.getInt("id"), rs.getString("name"));
            }
        }
    }

    // № 3
    private static void insertMusicIfMissing(Connection conn, String title) throws SQLException {
        String checkSql = "SELECT 1 FROM study.music WHERE LOWER(name) = LOWER(?)";
        try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setString(1, title);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    System.out.println("Композиция уже есть: " + title);
                    return;
                }
            }
        }

        int nextId = 1;
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COALESCE(MAX(id), 0) + 1 FROM study.music")) {
            if (rs.next()) {
                nextId = rs.getInt(1);
            }
        }

        String insertSql = "INSERT INTO study.music (id, name) VALUES (?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            ps.setInt(1, nextId);
            ps.setString(2, title);
            int rows = ps.executeUpdate();
            System.out.printf("Добавлено строк: %d (id=%d, name=%s)%n", rows, nextId, title);
        }
    }

    // № 4
    private static void createBookTables(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS visitors (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    full_name VARCHAR(255) NOT NULL UNIQUE,
                    phone VARCHAR(64),
                    subscribed BOOLEAN NOT NULL DEFAULT FALSE
                )
                """);
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS books (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    title VARCHAR(512) NOT NULL,
                    author VARCHAR(255) NOT NULL,
                    publish_year INT NOT NULL,
                    isbn VARCHAR(64),
                    publisher VARCHAR(255),
                    CONSTRAINT uq_book UNIQUE (title, author, publish_year)
                )
                """);
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS visitor_books (
                    visitor_id INT NOT NULL,
                    book_id INT NOT NULL,
                    PRIMARY KEY (visitor_id, book_id),
                    FOREIGN KEY (visitor_id) REFERENCES visitors(id) ON DELETE CASCADE,
                    FOREIGN KEY (book_id) REFERENCES books(id) ON DELETE CASCADE
                )
                """);
        }
    }

    private static void loadBooksFromJson(Connection conn, Path jsonPath) throws Exception {
        if (!Files.exists(jsonPath)) {
            throw new IllegalStateException("Не найден файл: " + jsonPath);
        }

        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(jsonPath.toFile());
        if (!root.isArray()) {
            throw new IllegalArgumentException("Ожидался JSON-массив посетителей");
        }

        int visitorsCount = 0;
        int linksCount = 0;

        for (JsonNode visitorNode : root) {
            String firstName = visitorNode.path("name").asText("").trim();
            String surname = visitorNode.path("surname").asText("").trim();
            String fullName = (firstName + " " + surname).trim();
            if (fullName.isEmpty()) {
                continue;
            }

            String phone = visitorNode.path("phone").asText(null);
            boolean subscribed = visitorNode.path("subscribed").asBoolean(false);

            int visitorId = getOrInsertVisitor(conn, fullName, phone, subscribed);
            visitorsCount++;

            JsonNode favBooks = visitorNode.path("favoriteBooks");
            if (!favBooks.isArray()) {
                continue;
            }

            for (JsonNode bookNode : favBooks) {
                String title = bookNode.path("name").asText("").trim();
                String author = bookNode.path("author").asText("").trim();
                int year = bookNode.path("publishingYear").asInt(0);
                String isbn = bookNode.path("isbn").asText(null);
                String publisher = bookNode.path("publisher").asText(null);
                if (title.isEmpty()) {
                    continue;
                }

                int bookId = getOrInsertBook(conn, title, author, year, isbn, publisher);
                linkVisitorBook(conn, visitorId, bookId);
                linksCount++;
            }
        }

        System.out.printf("Загружено посетителей: %d, связей книга-посетитель: %d%n",
                visitorsCount, linksCount);
    }

    private static int getOrInsertVisitor(Connection conn, String fullName, String phone, boolean subscribed)
            throws SQLException {
        String selectSql = "SELECT id FROM visitors WHERE full_name = ?";
        try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setString(1, fullName);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("id");
                }
            }
        }

        String insertSql = "INSERT INTO visitors (full_name, phone, subscribed) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, fullName);
            ps.setString(2, phone);
            ps.setBoolean(3, subscribed);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        throw new SQLException("Не удалось получить id посетителя: " + fullName);
    }

    private static int getOrInsertBook(
            Connection conn, String title, String author, int year, String isbn, String publisher)
            throws SQLException {
        String selectSql = """
            SELECT id FROM books
            WHERE title = ? AND author = ? AND publish_year = ?
            """;
        try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setString(1, title);
            ps.setString(2, author);
            ps.setInt(3, year);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("id");
                }
            }
        }

        String insertSql = """
            INSERT INTO books (title, author, publish_year, isbn, publisher)
            VALUES (?, ?, ?, ?, ?)
            """;
        try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, title);
            ps.setString(2, author);
            ps.setInt(3, year);
            ps.setString(4, isbn);
            ps.setString(5, publisher);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getInt(1);
                }
            }
        }
        throw new SQLException("Не удалось получить id книги: " + title);
    }

    private static void linkVisitorBook(Connection conn, int visitorId, int bookId) throws SQLException {
        String sql = "MERGE INTO visitor_books (visitor_id, book_id) KEY (visitor_id, book_id) VALUES (?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, visitorId);
            ps.setInt(2, bookId);
            ps.executeUpdate();
        }
    }

    // № 5
    private static void printBooksSortedByYear(Connection conn) throws SQLException {
        String sql = "SELECT publish_year, title, author FROM books ORDER BY publish_year ASC, title ASC";
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                System.out.printf("%d | %s — %s%n",
                        rs.getInt("publish_year"),
                        rs.getString("title"),
                        rs.getString("author"));
            }
        }
    }

    // № 6
    private static void printBooksBeforeYear(Connection conn, int yearLimit) throws SQLException {
        String sql = """
            SELECT publish_year, title, author
            FROM books
            WHERE publish_year < ?
            ORDER BY publish_year ASC, title ASC
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, yearLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    System.out.printf("%d | %s — %s%n",
                            rs.getInt("publish_year"),
                            rs.getString("title"),
                            rs.getString("author"));
                }
            }
        }
    }

    // № 7
    private static void addSelfAndBooks(Connection conn) throws SQLException {
        int myId = getOrInsertVisitor(conn, AUTHOR_NAME, "+7-900-000-00-00", true);
        int b1 = getOrInsertBook(conn, "Clean Code", "Robert C. Martin", 2008,
                "978-0-13-235088-4", "Prentice Hall");
        int b2 = getOrInsertBook(conn, "Effective Java", "Joshua Bloch", 2018,
                "978-0-13-468599-1", "Addison-Wesley");
        linkVisitorBook(conn, myId, b1);
        linkVisitorBook(conn, myId, b2);
    }

    private static void printVisitorBooks(Connection conn, String visitorName) throws SQLException {
        String sql = """
            SELECT v.full_name, b.title, b.author, b.publish_year
            FROM visitors v
            JOIN visitor_books vb ON v.id = vb.visitor_id
            JOIN books b ON b.id = vb.book_id
            WHERE v.full_name = ?
            ORDER BY b.publish_year ASC, b.title ASC
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, visitorName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    System.out.printf("%s: %s (%s, %d)%n",
                            rs.getString("full_name"),
                            rs.getString("title"),
                            rs.getString("author"),
                            rs.getInt("publish_year"));
                }
            }
        }
    }

    // № 8
    private static void dropBookTables(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("DROP TABLE IF EXISTS visitor_books");
            stmt.execute("DROP TABLE IF EXISTS books");
            stmt.execute("DROP TABLE IF EXISTS visitors");
        }
    }
}
