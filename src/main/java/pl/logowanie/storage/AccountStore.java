package pl.logowanie.storage;

import java.nio.file.Path;
import java.sql.*;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.UnaryOperator;

/** SQLite na osobnym wątku + pamięć podręczna, dzięki której odczyty nie blokują serwera. */
public final class AccountStore {
    private final Path file;
    private final ExecutorService db = Executors.newSingleThreadExecutor();
    private final Map<String, Account> cache = new ConcurrentHashMap<>();
    private Connection connection;
    private volatile boolean ready;

    public AccountStore(Path file) {
        this.file = file;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public CompletableFuture<Void> load() {
        return CompletableFuture.runAsync(() -> {
            try {
                Class.forName("org.sqlite.JDBC");
                connection = DriverManager.getConnection("jdbc:sqlite:" + file);
                try (Statement st = connection.createStatement()) {
                    st.execute("CREATE TABLE IF NOT EXISTS users (name_key TEXT PRIMARY KEY, name TEXT NOT NULL, "
                            + "uuid TEXT NOT NULL, password TEXT NOT NULL, is_premium INTEGER NOT NULL, premium_uuid TEXT)");
                    try (ResultSet rs = st.executeQuery("SELECT * FROM users")) {
                        while (rs.next()) {
                            String premiumUuid = rs.getString("premium_uuid");
                            cache.put(rs.getString("name_key"), new Account(rs.getString("name"),
                                    UUID.fromString(rs.getString("uuid")), rs.getString("password"),
                                    rs.getInt("is_premium") == 1,
                                    premiumUuid == null ? null : UUID.fromString(premiumUuid)));
                        }
                    }
                }
                ready = true;
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, db);
    }

    public boolean isReady() { return ready; }

    public Account get(String name) { return cache.get(key(name)); }

    /** false, jeśli konto o tym nicku już istnieje. */
    public CompletableFuture<Boolean> create(Account account) {
        return CompletableFuture.supplyAsync(() -> {
            if (cache.containsKey(key(account.name()))) return false;
            write(account);
            return true;
        }, db);
    }

    /** false, jeśli konta nie ma. */
    public CompletableFuture<Boolean> update(String name, UnaryOperator<Account> change) {
        return CompletableFuture.supplyAsync(() -> {
            Account old = cache.get(key(name));
            if (old == null) return false;
            write(change.apply(old));
            return true;
        }, db);
    }

    private void write(Account a) {
        String sql = "INSERT OR REPLACE INTO users VALUES (?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, key(a.name()));
            ps.setString(2, a.name());
            ps.setString(3, a.uuid().toString());
            ps.setString(4, a.passwordHash());
            ps.setInt(5, a.premium() ? 1 : 0);
            ps.setString(6, a.premiumUuid() == null ? null : a.premiumUuid().toString());
            ps.executeUpdate();
            cache.put(key(a.name()), a);
        } catch (SQLException e) {
            throw new CompletionException(e);
        }
    }

    public void close() {
        ready = false;
        db.shutdown();
        try {
            db.awaitTermination(10, TimeUnit.SECONDS);
            if (connection != null) connection.close();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SQLException ignored) {
        }
    }
}
