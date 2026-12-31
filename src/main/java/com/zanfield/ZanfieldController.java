package com.zanfield;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/zanfield")
@CrossOrigin(origins = "*")
public class ZanfieldController {

    private final JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private static final Pattern PHONE = Pattern.compile("^(0[67]\\d{8}|255[67]\\d{8})$");
    private static final Pattern SCREENSHOT =
            Pattern.compile("^data:image/(png|jpeg|jpg|webp);base64,[A-Za-z0-9+/=\\s]+$");

    public ZanfieldController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void createTables() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS zanfield_users (" +
                "id BIGSERIAL PRIMARY KEY, name VARCHAR(200) NOT NULL," +
                "phone VARCHAR(30) UNIQUE NOT NULL, password VARCHAR(200) NOT NULL," +
                "role VARCHAR(20) NOT NULL DEFAULT 'CUSTOMER'," +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS zanfield_sessions (" +
                "token VARCHAR(100) PRIMARY KEY, user_id BIGINT NOT NULL," +
                "expires_at TIMESTAMP NOT NULL, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS zanfield_login_attempts (" +
                "phone VARCHAR(30) PRIMARY KEY, attempts INT DEFAULT 0," +
                "locked_until TIMESTAMP)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS zanfield_orders (" +
                "id BIGSERIAL PRIMARY KEY, user_id BIGINT," +
                "name VARCHAR(200) NOT NULL, phone VARCHAR(30) NOT NULL," +
                "address VARCHAR(500) NOT NULL, note VARCHAR(1000)," +
                "items TEXT NOT NULL, total BIGINT NOT NULL," +
                "status VARCHAR(30) DEFAULT 'MPYA', payment_screenshot TEXT," +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
        jdbc.execute("ALTER TABLE zanfield_orders ADD COLUMN IF NOT EXISTS user_id BIGINT");
        jdbc.execute("ALTER TABLE zanfield_orders ADD COLUMN IF NOT EXISTS status VARCHAR(30) DEFAULT 'MPYA'");
        jdbc.execute("ALTER TABLE zanfield_orders ADD COLUMN IF NOT EXISTS payment_screenshot TEXT");
        jdbc.execute("CREATE TABLE IF NOT EXISTS zanfield_products (" +
                "id BIGSERIAL PRIMARY KEY, name VARCHAR(200) NOT NULL," +
                "category VARCHAR(100) NOT NULL DEFAULT 'Bidhaa'," +
                "price BIGINT NOT NULL, old_price BIGINT DEFAULT 0," +
                "stock INT DEFAULT 100, icon VARCHAR(20) DEFAULT '🛒'," +
                "image TEXT, description TEXT, active BOOLEAN DEFAULT TRUE," +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");

        Integer ownerCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM zanfield_users WHERE phone = '0712085115'", Integer.class);
        if (ownerCount == null || ownerCount == 0) {
            jdbc.update("INSERT INTO zanfield_users(name, phone, password, role) VALUES (?,?,?,?)",
                    "Mmiliki ZANFIELD", "0712085115", encoder.encode("1234"), "OWNER");
        }

        Integer productCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM zanfield_products", Integer.class);
        if (productCount != null && productCount == 0) {
            Object[][] seed = {
                {"Mbuzi 140,000 - 160,000", "Mbuzi", 140000, "🐐", "https://images.unsplash.com/photo-1524024973431-2ad916746881?w=900"},
                {"Mbuzi 170,000 - 200,000", "Mbuzi", 170000, "🐐", "https://images.unsplash.com/photo-1524024973431-2ad916746881?w=900"},
                {"Mbuzi 210,000 - 250,000", "Mbuzi", 210000, "🐐", "https://images.unsplash.com/photo-1524024973431-2ad916746881?w=900"},
                {"Mbuzi 260,000 - 300,000", "Mbuzi", 260000, "🐐", "https://images.unsplash.com/photo-1524024973431-2ad916746881?w=900"},
                {"Mayai", "Mayai", 15000, "🥚", "https://images.unsplash.com/photo-1582722872445-44dc5f7e3c8f?w=900"},
                {"Maziwa lita 1.5", "Maziwa", 4000, "🥛", "https://images.unsplash.com/photo-1550583724-b2692b85b150?w=900"},
                {"Maziwa lita 5", "Maziwa", 13000, "🥛", "https://images.unsplash.com/photo-1550583724-b2692b85b150?w=900"},
                {"Kuku 15,000", "Kuku", 15000, "🐔", "https://images.unsplash.com/photo-1548550023-2bdb3c5beed7?w=900"},
                {"Kuku 20,000", "Kuku", 20000, "🐔", "https://images.unsplash.com/photo-1548550023-2bdb3c5beed7?w=900"},
                {"Kuku 25,000", "Kuku", 25000, "🐔", "https://images.unsplash.com/photo-1548550023-2bdb3c5beed7?w=900"},
                {"Kuku 30,000", "Kuku", 30000, "🐔", "https://images.unsplash.com/photo-1548550023-2bdb3c5beed7?w=900"},
                {"Kuchi 50,000", "Kuchi", 50000, "🦃", "https://images.unsplash.com/photo-1569127959161-2b1297b2d9a6?w=900"},
                {"Kuchi 80,000", "Kuchi", 80000, "🦃", "https://images.unsplash.com/photo-1569127959161-2b1297b2d9a6?w=900"},
                {"Kuchi 100,000", "Kuchi", 100000, "🦃", "https://images.unsplash.com/photo-1569127959161-2b1297b2d9a6?w=900"}
            };
            for (Object[] p : seed) {
                jdbc.update("INSERT INTO zanfield_products(name, category, price, icon, image) VALUES (?,?,?,?,?)",
                        p[0], p[1], p[2], p[3], p[4]);
            }
        }
    }

    private String cleanPhone(String phone) {
        if (phone == null) return "";
        String p = phone.replaceAll("[\\s\\-()]", "").replace("+", "");
        if (p.startsWith("255")) p = "0" + p.substring(3);
        return p;
    }

    private boolean validPhone(String phone) {
        return PHONE.matcher(cleanPhone(phone)).matches();
    }

    private String cleanText(Object value, int max) {
        String s = String.valueOf(value == null ? "" : value).trim()
                .replaceAll("[<>]", "");
        return s.length() > max ? s.substring(0, max) : s;
    }

    private long toLong(Object value) {
        try { return Long.parseLong(String.valueOf(value)); }
        catch (Exception e) { return 0; }
    }

    private int toInt(Object value) {
        try { return Integer.parseInt(String.valueOf(value)); }
        catch (Exception e) { return 0; }
    }

    private Map<String, Object> currentUser(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) return null;
        String token = auth.substring(7).trim();
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT u.id, u.name, u.phone, u.role FROM zanfield_sessions s " +
                "JOIN zanfield_users u ON u.id = s.user_id " +
                "WHERE s.token = ? AND s.expires_at > CURRENT_TIMESTAMP", token);
        return list.isEmpty() ? null : list.get(0);
    }

    private boolean isStaff(Map<String, Object> user) {
        return user != null && ("OWNER".equals(user.get("role")) || "SELLER".equals(user.get("role")));
    }

    private boolean isOwner(Map<String, Object> user) {
        return user != null && "OWNER".equals(user.get("role"));
    }

    private Map<String, Object> makeSession(Map<String, Object> user) {
        String token = UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO zanfield_sessions(token, user_id, expires_at) VALUES (?,?,?)",
                token, user.get("id"), LocalDateTime.now().plusDays(7));
        Map<String, Object> result = new HashMap<>();
        result.put("id", user.get("id"));
        result.put("name", user.get("name"));
        result.put("phone", user.get("phone"));
        result.put("role", user.get("role"));
        result.put("token", token);
        return result;
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody Map<String, Object> body) {
        String name = cleanText(body.get("name"), 100);
        String phone = cleanPhone(String.valueOf(body.getOrDefault("phone", "")));
        String password = String.valueOf(body.getOrDefault("password", ""));
        if (name.length() < 3) return Map.of("error", "Weka jina kamili, herufi 3 au zaidi");
        if (!validPhone(phone)) return Map.of("error", "Namba ya simu si sahihi, mfano 0712345678");
        if (password.length() < 6) return Map.of("error", "Password iwe herufi 6 au zaidi");
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM zanfield_users WHERE phone = ?", Integer.class, phone);
        if (count != null && count > 0) return Map.of("error", "Namba hii tayari imesajiliwa, ingia");
        List<Map<String, Object>> inserted = jdbc.queryForList(
                "INSERT INTO zanfield_users(name, phone, password, role) VALUES (?,?,?,'CUSTOMER') " +
                "RETURNING id, name, phone, role",
                name, phone, encoder.encode(password));
        return makeSession(inserted.get(0));
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body) {
        String phone = cleanPhone(String.valueOf(body.getOrDefault("phone", "")));
        String password = String.valueOf(body.getOrDefault("password", ""));
        if (!validPhone(phone) || password.isEmpty()) {
            return Map.of("error", "Weka namba sahihi na password");
        }
        List<Map<String, Object>> attempts = jdbc.queryForList(
                "SELECT attempts, locked_until FROM zanfield_login_attempts WHERE phone = ?", phone);
        if (!attempts.isEmpty() && attempts.get(0).get("locked_until") != null) {
            LocalDateTime lockedUntil = ((java.sql.Timestamp) attempts.get(0).get("locked_until")).toLocalDateTime();
            if (lockedUntil.isAfter(LocalDateTime.now())) {
                return Map.of("error", "Akaunti imefungwa kwa muda, jaribu tena baada ya dakika 15");
            }
        }
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT id, name, phone, role, password FROM zanfield_users WHERE phone = ?", phone);
        boolean ok = !list.isEmpty() && encoder.matches(password, String.valueOf(list.get(0).get("password")));
        if (!ok) {
            jdbc.update("INSERT INTO zanfield_login_attempts(phone, attempts) VALUES (?,1) " +
                    "ON CONFLICT (phone) DO UPDATE SET attempts = zanfield_login_attempts.attempts + 1", phone);
            Integer count = jdbc.queryForObject(
                    "SELECT attempts FROM zanfield_login_attempts WHERE phone = ?", Integer.class, phone);
            if (count != null && count >= 5) {
                jdbc.update("UPDATE zanfield_login_attempts SET locked_until = ?, attempts = 0 WHERE phone = ?",
                        LocalDateTime.now().plusMinutes(15), phone);
                return Map.of("error", "Umekosea mara 5, akaunti imefungwa dakika 15");
            }
            return Map.of("error", "Namba au password si sahihi");
        }
        jdbc.update("DELETE FROM zanfield_login_attempts WHERE phone = ?", phone);
        return makeSession(list.get(0));
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            jdbc.update("DELETE FROM zanfield_sessions WHERE token = ?", auth.substring(7).trim());
        }
        return Map.of("message", "Umetoka");
    }

    @PostMapping("/change-password")
    public Map<String, Object> changePassword(@RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> user = currentUser(request);
        if (user == null) return Map.of("error", "Ingia kwanza");
        String oldPassword = String.valueOf(body.getOrDefault("oldPassword", ""));
        String newPassword = String.valueOf(body.getOrDefault("newPassword", ""));
        if (newPassword.length() < 6) return Map.of("error", "Password mpya iwe herufi 6 au zaidi");
        String stored = jdbc.queryForObject(
                "SELECT password FROM zanfield_users WHERE id = ?", String.class, user.get("id"));
        if (!encoder.matches(oldPassword, stored)) return Map.of("error", "Password ya zamani si sahihi");
        jdbc.update("UPDATE zanfield_users SET password = ? WHERE id = ?",
                encoder.encode(newPassword), user.get("id"));
        return Map.of("message", "Password imebadilishwa");
    }

    @PostMapping("/users")
    public Map<String, Object> createUser(@RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        if (!isOwner(currentUser(request))) return Map.of("error", "Mmiliki tu anaweza kuongeza mtumiaji");
        String name = cleanText(body.get("name"), 100);
        String phone = cleanPhone(String.valueOf(body.getOrDefault("phone", "")));
        String password = String.valueOf(body.getOrDefault("password", ""));
        String role = String.valueOf(body.getOrDefault("role", "SELLER")).trim();
        if (!List.of("SELLER", "OWNER", "CUSTOMER").contains(role)) role = "SELLER";
        if (name.length() < 3) return Map.of("error", "Weka jina kamili");
        if (!validPhone(phone)) return Map.of("error", "Namba ya simu si sahihi");
        if (password.length() < 6) return Map.of("error", "Password iwe herufi 6 au zaidi");
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM zanfield_users WHERE phone = ?", Integer.class, phone);
        if (count != null && count > 0) return Map.of("error", "Namba hii tayari ipo");
        jdbc.update("INSERT INTO zanfield_users(name, phone, password, role) VALUES (?,?,?,?)",
                name, phone, encoder.encode(password), role);
        return Map.of("message", "Ameongezwa vizuri");
    }

    @GetMapping("/users")
    public Object getUsers(HttpServletRequest request) {
        if (!isOwner(currentUser(request))) return Map.of("error", "Mmiliki tu anaweza kuona watumiaji");
        return jdbc.queryForList("SELECT id, name, phone, role, created_at FROM zanfield_users ORDER BY id DESC");
    }

    @DeleteMapping("/users/{id}")
    public Map<String, Object> deleteUser(@PathVariable long id, HttpServletRequest request) {
        if (!isOwner(currentUser(request))) return Map.of("error", "Mmiliki tu anaweza kufuta mtumiaji");
        jdbc.update("DELETE FROM zanfield_sessions WHERE user_id = ?", id);
        jdbc.update("DELETE FROM zanfield_users WHERE id = ? AND phone <> '0712085115'", id);
        return Map.of("message", "Mtumiaji amefutwa");
    }

    @GetMapping("/products")
    public Object getProducts() {
        return jdbc.queryForList(
                "SELECT id, name, category, price, old_price, stock, icon, image, description " +
                "FROM zanfield_products WHERE active = TRUE ORDER BY category, price");
    }

    private Map<String, Object> validateProduct(Map<String, Object> body) {
        String name = cleanText(body.get("name"), 150);
        String category = cleanText(body.getOrDefault("category", "Bidhaa"), 80);
        String icon = cleanText(body.getOrDefault("icon", "🛒"), 10);
        String image = cleanText(body.getOrDefault("image", ""), 1000);
        String description = cleanText(body.getOrDefault("description", ""), 500);
        long price = toLong(body.getOrDefault("price", "0"));
        long oldPrice = toLong(body.getOrDefault("oldPrice", "0"));
        int stock = toInt(body.getOrDefault("stock", "0"));
        if (name.length() < 2) return Map.of("error", "Weka jina la bidhaa");
        if (price <= 0 || price > 100000000) return Map.of("error", "Bei si sahihi");
        if (oldPrice < 0 || stock < 0 || stock > 100000) return Map.of("error", "Bei ya zamani au stock si sahihi");
        if (!image.isEmpty() && !image.startsWith("https://")) {
            return Map.of("error", "Link ya picha ianze na https://");
        }
        Map<String, Object> p = new HashMap<>();
        p.put("name", name); p.put("category", category.isEmpty() ? "Bidhaa" : category);
        p.put("icon", icon.isEmpty() ? "🛒" : icon); p.put("image", image);
        p.put("description", description); p.put("price", price);
        p.put("oldPrice", oldPrice); p.put("stock", stock);
        return p;
    }

    @PostMapping("/products")
    public Map<String, Object> createProduct(@RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        if (!isStaff(currentUser(request))) return Map.of("error", "Huna ruhusa");
        Map<String, Object> p = validateProduct(body);
        if (p.containsKey("error")) return p;
        jdbc.update("INSERT INTO zanfield_products(name, category, price, old_price, stock, icon, image, description) VALUES (?,?,?,?,?,?,?,?)",
                p.get("name"), p.get("category"), p.get("price"), p.get("oldPrice"),
                p.get("stock"), p.get("icon"), p.get("image"), p.get("description"));
        return Map.of("message", "Bidhaa imeongezwa");
    }

    @PutMapping("/products/{id}")
    public Map<String, Object> updateProduct(@PathVariable long id,
            @RequestBody Map<String, Object> body, HttpServletRequest request) {
        if (!isStaff(currentUser(request))) return Map.of("error", "Huna ruhusa");
        Map<String, Object> p = validateProduct(body);
        if (p.containsKey("error")) return p;
        jdbc.update("UPDATE zanfield_products SET name=?, category=?, price=?, old_price=?, stock=?, icon=?, image=?, description=? WHERE id=?",
                p.get("name"), p.get("category"), p.get("price"), p.get("oldPrice"),
                p.get("stock"), p.get("icon"), p.get("image"), p.get("description"), id);
        return Map.of("message", "Bidhaa imebadilishwa");
    }

    @DeleteMapping("/products/{id}")
    public Map<String, Object> deleteProduct(@PathVariable long id, HttpServletRequest request) {
        if (!isOwner(currentUser(request))) return Map.of("error", "Mmiliki tu anaweza kufuta bidhaa");
        jdbc.update("UPDATE zanfield_products SET active = FALSE WHERE id = ?", id);
        return Map.of("message", "Bidhaa imefutwa");
    }

    @Transactional
    @PostMapping("/orders")
    public Map<String, Object> createOrder(@RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        Map<String, Object> user = currentUser(request);
        String name = cleanText(body.get("name"), 100);
        String phone = cleanPhone(String.valueOf(body.getOrDefault("phone", "")));
        String address = cleanText(body.get("address"), 300);
        String note = cleanText(body.getOrDefault("note", ""), 500);
        String screenshot = String.valueOf(body.getOrDefault("paymentScreenshot", "")).trim();
        if (name.length() < 3) return Map.of("error", "Weka jina kamili");
        if (!validPhone(phone)) return Map.of("error", "Namba ya simu si sahihi");
        if (address.length() < 3) return Map.of("error", "Weka mahali pa kufikishiwa");
        if (screenshot.isEmpty()) return Map.of("error", "Pakia screenshot ya malipo kwanza");
        if (screenshot.length() > 3000000 || !SCREENSHOT.matcher(screenshot).matches()) {
            return Map.of("error", "Screenshot si sahihi au ni kubwa sana");
        }
        Object rawItems = body.get("items");
        if (!(rawItems instanceof List) || ((List<?>) rawItems).isEmpty()) {
            return Map.of("error", "Chagua bidhaa kwanza");
        }
        List<?> requested = (List<?>) rawItems;
        if (requested.size() > 50) return Map.of("error", "Bidhaa ni nyingi sana");
        long total = 0;
        List<String> lines = new ArrayList<>();
        for (Object raw : requested) {
            if (!(raw instanceof Map)) return Map.of("error", "Bidhaa si sahihi");
            Map<?, ?> item = (Map<?, ?>) raw;
            long productId = toLong(item.get("productId"));
            int qty = toInt(item.get("qty"));
            if (qty < 1 || qty > 100) return Map.of("error", "Idadi ya bidhaa si sahihi");
            List<Map<String, Object>> found = jdbc.queryForList(
                    "SELECT id, name, price, stock FROM zanfield_products " +
                    "WHERE id = ? AND active = TRUE FOR UPDATE", productId);
            if (found.isEmpty()) return Map.of("error", "Bidhaa haipo");
            Map<String, Object> product = found.get(0);
            int stock = toInt(product.get("stock"));
            if (stock < qty) {
                return Map.of("error", product.get("name") + " imebaki " + stock + " tu");
            }
            long price = toLong(product.get("price"));
            total += price * qty;
            lines.add(product.get("name") + " × " + qty + " = Tsh " + String.format("%,d", price * qty));
            jdbc.update("UPDATE zanfield_products SET stock = stock - ? WHERE id = ?", qty, productId);
        }
        List<Map<String, Object>> inserted = jdbc.queryForList(
                "INSERT INTO zanfield_orders(user_id, name, phone, address, note, items, total, payment_screenshot) " +
                "VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                user == null ? null : user.get("id"), name, phone, address, note,
                String.join("\n", lines), total, screenshot);
        Map<String, Object> result = new HashMap<>();
        result.put("message", "Order imepokelewa");
        result.put("orderId", inserted.get(0).get("id"));
        result.put("total", total);
        result.put("items", String.join("\n", lines));
        return result;
    }

    @GetMapping("/orders")
    public Object getOrders(HttpServletRequest request) {
        Map<String, Object> user = currentUser(request);
        if (user == null) return Map.of("error", "Ingia kwanza");
        String select = "SELECT id, name, phone, address, note, items, total, status, payment_screenshot, created_at FROM zanfield_orders ";
        if (isStaff(user)) {
            return jdbc.queryForList(select + "ORDER BY id DESC");
        }
        return jdbc.queryForList(select + "WHERE user_id = ? OR phone = ? ORDER BY id DESC",
                user.get("id"), user.get("phone"));
    }

    @GetMapping("/reports")
    public Object getReport(HttpServletRequest request) {
        Map<String, Object> user = currentUser(request);
        if (user == null) return Map.of("error", "Ingia kwanza");
        String where = isStaff(user) ? "" : "WHERE user_id = ? OR phone = ?";
        Object[] args = isStaff(user) ? new Object[]{} : new Object[]{user.get("id"), user.get("phone")};
        Map<String, Object> report = new HashMap<>();
        report.put("summary", jdbc.queryForList(
                "SELECT COUNT(*) AS orders, COALESCE(SUM(total),0) AS total, " +
                "COALESCE(AVG(total),0) AS average FROM zanfield_orders " + where, args));
        report.put("byStatus", jdbc.queryForList(
                "SELECT status, COUNT(*) AS orders, COALESCE(SUM(total),0) AS total " +
                "FROM zanfield_orders " + where + " GROUP BY status ORDER BY total DESC", args));
        report.put("byDay", jdbc.queryForList(
                "SELECT DATE(created_at) AS day, COUNT(*) AS orders, COALESCE(SUM(total),0) AS total " +
                "FROM zanfield_orders " + where + " GROUP BY DATE(created_at) ORDER BY day DESC LIMIT 30", args));
        return report;
    }

    @PutMapping("/orders/{id}/status")
    public Map<String, Object> updateStatus(@PathVariable long id,
            @RequestBody Map<String, Object> body, HttpServletRequest request) {
        if (!isStaff(currentUser(request))) return Map.of("error", "Huna ruhusa");
        String status = String.valueOf(body.getOrDefault("status", "MPYA")).trim();
        if (!List.of("MPYA", "IMELIPWA", "INASAFIRISHWA", "IMEFIKA", "IMEFUTWA").contains(status)) {
            return Map.of("error", "Status si sahihi");
        }
        jdbc.update("UPDATE zanfield_orders SET status = ? WHERE id = ?", status, id);
        return Map.of("message", "Status imebadilishwa");
    }

    @DeleteMapping("/orders/{id}")
    public Map<String, Object> deleteOrder(@PathVariable long id, HttpServletRequest request) {
        if (!isOwner(currentUser(request))) return Map.of("error", "Mmiliki tu anaweza kufuta order");
        jdbc.update("DELETE FROM zanfield_orders WHERE id = ?", id);
        return Map.of("message", "Order imefutwa");
    }

    @DeleteMapping("/orders")
    public Map<String, Object> deleteAllOrders(HttpServletRequest request) {
        if (!isOwner(currentUser(request))) return Map.of("error", "Mmiliki tu anaweza kufuta order zote");
        jdbc.update("DELETE FROM zanfield_orders");
        return Map.of("message", "Order zote zimefutwa");
    }
}
