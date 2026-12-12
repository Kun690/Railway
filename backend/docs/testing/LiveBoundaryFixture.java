import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Only prepares/cleans the API-created, uniquely tagged temporary account. Never prints credentials. */
public final class LiveBoundaryFixture {
    public static void main(String[] args) throws Exception {
        if (args.length < 6) throw new IllegalArgumentException("mode, repo, userId, phone, tag, fixtureId required");
        String mode = args[0], phone = args[3], tag = args[4];
        int userId = Integer.parseInt(args[2]); long fixtureId = Long.parseLong(args[5]);
        if (userId <= 0 || fixtureId <= 0 || !phone.matches("199[0-9]{8}")
                || !tag.matches("regression_[a-f0-9]{32}")) throw new IllegalArgumentException("Invalid fixture identity");
        Properties properties = new Properties();
        String env = new String(Files.readAllBytes(Paths.get(args[1], ".env")), StandardCharsets.UTF_8);
        properties.load(new StringReader(env.replace("\uFEFF", "")));
        String url = setting(properties, "DB_URL");
        if (url == null || !url.matches("jdbc:mysql://(?:127\\.0\\.0\\.1|localhost):3306/palm_bank(?:\\?.*)?"))
            throw new IllegalStateException("Fixture refuses non-local/non-demo database");
        try (Connection connection = DriverManager.getConnection(url, setting(properties, "DB_USERNAME"), setting(properties, "DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement("select phone,nickname from user where id=? for update")) {
                    statement.setInt(1, userId);
                    try (ResultSet row = statement.executeQuery()) {
                        if (!row.next() || !phone.equals(row.getString(1)) || !tag.equals(row.getString(2)))
                            throw new IllegalStateException("Fixture ownership check failed");
                    }
                }
                if ("prepare".equals(mode)) {
                    if (count(connection, "select count(*) from user_ai_entitlement where user_id=?", userId) != 0)
                        throw new IllegalStateException("Temporary account already has entitlements");
                    // Synthetic quota fixture only; this test does not claim a real activity or consume its stock.
                    try (PreparedStatement statement = connection.prepareStatement(
                            "insert into user_ai_entitlement (id,user_id,activity_id,total_quota,used_quota,status,version) values (?,?,?,5,0,1,0)")) {
                        statement.setLong(1, fixtureId); statement.setInt(2, userId); statement.setLong(3, fixtureId);
                        if (statement.executeUpdate() != 1) throw new IllegalStateException("Fixture insert failed");
                    }
                } else if ("cleanup".equals(mode)) {
                    Set<String> allowedRequests = new HashSet<>();
                    for (int i = 6; i < args.length; i++) {
                        if (!args[i].matches("[0-9]{1,19}")) throw new IllegalArgumentException("Invalid fixture request number");
                        allowedRequests.add(args[i]);
                    }
                    List<Long> tradeIds = new ArrayList<>();
                    try (PreparedStatement statement = connection.prepareStatement(
                            "select id,pay_user_id,payee_user_id,amount,request_no,trade_channel,trade_type from trade_record where pay_user_id=? or payee_user_id=?")) {
                        statement.setInt(1, userId); statement.setInt(2, userId);
                        try (ResultSet rows = statement.executeQuery()) {
                            while (rows.next()) {
                                // WEI_CHAT_PAY uses synthetic payer 0 in this project's existing factory.
                                if (rows.getInt(2) != 0 || rows.getInt(3) != userId
                                        || new BigDecimal("0.01").compareTo(rows.getBigDecimal(4)) != 0
                                        || !allowedRequests.contains(rows.getString(5)) || rows.getInt(6) != 1
                                        || (rows.getInt(7) != 1 && rows.getInt(7) != 3))
                                    throw new IllegalStateException("Unexpected transaction; refusing cleanup");
                                tradeIds.add(rows.getLong(1));
                            }
                        }
                    }
                    if (tradeIds.size() > 2) throw new IllegalStateException("Unexpected transaction count");
                    try (PreparedStatement statement = connection.prepareStatement("delete from trade_record where id=? and payee_user_id=?")) {
                        for (Long id : tradeIds) { statement.setLong(1, id); statement.setInt(2, userId); statement.executeUpdate(); }
                    }
                    try (PreparedStatement statement = connection.prepareStatement("delete from user_ai_entitlement where id=? and user_id=? and activity_id=?")) {
                        statement.setLong(1, fixtureId); statement.setInt(2, userId); statement.setLong(3, fixtureId); statement.executeUpdate();
                    }
                    if (count(connection, "select count(*) from user_ai_entitlement where user_id=?", userId) != 0
                            || count(connection, "select count(*) from ai_benefit_claim where user_id=?", userId) != 0)
                        throw new IllegalStateException("Unexpected benefit data; refusing cleanup");
                    deleteOwned(connection, "delete from trade_board where user_id=?", userId);
                    deleteOwned(connection, "delete from user_token where user_id=?", userId);
                    try (PreparedStatement statement = connection.prepareStatement("delete from user where id=? and phone=? and nickname=?")) {
                        statement.setInt(1, userId); statement.setString(2, phone); statement.setString(3, tag);
                        if (statement.executeUpdate() != 1) throw new IllegalStateException("Fixture user cleanup failed");
                    }
                } else throw new IllegalArgumentException("Unknown fixture mode");
                connection.commit();
                System.out.println("FIXTURE_" + mode.toUpperCase(Locale.ROOT) + "_OK=true");
            } catch (Exception exception) { connection.rollback(); throw exception; }
        } catch (SQLException exception) {
            System.err.println("FIXTURE_SQL_ERROR: state=" + exception.getSQLState() + ", code=" + exception.getErrorCode());
            System.exit(1);
        }
    }

    private static String setting(Properties properties, String key) {
        String value = System.getenv(key); return value == null ? properties.getProperty(key) : value;
    }
    private static int count(Connection connection, String sql, int userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, userId);
            try (ResultSet rows = statement.executeQuery()) { rows.next(); return rows.getInt(1); }
        }
    }
    private static void deleteOwned(Connection connection, String sql, int userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) { statement.setInt(1, userId); statement.executeUpdate(); }
    }
}
