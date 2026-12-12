import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;

/** Local-only live fixture. Never inserts a claim/entitlement or prints credentials. */
public final class LiveKafkaClaimFixture {
    private static int user;
    private static long activity;
    private static String phone, tag, event;

    public static void main(String[] args) {
        try { run(args); }
        catch (SQLException e) {
            System.err.println("SQL_CHECK_FAILED state=" + e.getSQLState() + " code=" + e.getErrorCode());
            System.exit(1);
        } catch (Exception e) {
            // Do not print exception text/stack: a driver may include a connection credential.
            System.err.println("FIXTURE_CHECK_FAILED type=" + e.getClass().getSimpleName());
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        require(args.length == 7);
        String mode = args[0]; user = Integer.parseInt(args[2]); phone = args[3]; tag = args[4];
        activity = Long.parseLong(args[5]); event = args[6];
        require(user > 0 && activity > 1000000000000L && phone.matches("199[0-9]{8}")
                && tag.matches("wsl_claim_[a-f0-9]{32}") && event.matches("-|[0-9]{1,19}"));
        Properties settings = new Properties();
        settings.load(new StringReader(new String(Files.readAllBytes(Paths.get(args[1], ".env")),
                StandardCharsets.UTF_8).replace("\uFEFF", "")));
        String url = setting(settings, "DB_URL");
        require(url != null && url.matches("jdbc:mysql://(?:localhost|127\\.0\\.0\\.1):3306/palm_bank(?:\\?.*)?"));
        try (Connection c = DriverManager.getConnection(url, setting(settings, "DB_USERNAME"), setting(settings, "DB_PASSWORD"))) {
            c.setAutoCommit(false);
            try {
                require(number(c, "select count(*) from user where id=? and phone=? and nickname=? and balance=0", user, phone, tag) == 1);
                String result;
                switch (mode) {
                    case "snapshot":
                        result = "{\"otherDataSha256\":\"" + fingerprint(c) + "\"}";
                        break;
                    case "prepare":
                        require(number(c, "select is_delete from user where id=? for update", user) == 0);
                        require(number(c, "select count(*) from ai_benefit_claim where user_id=?", user) == 0);
                        require(number(c, "select count(*) from user_ai_entitlement where user_id=?", user) == 0);
                        require(update(c, "insert into ai_benefit_activity (id,activity_name,status,total_stock,available_stock,quota_amount,begin_time,end_time,version) values (?,?,1,2,2,3,date_sub(now(),interval 1 minute),date_add(now(),interval 30 minute),0)", activity, tag) == 1);
                        result = "{\"activityPrepared\":true,\"stock\":2,\"quota\":3}";
                        break;
                    case "ready":
                        try (Redis r = new Redis(settings)) {
                            String stock = r.command("GET", "benefit:stock:" + activity);
                            String meta = r.command("GET", "benefit:meta:" + activity);
                            result = "{\"ready\":" + ("2".equals(stock) && meta != null
                                    && meta.contains(String.valueOf(activity))) + "}";
                        }
                        break;
                    case "verify":
                        verify(c);
                        try (Redis r = new Redis(settings)) {
                            require("1".equals(r.command("GET", "benefit:stock:" + activity)));
                            require("1".equals(r.command("SCARD", "benefit:claimed:" + activity)));
                            require("1".equals(r.command("SISMEMBER", "benefit:claimed:" + activity, String.valueOf(user))));
                            require(event.equals(r.command("HGET", "benefit:claim:event:" + activity, String.valueOf(user))));
                            require("SUCCESS".equals(r.command("HGET", "benefit:claim:status:" + event, "status")));
                        }
                        result = "{\"claimRows\":1,\"entitlementRows\":1,\"databaseStock\":1,\"redisStock\":1,\"totalQuota\":3,\"usedQuota\":0}";
                        break;
                    case "retire":
                        verify(c);
                        require(number(c, "select count(*) from trade_record where pay_user_id=? or payee_user_id=?", user, user) == 0);
                        require(update(c, "update ai_benefit_activity set status=0,end_time=now(),version=version+1 where id=? and activity_name=? and status=1", activity, tag) == 1);
                        require(update(c, "update user_ai_entitlement set status=3,expire_time=now(),version=version+1 where user_id=? and activity_id=? and status=1 and used_quota=0", user, activity) == 1);
                        require(update(c, "update user set is_delete=1 where id=? and phone=? and nickname=? and is_delete=0", user, phone, tag) == 1);
                        update(c, "delete from user_token where user_id=?", user);
                        update(c, "delete from trade_board where user_id=?", user);
                        c.commit();
                        // Keep the SUCCESS row: Kafka retains the event, so deleting its dedup row is unsafe.
                        try (Redis r = new Redis(settings)) {
                            r.command("DEL", "cache:benefit:activity:" + activity, "benefit:meta:" + activity,
                                    "benefit:stock:" + activity, "benefit:claimed:" + activity,
                                    "benefit:claim:event:" + activity, "benefit:claim:status:" + event);
                        }
                        result = "{\"fixtureRetired\":true,\"successDedupRecordPreserved\":true}";
                        break;
                    case "verify-retired":
                        require(number(c, "select is_delete from user where id=?", user) == 1);
                        require(number(c, "select count(*) from user_token where user_id=?", user) == 0);
                        require(number(c, "select count(*) from ai_benefit_activity where id=? and activity_name=? and status=0 and available_stock=1", activity, tag) == 1);
                        require(number(c, "select count(*) from user_ai_entitlement where user_id=? and activity_id=? and status=3 and expire_time<=now()", user, activity) == 1);
                        require(number(c, "select count(*) from ai_benefit_claim where event_id=? and user_id=? and activity_id=? and claim_status=1", event, user, activity) == 1);
                        try (Redis r = new Redis(settings)) {
                            require("0".equals(r.command("EXISTS", "benefit:stock:" + activity, "benefit:meta:" + activity,
                                    "benefit:claimed:" + activity, "benefit:claim:event:" + activity,
                                    "benefit:claim:status:" + event)));
                        }
                        result = "{\"retirementVerified\":true,\"otherDataSha256\":\"" + fingerprint(c) + "\"}";
                        break;
                    default: throw new IllegalArgumentException();
                }
                c.commit();
                System.out.println(result);
            } catch (Exception e) { c.rollback(); throw e; }
        }
    }

    private static void verify(Connection c) throws SQLException {
        require(!"-".equals(event));
        require(number(c, "select count(*) from ai_benefit_claim where user_id=? or activity_id=?", user, activity) == 1);
        require(number(c, "select count(*) from ai_benefit_claim where event_id=? and user_id=? and activity_id=? and claim_status=1 and quota_amount=3 and fail_reason is null", event, user, activity) == 1);
        require(number(c, "select count(*) from user_ai_entitlement where user_id=? or activity_id=?", user, activity) == 1);
        require(number(c, "select count(*) from user_ai_entitlement where user_id=? and activity_id=? and total_quota=3 and used_quota=0 and status=1 and version=0", user, activity) == 1);
        require(number(c, "select count(*) from ai_benefit_activity where id=? and activity_name=? and status=1 and total_stock=2 and available_stock=1 and quota_amount=3 and version=1", activity, tag) == 1);
    }

    private static String fingerprint(Connection c) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        String[] sql = {
            "select id,balance,is_delete from user where id<>" + user + " order by id",
            "select id,status,total_stock,available_stock,quota_amount,version from ai_benefit_activity where id<>" + activity + " order by id",
            "select id,event_id,activity_id,user_id,quota_amount,claim_status from ai_benefit_claim where user_id<>" + user + " order by id",
            "select id,user_id,activity_id,total_quota,used_quota,status,version from user_ai_entitlement where user_id<>" + user + " order by id"
        };
        for (String query : sql) {
            digest.update(query.getBytes(StandardCharsets.UTF_8));
            try (Statement s = c.createStatement(); ResultSet rows = s.executeQuery(query)) {
                while (rows.next()) for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) {
                    digest.update(String.valueOf(rows.getObject(i)).getBytes(StandardCharsets.UTF_8));
                    digest.update((byte) 0);
                }
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    private static PreparedStatement statement(Connection c, String sql, Object... values) throws SQLException {
        PreparedStatement s = c.prepareStatement(sql);
        for (int i = 0; i < values.length; i++) s.setObject(i + 1, values[i]);
        return s;
    }
    private static long number(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement s = statement(c, sql, values); ResultSet r = s.executeQuery()) {
            require(r.next()); return r.getLong(1);
        }
    }
    private static int update(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement s = statement(c, sql, values)) { return s.executeUpdate(); }
    }
    private static String setting(Properties p, String key) {
        String value = System.getenv(key); return value == null ? p.getProperty(key) : value;
    }
    private static void require(boolean condition) { if (!condition) throw new IllegalStateException(); }

    /** Tiny RESP client for exact fixture keys, using the existing config without exposing AUTH. */
    private static final class Redis implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream in;
        private final OutputStream out;
        Redis(Properties settings) throws IOException {
            require(String.valueOf(setting(settings, "REDIS_ADDRESS")).matches("redis://(?:localhost|127\\.0\\.0\\.1):6379"));
            socket = new Socket(); socket.connect(new java.net.InetSocketAddress("127.0.0.1", 6379), 3000);
            socket.setSoTimeout(3000);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream())); out = socket.getOutputStream();
            String password = setting(settings, "REDIS_PASSWORD"), username = setting(settings, "REDIS_USERNAME");
            if (password != null && !password.isEmpty() && !"null".equals(password)) {
                if (username == null || username.isEmpty() || "null".equals(username)) command("AUTH", password);
                else command("AUTH", username, password);
            }
        }
        String command(String... args) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            bytes.write(("*" + args.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
            for (String arg : args) {
                byte[] value = arg.getBytes(StandardCharsets.UTF_8);
                bytes.write(("$" + value.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
                bytes.write(value); bytes.write(new byte[] {13, 10});
            }
            out.write(bytes.toByteArray()); out.flush();
            int type = in.read(); String line = line();
            if (type == '+' || type == ':') return line;
            if (type != '$') throw new IOException("Redis command rejected");
            int length = Integer.parseInt(line); if (length == -1) return null;
            require(length >= 0 && length <= 65536);
            byte[] value = new byte[length]; in.readFully(value); require(in.read() == 13 && in.read() == 10);
            return new String(value, StandardCharsets.UTF_8);
        }
        private String line() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            for (int b; (b = in.read()) != 13;) {
                if (b < 0 || bytes.size() > 65536) throw new EOFException(); bytes.write(b);
            }
            require(in.read() == 10); return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
        public void close() throws IOException { socket.close(); }
    }
}
