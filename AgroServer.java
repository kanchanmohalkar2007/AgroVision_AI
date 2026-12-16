import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AgroServer {

    // Update DB_USER and DB_PASS to match your local MySQL credentials
    private static final String DB_URL = "jdbc:mysql://localhost:3306/agro_ai?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    private static final String DB_USER = "root";
    private static final String DB_PASS = "kanchan2007@";

    public record User(
            long id,
            String fullName,
            String identifier,
            String state,
            String district,
            double landArea,
            String soilType,
            String preferredLanguage,
            String passwordHash
    ) {}

    public record CropPrice(
            long id,
            String cropName,
            String category,
            String mandiName,
            double currentPrice,
            double mspPrice,
            int trend
    ) {}

    public static void main(String[] args) throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");
        initializeDatabaseAndSeed();

        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/auth/register", AgroServer::handleRegister);
        server.createContext("/api/auth/login", AgroServer::handleLogin);
        server.createContext("/api/crops", AgroServer::handleCrops);
        server.createContext("/api/users", AgroServer::handleUsers);
        server.createContext("/api/scans", AgroServer::handleScans);

        server.start();
        System.out.println("======================================================");
        System.out.println("  Agro AI JDK 25 + MySQL Server on http://localhost:8080");
        System.out.println("  Endpoints: /api/auth/* | /api/crops | /api/users | /api/scans");
        System.out.println("======================================================");
    }

    private static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
    }

    private static void initializeDatabaseAndSeed() throws SQLException {
        String createUsersSql = """
                CREATE TABLE IF NOT EXISTS users (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    full_name VARCHAR(120) NOT NULL,
                    identifier VARCHAR(120) NOT NULL UNIQUE,
                    state VARCHAR(80) NOT NULL,
                    district VARCHAR(120) NOT NULL,
                    land_area DOUBLE NOT NULL DEFAULT 2.0,
                    soil_type VARCHAR(60) NOT NULL,
                    preferred_language VARCHAR(10) NOT NULL DEFAULT 'en',
                    password_hash VARCHAR(64) NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                )
                """;

        String createCropsSql = """
                CREATE TABLE IF NOT EXISTS crop_prices (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    crop_name VARCHAR(100) NOT NULL UNIQUE,
                    category VARCHAR(60) NOT NULL,
                    mandi_name VARCHAR(100) NOT NULL,
                    current_price DOUBLE NOT NULL,
                    msp_price DOUBLE NOT NULL,
                    trend INT NOT NULL DEFAULT 0,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                )
                """;

        String createScansSql = """
                CREATE TABLE IF NOT EXISTS disease_scans (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    user_id BIGINT NULL,
                    crop_name VARCHAR(80) NOT NULL,
                    disease_name VARCHAR(160) NOT NULL,
                    confidence_percent DOUBLE NOT NULL,
                    severity_percent DOUBLE NOT NULL,
                    district VARCHAR(120) NOT NULL,
                    capture_source VARCHAR(40) NOT NULL DEFAULT 'upload',
                    scanned_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                )
                """;

        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(createUsersSql);
            stmt.execute(createCropsSql);
            stmt.execute(createScansSql);

            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM users")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    String insertDemo = """
                            INSERT INTO users (full_name, identifier, state, district, land_area, soil_type, preferred_language, password_hash)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                            """;
                    try (PreparedStatement ps = conn.prepareStatement(insertDemo)) {
                        ps.setString(1, "Ramesh Tukaram Patil");
                        ps.setString(2, "9876543210");
                        ps.setString(3, "Maharashtra");
                        ps.setString(4, "Baramati, Pune");
                        ps.setDouble(5, 5.5);
                        ps.setString(6, "Black Cotton");
                        ps.setString(7, "en");
                        ps.setString(8, sha256("1234"));
                        ps.executeUpdate();
                    }
                }
            }

            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM crop_prices")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    List<CropPrice> seedCrops = List.of(
                            new CropPrice(1, "Soybean", "Cash Crops", "Latur APMC", 4890, 4892, -2),
                            new CropPrice(2, "Wheat (Lokwan)", "Cereals", "Indore Mandi", 2680, 2425, 45),
                            new CropPrice(3, "Cotton (Long Staple)", "Cash Crops", "Akola APMC", 7650, 7521, 80),
                            new CropPrice(4, "Tur / Arhar Dal", "Pulses", "Kalaburagi Mandi", 8250, 7550, 110),
                            new CropPrice(5, "Onion (Red)", "Vegetables", "Lasalgaon APMC", 2450, 1800, 95),
                            new CropPrice(6, "Tomato (Hybrid)", "Vegetables", "Kolar APMC", 2100, 1500, -40),
                            new CropPrice(7, "Rice / Paddy (Common)", "Cereals", "Karnal Mandi", 2410, 2300, 25),
                            new CropPrice(8, "Chana (Gram)", "Pulses", "Bikaner Mandi", 5890, 5650, 35),
                            new CropPrice(9, "Maize (Kharif)", "Cereals", "Davangere APMC", 2290, 2225, 15),
                            new CropPrice(10, "Groundnut", "Cash Crops", "Rajkot APMC", 6850, 6783, 50),
                            new CropPrice(11, "Potato (Jyoti)", "Vegetables", "Agra Mandi", 1620, 1400, 20),
                            new CropPrice(12, "Moong (Green Gram)", "Pulses", "Merta Mandi", 8550, 8682, -30),
                            new CropPrice(13, "Jowar (Maldandi)", "Cereals", "Solapur APMC", 3540, 3421, 40),
                            new CropPrice(14, "Turmeric (Finger)", "Cash Crops", "Sangli APMC", 13800, 11500, 210)
                    );

                    String insertCropSql = """
                            INSERT INTO crop_prices (crop_name, category, mandi_name, current_price, msp_price, trend)
                            VALUES (?, ?, ?, ?, ?, ?)
                            """;
                    try (PreparedStatement ps = conn.prepareStatement(insertCropSql)) {
                        for (CropPrice c : seedCrops) {
                            ps.setString(1, c.cropName());
                            ps.setString(2, c.category());
                            ps.setString(3, c.mandiName());
                            ps.setDouble(4, c.currentPrice());
                            ps.setDouble(5, c.mspPrice());
                            ps.setInt(6, c.trend());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // 1. AUTHENTICATION HANDLERS
    // ------------------------------------------------------------------------
    private static void handleRegister(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) return;

        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"message\":\"Method not allowed\"}");
            return;
        }

        String body = readRequestBody(exchange);
        String identifier = extractJsonString(body, "identifier").trim();
        String password = extractJsonString(body, "password");

        if (identifier.isEmpty() || password.isEmpty()) {
            sendJson(exchange, 400, "{\"message\":\"Mobile/Email and password are required\"}");
            return;
        }

        String fullName = defaultIfEmpty(extractJsonString(body, "fullName"), "Kisan User");
        String state = defaultIfEmpty(extractJsonString(body, "state"), "Maharashtra");
        String district = defaultIfEmpty(extractJsonString(body, "district"), "Pune");
        double landArea = extractJsonDouble(body, "landArea", 2.0);
        String soilType = defaultIfEmpty(extractJsonString(body, "soilType"), "Black Cotton");
        String prefLang = defaultIfEmpty(extractJsonString(body, "preferredLanguage"), "en");
        String passHash = sha256(password);

        String checkSql = "SELECT id FROM users WHERE identifier = ?";
        String insertSql = """
                INSERT INTO users (full_name, identifier, state, district, land_area, soil_type, preferred_language, password_hash)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (Connection conn = getConnection()) {
            try (PreparedStatement checkPs = conn.prepareStatement(checkSql)) {
                checkPs.setString(1, identifier);
                try (ResultSet rs = checkPs.executeQuery()) {
                    if (rs.next()) {
                        sendJson(exchange, 409, "{\"message\":\"Mobile/Email already registered. Please login.\"}");
                        return;
                    }
                }
            }

            try (PreparedStatement insertPs = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                insertPs.setString(1, fullName);
                insertPs.setString(2, identifier);
                insertPs.setString(3, state);
                insertPs.setString(4, district);
                insertPs.setDouble(5, landArea);
                insertPs.setString(6, soilType);
                insertPs.setString(7, prefLang);
                insertPs.setString(8, passHash);
                insertPs.executeUpdate();

                long newId = 0L;
                try (ResultSet keys = insertPs.getGeneratedKeys()) {
                    if (keys.next()) newId = keys.getLong(1);
                }

                User created = new User(newId, fullName, identifier, state, district, landArea, soilType, prefLang, passHash);
                sendJson(exchange, 201, userToJson(created));
            }
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(exchange, 500, "{\"message\":\"Database error during registration\"}");
        }
    }

    private static void handleLogin(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) return;

        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"message\":\"Method not allowed\"}");
            return;
        }

        String body = readRequestBody(exchange);
        String identifier = extractJsonString(body, "identifier").trim();
        String password = extractJsonString(body, "password");

        String sql = "SELECT id, full_name, identifier, state, district, land_area, soil_type, preferred_language, password_hash FROM users WHERE identifier = ?";

        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, identifier);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String storedHash = rs.getString("password_hash");
                    if (storedHash.equals(sha256(password))) {
                        User user = new User(
                                rs.getLong("id"),
                                rs.getString("full_name"),
                                rs.getString("identifier"),
                                rs.getString("state"),
                                rs.getString("district"),
                                rs.getDouble("land_area"),
                                rs.getString("soil_type"),
                                rs.getString("preferred_language"),
                                storedHash
                        );
                        sendJson(exchange, 200, userToJson(user));
                        return;
                    }
                }
                sendJson(exchange, 401, "{\"message\":\"Invalid mobile/email or password\"}");
            }
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(exchange, 500, "{\"message\":\"Database error during login\"}");
        }
    }

    // ------------------------------------------------------------------------
    // 2. CROP MARKET PRICES HANDLER
    // ------------------------------------------------------------------------
    private static void handleCrops(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) return;

        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);

        try (Connection conn = getConnection()) {
            if ("GET".equals(method)) {
                if (path.endsWith("/count")) {
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM crop_prices")) {
                        int total = rs.next() ? rs.getInt(1) : 0;
                        sendJson(exchange, 200, "{\"totalCrops\":" + total + "}");
                    }
                    return;
                }

                List<CropPrice> crops = new ArrayList<>();
                String sql = "SELECT id, crop_name, category, mandi_name, current_price, msp_price, trend FROM crop_prices ORDER BY id ASC";
                try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                    while (rs.next()) {
                        crops.add(new CropPrice(
                                rs.getLong("id"),
                                rs.getString("crop_name"),
                                rs.getString("category"),
                                rs.getString("mandi_name"),
                                rs.getDouble("current_price"),
                                rs.getDouble("msp_price"),
                                rs.getInt("trend")
                        ));
                    }
                }

                StringBuilder json = new StringBuilder("[");
                for (int i = 0; i < crops.size(); i++) {
                    CropPrice c = crops.get(i);
                    json.append(String.format(
                            Locale.ROOT,
                            "{\"id\":%d,\"cropName\":\"%s\",\"category\":\"%s\",\"mandiName\":\"%s\",\"currentPrice\":%.2f,\"mspPrice\":%.2f,\"trend\":%d}",
                            c.id(),
                            escapeJson(c.cropName()),
                            escapeJson(c.category()),
                            escapeJson(c.mandiName()),
                            c.currentPrice(),
                            c.mspPrice(),
                            c.trend()
                    ));
                    if (i < crops.size() - 1) json.append(",");
                }
                json.append("]");
                sendJson(exchange, 200, json.toString());
            } else if ("POST".equals(method)) {
                String body = readRequestBody(exchange);
                String cropName = extractJsonString(body, "cropName").trim();
                String category = defaultIfEmpty(extractJsonString(body, "category"), "Cereals");
                String mandiName = defaultIfEmpty(extractJsonString(body, "mandiName"), "Local APMC");
                double currentPrice = extractJsonDouble(body, "currentPrice", 0.0);
                double mspPrice = extractJsonDouble(body, "mspPrice", 0.0);
                int trend = (int) extractJsonDouble(body, "trend", 0.0);

                if (cropName.isEmpty() || currentPrice <= 0) {
                    sendJson(exchange, 400, "{\"message\":\"cropName and currentPrice are required\"}");
                    return;
                }

                String upsertSql = """
                        INSERT INTO crop_prices (crop_name, category, mandi_name, current_price, msp_price, trend)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            category = VALUES(category),
                            mandi_name = VALUES(mandi_name),
                            current_price = VALUES(current_price),
                            msp_price = VALUES(msp_price),
                            trend = VALUES(trend)
                        """;
                try (PreparedStatement ps = conn.prepareStatement(upsertSql)) {
                    ps.setString(1, cropName);
                    ps.setString(2, category);
                    ps.setString(3, mandiName);
                    ps.setDouble(4, currentPrice);
                    ps.setDouble(5, mspPrice);
                    ps.setInt(6, trend);
                    ps.executeUpdate();
                }
                sendJson(exchange, 200, "{\"status\":\"saved\",\"cropName\":\"" + escapeJson(cropName) + "\"}");
            } else {
                sendJson(exchange, 405, "{\"message\":\"Method not allowed\"}");
            }
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(exchange, 500, "{\"message\":\"Database error querying crops\"}");
        }
    }

    // ------------------------------------------------------------------------
    // 3. USER PROFILE & LANGUAGE UPDATE HANDLER
    // ------------------------------------------------------------------------
    private static void handleUsers(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) return;

        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        String body = readRequestBody(exchange);

        if (!"PUT".equals(method)) {
            sendJson(exchange, 405, "{\"message\":\"Method not allowed\"}");
            return;
        }

        Matcher langMatcher = Pattern.compile("^/api/users/(\\d+)/language/?$").matcher(path);
        if (langMatcher.matches()) {
            long userId = Long.parseLong(langMatcher.group(1));
            String lang = extractJsonString(body, "language").trim();

            if (lang.isEmpty()) {
                sendJson(exchange, 400, "{\"message\":\"language is required\"}");
                return;
            }

            String updateLangSql = "UPDATE users SET preferred_language = ? WHERE id = ?";
            try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(updateLangSql)) {
                ps.setString(1, lang);
                ps.setLong(2, userId);
                int updated = ps.executeUpdate();
                if (updated == 0) {
                    sendJson(exchange, 404, "{\"message\":\"User not found\"}");
                    return;
                }
                sendJson(exchange, 200, "{\"status\":\"updated\",\"language\":\"" + escapeJson(lang) + "\"}");
                return;
            } catch (SQLException e) {
                e.printStackTrace();
                sendJson(exchange, 500, "{\"message\":\"Failed to update language in MySQL\"}");
                return;
            }
        }

        Matcher profileMatcher = Pattern.compile("^/api/users/(\\d+)/?$").matcher(path);
        if (profileMatcher.matches()) {
            long userId = Long.parseLong(profileMatcher.group(1));
            String fullName = extractJsonString(body, "fullName").trim();
            String district = extractJsonString(body, "district").trim();
            double landArea = extractJsonDouble(body, "landArea", -1.0);
            String soilType = extractJsonString(body, "soilType").trim();
            String preferredLanguage = extractJsonString(body, "preferredLanguage").trim();

            if (fullName.isEmpty() || district.isEmpty() || soilType.isEmpty() || landArea <= 0) {
                sendJson(exchange, 400, "{\"message\":\"fullName, district, positive landArea, and soilType are required\"}");
                return;
            }

            String updateSql = """
                    UPDATE users
                    SET full_name = ?,
                        district = ?,
                        land_area = ?,
                        soil_type = ?,
                        preferred_language = COALESCE(NULLIF(?, ''), preferred_language)
                    WHERE id = ?
                    """;

            String selectSql = "SELECT id, full_name, identifier, state, district, land_area, soil_type, preferred_language, password_hash FROM users WHERE id = ?";

            try (Connection conn = getConnection()) {
                try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
                    updatePs.setString(1, fullName);
                    updatePs.setString(2, district);
                    updatePs.setDouble(3, landArea);
                    updatePs.setString(4, soilType);
                    updatePs.setString(5, preferredLanguage);
                    updatePs.setLong(6, userId);

                    int rows = updatePs.executeUpdate();
                    if (rows == 0) {
                        sendJson(exchange, 404, "{\"message\":\"User not found in database\"}");
                        return;
                    }
                }

                try (PreparedStatement selectPs = conn.prepareStatement(selectSql)) {
                    selectPs.setLong(1, userId);
                    try (ResultSet rs = selectPs.executeQuery()) {
                        if (rs.next()) {
                            User updatedUser = new User(
                                    rs.getLong("id"),
                                    rs.getString("full_name"),
                                    rs.getString("identifier"),
                                    rs.getString("state"),
                                    rs.getString("district"),
                                    rs.getDouble("land_area"),
                                    rs.getString("soil_type"),
                                    rs.getString("preferred_language"),
                                    rs.getString("password_hash")
                            );
                            sendJson(exchange, 200, userToJson(updatedUser));
                            return;
                        }
                    }
                }
            } catch (SQLException e) {
                e.printStackTrace();
                sendJson(exchange, 500, "{\"message\":\"Database error updating farmer profile\"}");
                return;
            }
        }

        sendJson(exchange, 404, "{\"message\":\"Unknown users endpoint\"}");
    }

    // ------------------------------------------------------------------------
    // 4. DISEASE SCANS HISTORY HANDLER
    // ------------------------------------------------------------------------
    private static void handleScans(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) return;

        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);

        try (Connection conn = getConnection()) {
            if ("POST".equals(method)) {
                String body = readRequestBody(exchange);
                long userId = (long) extractJsonDouble(body, "userId", 0.0);
                String cropName = defaultIfEmpty(extractJsonString(body, "cropName"), "Tomato");
                String diseaseName = defaultIfEmpty(extractJsonString(body, "diseaseName"), "Unknown Leaf Condition");
                double confidence = extractJsonDouble(body, "confidence", 90.0);
                double severity = extractJsonDouble(body, "severity", 25.0);
                String district = defaultIfEmpty(extractJsonString(body, "district"), "Pune");
                String captureSource = defaultIfEmpty(extractJsonString(body, "captureSource"), "upload");

                String insertSql = """
                        INSERT INTO disease_scans (user_id, crop_name, disease_name, confidence_percent, severity_percent, district, capture_source)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """;

                try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                    if (userId > 0) {
                        ps.setLong(1, userId);
                    } else {
                        ps.setNull(1, Types.BIGINT);
                    }
                    ps.setString(2, cropName);
                    ps.setString(3, diseaseName);
                    ps.setDouble(4, confidence);
                    ps.setDouble(5, severity);
                    ps.setString(6, district);
                    ps.setString(7, captureSource);
                    ps.executeUpdate();

                    long scanId = 0L;
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) scanId = keys.getLong(1);
                    }

                    sendJson(exchange, 201, "{\"status\":\"logged\",\"id\":" + scanId + "}");
                }
            } else if ("GET".equals(method)) {
                String query = exchange.getRequestURI().getQuery();
                long filterUserId = 0L;
                if (query != null && query.startsWith("userId=")) {
                    try {
                        filterUserId = Long.parseLong(query.substring("userId=".length()).split("&")[0]);
                    } catch (NumberFormatException ignored) {}
                }

                String selectSql = filterUserId > 0
                        ? "SELECT id, crop_name, disease_name, confidence_percent, severity_percent, district, capture_source, scanned_at FROM disease_scans WHERE user_id = ? ORDER BY scanned_at DESC LIMIT 20"
                        : "SELECT id, crop_name, disease_name, confidence_percent, severity_percent, district, capture_source, scanned_at FROM disease_scans ORDER BY scanned_at DESC LIMIT 20";

                try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                    if (filterUserId > 0) ps.setLong(1, filterUserId);
                    try (ResultSet rs = ps.executeQuery()) {
                        StringBuilder json = new StringBuilder("[");
                        boolean first = true;
                        while (rs.next()) {
                            if (!first) json.append(",");
                            first = false;
                            json.append(String.format(
                                    Locale.ROOT,
                                    "{\"id\":%d,\"cropName\":\"%s\",\"diseaseName\":\"%s\",\"confidence\":%.1f,\"severity\":%.1f,\"district\":\"%s\",\"captureSource\":\"%s\",\"scannedAt\":\"%s\"}",
                                    rs.getLong("id"),
                                    escapeJson(rs.getString("crop_name")),
                                    escapeJson(rs.getString("disease_name")),
                                    rs.getDouble("confidence_percent"),
                                    rs.getDouble("severity_percent"),
                                    escapeJson(rs.getString("district")),
                                    escapeJson(rs.getString("capture_source")),
                                    escapeJson(String.valueOf(rs.getTimestamp("scanned_at")))
                            ));
                        }
                        json.append("]");
                        sendJson(exchange, 200, json.toString());
                    }
                }
            } else {
                sendJson(exchange, 405, "{\"message\":\"Method not allowed\"}");
            }
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(exchange, 500, "{\"message\":\"Database error handling disease scans\"}");
        }
    }

    // ------------------------------------------------------------------------
    // UTILITIES
    // ------------------------------------------------------------------------
    private static boolean handleCorsPreflight(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type, Authorization");

        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return true;
        }
        return false;
    }

    private static String readRequestBody(HttpExchange exchange) throws IOException {
        try (var is = exchange.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String jsonBody) throws IOException {
        byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(statusCode, payload.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(payload);
        }
    }

    private static String userToJson(User u) {
        return String.format(
                Locale.ROOT,
                "{\"id\":%d,\"token\":\"agro-%s\",\"fullName\":\"%s\",\"identifier\":\"%s\",\"state\":\"%s\",\"district\":\"%s\",\"landArea\":%.2f,\"soilType\":\"%s\",\"preferredLanguage\":\"%s\"}",
                u.id(),
                UUID.randomUUID(),
                escapeJson(u.fullName()),
                escapeJson(u.identifier()),
                escapeJson(u.state()),
                escapeJson(u.district()),
                u.landArea(),
                escapeJson(u.soilType()),
                escapeJson(u.preferredLanguage())
        );
    }

    private static String extractJsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    private static double extractJsonDouble(String json, String key, double fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?[0-9.]+)").matcher(json);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String defaultIfEmpty(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    private static String escapeJson(String text) {
        return text == null ? "" : text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String sha256(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            return raw;
        }
    }
}