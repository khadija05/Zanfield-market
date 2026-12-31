package com.zanfield;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Date;
import java.util.*;

@RestController
@RequestMapping("/api/zanfield")
@CrossOrigin(origins = "*")
public class ZanfieldController {

    private final JdbcTemplate jdbc;
    @Value("${SYSTEM_OWNER_PHONE:}") private String systemOwnerPhone;
    @Value("${SYSTEM_OWNER_PASSWORD:}") private String systemOwnerPassword;
    @Value("${SYSTEM_OWNER_NAME:Mmiliki wa Mfumo}") private String systemOwnerName;

    public ZanfieldController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @PostConstruct
    public void init() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS users (id SERIAL PRIMARY KEY, name TEXT NOT NULL, phone TEXT UNIQUE NOT NULL, password_hash TEXT NOT NULL, role TEXT NOT NULL DEFAULT 'CUSTOMER', is_blocked BOOLEAN NOT NULL DEFAULT FALSE, last_seen TIMESTAMP, created_at TIMESTAMP DEFAULT NOW())");
        jdbc.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS is_blocked BOOLEAN NOT NULL DEFAULT FALSE");
        jdbc.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS last_seen TIMESTAMP");
        jdbc.execute("CREATE TABLE IF NOT EXISTS sessions (token TEXT PRIMARY KEY, user_id INT NOT NULL REFERENCES users(id) ON DELETE CASCADE, created_at TIMESTAMP DEFAULT NOW())");
        jdbc.execute("CREATE TABLE IF NOT EXISTS products (id SERIAL PRIMARY KEY, name TEXT NOT NULL, category TEXT NOT NULL, price NUMERIC NOT NULL, old_price NUMERIC DEFAULT 0, stock INT NOT NULL DEFAULT 0, icon TEXT DEFAULT '🛒', image TEXT DEFAULT '', description TEXT DEFAULT '')");
        jdbc.execute("CREATE TABLE IF NOT EXISTS orders (id SERIAL PRIMARY KEY, user_id INT REFERENCES users(id), name TEXT NOT NULL, phone TEXT NOT NULL, address TEXT NOT NULL, note TEXT DEFAULT '', items TEXT NOT NULL, total NUMERIC NOT NULL, status TEXT NOT NULL DEFAULT 'MPYA', payment_screenshot TEXT DEFAULT '', created_at TIMESTAMP DEFAULT NOW())");
        jdbc.execute("CREATE TABLE IF NOT EXISTS order_status_history (id SERIAL PRIMARY KEY, order_id INT NOT NULL REFERENCES orders(id) ON DELETE CASCADE, status TEXT NOT NULL, created_at TIMESTAMP DEFAULT NOW())");
        jdbc.execute("CREATE TABLE IF NOT EXISTS system_settings (id INT PRIMARY KEY, locked BOOLEAN NOT NULL DEFAULT FALSE, lock_message TEXT, payment_due DATE)");
        jdbc.update("INSERT INTO system_settings (id, locked, lock_message) VALUES (1, FALSE, ?) ON CONFLICT (id) DO NOTHING",
            "Mfumo umefungwa kwa muda. Tafadhali lipa ada ya mfumo ili uendelee kutumia.");
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM products", Integer.class);
        if (count == null || count == 0) {
            seed("Mbuzi","Mbuzi",180000,200000,20,"🐐","https://images.unsplash.com/photo-1524024973431-2ad916746881?w=800","Mbuzi mwenye afya nzuri");
            seed("Mayai Trei 1","Mayai",12000,15000,50,"🥚","https://images.unsplash.com/photo-1582722872445-44dc5f7e3c8f?w=800","Mayai fresh trei moja");
            seed("Maziwa Lita 1","Maziwa",2500,3000,100,"🥛","https://images.unsplash.com/photo-1550583724-b2692b85b150?w=800","Maziwa fresh lita moja");
            seed("Kuku","Kuku",25000,30000,30,"🐔","https://images.unsplash.com/photo-1548550023-2bdb3c5beed7?w=800","Kuku wa kienyeji");
            seed("Kuchi","Kuchi",45000,50000,15,"🦃","https://images.unsplash.com/photo-1569127959161-2b1297b2d9a6?w=800","Kuchi mkubwa");
        }
        if (!systemOwnerPhone.isBlank() && !systemOwnerPassword.isBlank()) {
            String phone = normalizePhone(systemOwnerPhone);
            if (jdbc.queryForList("SELECT id FROM users WHERE phone=?", phone).isEmpty()) {
                jdbc.update("INSERT INTO users (name, phone, password_hash, role) VALUES (?,?,?,'SYSTEM_OWNER')",
                    systemOwnerName, phone, hashPassword(systemOwnerPassword));
            } else {
                jdbc.update("UPDATE users SET role='SYSTEM_OWNER', is_blocked=FALSE WHERE phone=?", phone);
            }
        }
    }

    private void seed(String n,String c,long p,long o,int s,String i,String img,String d){
        jdbc.update("INSERT INTO products (name,category,price,old_price,stock,icon,image,description) VALUES (?,?,?,?,?,?,?,?)",n,c,p,o,s,i,img,d);
    }
    private Map<String,Object> error(String m){ return Map.of("error",m); }
    private String str(Map<String,Object> b,String k){ Object v=b==null?null:b.get(k); return v==null?"":v.toString().trim(); }
    private long num(Map<String,Object> b,String k){
        try{ Object v=b==null?null:b.get(k); return v==null?0:(long)Double.parseDouble(v.toString()); }
        catch(Exception e){ return 0; }
    }
    private String normalizePhone(String phone){
        String p=phone==null?"":phone.replaceAll("[\\s-]","");
        if(p.startsWith("+255")) p="0"+p.substring(4);
        else if(p.startsWith("255")) p="0"+p.substring(3);
        return p;
    }
    private boolean validPhone(String p){ return normalizePhone(p).matches("0[67]\\d{8}"); }
    private String hashPassword(String password){
        byte[] salt=new byte[16]; new SecureRandom().nextBytes(salt);
        String s=HexFormat.of().formatHex(salt); return s+":"+sha256(s+password);
    }
    private boolean checkPassword(String password,String stored){
        if(stored==null||!stored.contains(":")) return false;
        String[] p=stored.split(":",2); return sha256(p[0]+password).equals(p[1]);
    }
    private String sha256(String text){
        try{ return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch(Exception e){ throw new RuntimeException(e); }
    }
    private boolean isImageData(String v){
        String prefix="data:"+"image/";
        return v!=null && v.startsWith(prefix) && v.contains(";base64,");
    }
    private Map<String,Object> requireUser(String auth){
        if(auth==null||!auth.startsWith("Bearer ")) return null;
        var rows=jdbc.queryForList("SELECT u.id,u.name,u.phone,u.role,u.is_blocked FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token=?",auth.substring(7).trim());
        if(rows.isEmpty()) return null;
        var user=rows.get(0);
        if(Boolean.TRUE.equals(user.get("is_blocked"))){
            jdbc.update("DELETE FROM sessions WHERE user_id=?",user.get("id")); return null;
        }
        jdbc.update("UPDATE users SET last_seen=NOW() WHERE id=? AND (last_seen IS NULL OR last_seen < NOW() - INTERVAL '20 seconds')",user.get("id"));
        return user;
    }
    private boolean isSystemOwner(Map<String,Object> u){ return u!=null&&"SYSTEM_OWNER".equals(u.get("role")); }
    private boolean isStaff(Map<String,Object> u){ return u!=null&&List.of("OWNER","SELLER","SYSTEM_OWNER").contains(u.get("role")); }
    private boolean isOwner(Map<String,Object> u){ return u!=null&&List.of("OWNER","SYSTEM_OWNER").contains(u.get("role")); }
    private boolean systemLocked(){
        Boolean l=jdbc.queryForObject("SELECT locked FROM system_settings WHERE id=1",Boolean.class);
        return Boolean.TRUE.equals(l);
    }
    private boolean blockedByLock(Map<String,Object> u){ return systemLocked()&&!isSystemOwner(u); }
    private Map<String,Object> loginResponse(Map<String,Object> user){
        String token=UUID.randomUUID().toString()+UUID.randomUUID();
        jdbc.update("INSERT INTO sessions (token,user_id) VALUES (?,?)",token,user.get("id"));
        jdbc.update("UPDATE users SET last_seen=NOW() WHERE id=?",user.get("id"));
        Map<String,Object> out=new HashMap<>();
        out.put("id",user.get("id")); out.put("name",user.get("name"));
        out.put("phone",user.get("phone")); out.put("role",user.get("role")); out.put("token",token);
        return out;
    }

    @GetMapping("/system-status")
    public Map<String,Object> systemStatus(){
        var row=jdbc.queryForMap("SELECT locked,lock_message,payment_due FROM system_settings WHERE id=1");
        Map<String,Object> out=new HashMap<>();
        out.put("locked",row.get("locked"));
        out.put("message",row.get("lock_message")==null?"":row.get("lock_message"));
        out.put("paymentDue",row.get("payment_due")==null?"":row.get("payment_due").toString());
        return out;
    }

    @PutMapping("/system-lock")
    public Map<String,Object> systemLock(@RequestHeader(value="Authorization",required=false) String auth,
                                         @RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(!isSystemOwner(user)) return error("Huna ruhusa, hii ni ya mmiliki wa mfumo tu");
        boolean locked=Boolean.TRUE.equals(body.get("locked"));
        String message=str(body,"message");
        if(message.isBlank()) message="Mfumo umefungwa kwa muda. Tafadhali lipa ada ya mfumo ili uendelee kutumia.";
        String due=str(body,"paymentDue");
        jdbc.update("UPDATE system_settings SET locked=?,lock_message=?,payment_due=? WHERE id=1",
            locked,message,due.isBlank()?null:Date.valueOf(due));
        if(locked) jdbc.update("DELETE FROM sessions WHERE user_id IN (SELECT id FROM users WHERE role<>'SYSTEM_OWNER')");
        return Map.of("message",locked?"Mfumo umefungwa 🔒":"Mfumo umefunguliwa 🔓");
    }

    @PostMapping("/register")
    public Map<String,Object> register(@RequestBody Map<String,Object> body){
        if(systemLocked()) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        String name=str(body,"name"), phone=normalizePhone(str(body,"phone")), password=str(body,"password");
        if(name.length()<3) return error("Weka jina kamili");
        if(!validPhone(phone)) return error("Namba ya simu si sahihi");
        if(password.length()<6) return error("Password iwe herufi 6 au zaidi");
        if(!jdbc.queryForList("SELECT id FROM users WHERE phone=?",phone).isEmpty())
            return error("Namba hii tayari imesajiliwa, ingia tu");
        jdbc.update("INSERT INTO users (name,phone,password_hash,role) VALUES (?,?,?,'CUSTOMER')",name,phone,hashPassword(password));
        return loginResponse(jdbc.queryForMap("SELECT id,name,phone,role FROM users WHERE phone=?",phone));
    }

    @PostMapping("/login")
    public Map<String,Object> login(@RequestBody Map<String,Object> body){
        String phone=normalizePhone(str(body,"phone")), password=str(body,"password");
        var rows=jdbc.queryForList("SELECT id,name,phone,role,password_hash,is_blocked FROM users WHERE phone=?",phone);
        if(rows.isEmpty()||!checkPassword(password,String.valueOf(rows.get(0).get("password_hash"))))
            return error("Namba ya simu au password si sahihi");
        var user=rows.get(0);
        if(Boolean.TRUE.equals(user.get("is_blocked")))
            return error("Akaunti yako imezuiwa. Wasiliana na mmiliki wa mfumo 0778 709 707");
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        return loginResponse(user);
    }

    @PostMapping("/logout")
    public Map<String,Object> logout(@RequestHeader(value="Authorization",required=false) String auth){
        var user=requireUser(auth);
        if(user!=null) jdbc.update("UPDATE users SET last_seen=NOW() - INTERVAL '5 minutes' WHERE id=?",user.get("id"));
        if(auth!=null&&auth.startsWith("Bearer ")) jdbc.update("DELETE FROM sessions WHERE token=?",auth.substring(7).trim());
        return Map.of("message","Umetoka");
    }

    @PostMapping("/heartbeat")
    public Map<String,Object> heartbeat(@RequestHeader(value="Authorization",required=false) String auth){
        var user=requireUser(auth);
        if(user==null) return error("Umetolewa au umezuiwa, ingia tena");
        jdbc.update("UPDATE users SET last_seen=NOW() WHERE id=?",user.get("id"));
        return Map.of("message","online");
    }

    @PostMapping("/change-password")
    public Map<String,Object> changePassword(@RequestHeader(value="Authorization",required=false) String auth,
                                             @RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(user==null) return error("Ingia kwanza");
        if(str(body,"newPassword").length()<6) return error("Password mpya iwe herufi 6 au zaidi");
        String stored=jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?",String.class,user.get("id"));
        if(!checkPassword(str(body,"oldPassword"),stored)) return error("Password ya zamani si sahihi");
        jdbc.update("UPDATE users SET password_hash=? WHERE id=?",hashPassword(str(body,"newPassword")),user.get("id"));
        return Map.of("message","Password imebadilishwa");
    }

    @GetMapping("/products")
    public Object products(@RequestHeader(value="Authorization",required=false) String auth){
        if(blockedByLock(requireUser(auth))) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        return jdbc.queryForList("SELECT * FROM products ORDER BY id DESC");
    }

    private Map<String,Object> validateProduct(Map<String,Object> body){
        String image=str(body,"image");
        if(str(body,"name").length()<2) return error("Weka jina la bidhaa");
        if(num(body,"price")<=0) return error("Bei si sahihi");
        if(num(body,"stock")<0) return error("Stock si sahihi");
        if(!image.isEmpty()&&!image.startsWith("https://")&&!isImageData(image)) return error("Picha si sahihi");
        if(image.length()>2_800_000) return error("Picha ni kubwa sana");
        return null;
    }

    @PostMapping("/products")
    public Map<String,Object> addProduct(@RequestHeader(value="Authorization",required=false) String auth,
                                         @RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(!isStaff(user)) return error("Huna ruhusa");
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        var invalid=validateProduct(body); if(invalid!=null) return invalid;
        jdbc.update("INSERT INTO products (name,category,price,old_price,stock,icon,image,description) VALUES (?,?,?,?,?,?,?,?)",
            str(body,"name"),str(body,"category").isBlank()?"Bidhaa":str(body,"category"),
            num(body,"price"),num(body,"oldPrice"),num(body,"stock"),
            str(body,"icon").isBlank()?"🛒":str(body,"icon"),str(body,"image"),str(body,"description"));
        return Map.of("message","Bidhaa imeongezwa");
    }

    @PutMapping("/products/{id}")
    public Map<String,Object> updateProduct(@RequestHeader(value="Authorization",required=false) String auth,
                                            @PathVariable long id,@RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(!isStaff(user)) return error("Huna ruhusa");
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        var invalid=validateProduct(body); if(invalid!=null) return invalid;
        int changed=jdbc.update("UPDATE products SET name=?,category=?,price=?,old_price=?,stock=?,icon=?,image=?,description=? WHERE id=?",
            str(body,"name"),str(body,"category").isBlank()?"Bidhaa":str(body,"category"),
            num(body,"price"),num(body,"oldPrice"),num(body,"stock"),
            str(body,"icon").isBlank()?"🛒":str(body,"icon"),str(body,"image"),str(body,"description"),id);
        return changed==0?error("Bidhaa haikupatikana"):Map.of("message","Bidhaa imebadilishwa");
    }

    @DeleteMapping("/products/{id}")
    public Map<String,Object> deleteProduct(@RequestHeader(value="Authorization",required=false) String auth,
                                            @PathVariable long id){
        if(!isOwner(requireUser(auth))) return error("Huna ruhusa");
        jdbc.update("DELETE FROM products WHERE id=?",id);
        return Map.of("message","Bidhaa imefutwa");
    }

    @GetMapping("/orders")
    public Object orders(@RequestHeader(value="Authorization",required=false) String auth){
        var user=requireUser(auth);
        if(user==null) return error("Ingia kwanza");
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        String sql="SELECT o.*, COALESCE((SELECT string_agg(h.status||'|'||TO_CHAR(h.created_at,'DD/MM/YYYY HH24:MI'), E'\\n' ORDER BY h.id) FROM order_status_history h WHERE h.order_id=o.id),'') AS status_history FROM orders o ";
        if(isStaff(user)) return jdbc.queryForList(sql+"ORDER BY o.id DESC");
        return jdbc.queryForList(sql+"WHERE o.user_id=? ORDER BY o.id DESC",user.get("id"));
    }

    @PostMapping("/orders") @Transactional
    public Map<String,Object> createOrder(@RequestHeader(value="Authorization",required=false) String auth,
                                          @RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        String name=str(body,"name"), phone=normalizePhone(str(body,"phone")),
               address=str(body,"address"), note=str(body,"note"), screenshot=str(body,"paymentScreenshot");
        if(name.length()<3) return error("Weka jina lako kamili");
        if(!validPhone(phone)) return error("Namba ya simu si sahihi");
        if(address.length()<3) return error("Weka mahali pa kufikishiwa");
        if(!isImageData(screenshot)) return error("Pakia screenshot ya malipo kwanza");
        if(screenshot.length()>2_800_000) return error("Screenshot ni kubwa sana");
        if(!(body.get("items") instanceof List<?> items)||items.isEmpty()) return error("Chagua bidhaa kwanza");
        long total=0; StringBuilder text=new StringBuilder();
        for(Object o:items){
            if(!(o instanceof Map<?,?> raw)) return error("Bidhaa si sahihi");
            @SuppressWarnings("unchecked") Map<String,Object> item=(Map<String,Object>)raw;
            long productId=num(item,"productId"), qty=num(item,"qty");
            if(qty<=0) return error("Idadi si sahihi");
            var rows=jdbc.queryForList("SELECT id,name,price,stock FROM products WHERE id=? FOR UPDATE",productId);
            if(rows.isEmpty()) return error("Bidhaa haikupatikana");
            var p=rows.get(0);
            long stock=((Number)p.get("stock")).longValue(), price=((Number)p.get("price")).longValue();
            if(qty>stock) return error(p.get("name")+" imebaki "+stock+" tu");
            jdbc.update("UPDATE products SET stock=stock-? WHERE id=?",qty,productId);
            total+=price*qty;
            text.append(p.get("name")).append(" x").append(qty)
                .append(" = Tsh ").append(String.format("%,d",price*qty)).append("\n");
        }
        Long orderId=jdbc.queryForObject(
            "INSERT INTO orders (user_id,name,phone,address,note,items,total,status,payment_screenshot) VALUES (?,?,?,?,?,?,?,'MPYA',?) RETURNING id",
            Long.class,user==null?null:user.get("id"),name,phone,address,note,text.toString().trim(),total,screenshot);
        jdbc.update("INSERT INTO order_status_history (order_id,status) VALUES (?,'MPYA')",orderId);
        Map<String,Object> out=new HashMap<>();
        out.put("message","Order imepokelewa"); out.put("orderId",orderId);
        out.put("items",text.toString().trim()); out.put("total",total);
        return out;
    }

    @PutMapping("/orders/{id}/status")
    public Map<String,Object> updateStatus(@RequestHeader(value="Authorization",required=false) String auth,
                                           @PathVariable long id,@RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(!isStaff(user)) return error("Huna ruhusa");
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        String status=str(body,"status");
        if(!List.of("MPYA","IMELIPWA","INASAFIRISHWA","IMEFIKA","IMEFUTWA").contains(status))
            return error("Status si sahihi");
        int changed=jdbc.update("UPDATE orders SET status=? WHERE id=?",status,id);
        if(changed==0) return error("Order haikupatikana");
        jdbc.update("INSERT INTO order_status_history (order_id,status) VALUES (?,?)",id,status);
        return Map.of("message","Status imebadilishwa");
    }

    @DeleteMapping("/orders/{id}")
    public Map<String,Object> deleteOrder(@RequestHeader(value="Authorization",required=false) String auth,
                                          @PathVariable long id){
        if(!isOwner(requireUser(auth))) return error("Huna ruhusa");
        jdbc.update("DELETE FROM orders WHERE id=?",id);
        return Map.of("message","Order imefutwa");
    }

    @DeleteMapping("/orders")
    public Map<String,Object> deleteAllOrders(@RequestHeader(value="Authorization",required=false) String auth){
        if(!isOwner(requireUser(auth))) return error("Huna ruhusa");
        jdbc.update("DELETE FROM orders");
        return Map.of("message","Order zote zimefutwa");
    }

    @GetMapping("/reports")
    public Map<String,Object> reports(@RequestHeader(value="Authorization",required=false) String auth){
        var user=requireUser(auth);
        if(user==null) return error("Ingia kwanza");
        if(blockedByLock(user)) return error("Mfumo umefungwa, lipa ada ya mfumo kwanza");
        boolean staff=isStaff(user);
        String where=staff?"WHERE status<>'IMEFUTWA'":"WHERE user_id=? AND status<>'IMEFUTWA'";
        Object[] args=staff?new Object[]{}:new Object[]{user.get("id")};
        Map<String,Object> out=new HashMap<>();
        out.put("summary",jdbc.queryForList("SELECT COUNT(*) AS orders,COALESCE(SUM(total),0) AS total,COALESCE(AVG(total),0) AS average FROM orders "+where,args));
        out.put("byStatus",jdbc.queryForList("SELECT status,COUNT(*) AS orders,COALESCE(SUM(total),0) AS total FROM orders "+where+" GROUP BY status ORDER BY status",args));
        out.put("byDay",jdbc.queryForList("SELECT DATE(created_at) AS day,COUNT(*) AS orders,COALESCE(SUM(total),0) AS total FROM orders "+where+" GROUP BY DATE(created_at) ORDER BY day DESC LIMIT 30",args));
        out.put("byMonth",jdbc.queryForList("SELECT TO_CHAR(DATE_TRUNC('month',created_at),'MM/YYYY') AS month,COUNT(*) AS orders,COALESCE(SUM(total),0) AS total,COALESCE(SUM(total),0)*0.05 AS commission FROM orders "+where+" GROUP BY DATE_TRUNC('month',created_at) ORDER BY DATE_TRUNC('month',created_at) DESC LIMIT 24",args));
        out.put("thisMonth",jdbc.queryForList("SELECT COUNT(*) AS orders,COALESCE(SUM(total),0) AS total,COALESCE(SUM(total),0)*0.05 AS commission FROM orders "+where+" AND DATE_TRUNC('month',created_at)=DATE_TRUNC('month',NOW())",args));
        return out;
    }

    @GetMapping("/users")
    public Object users(@RequestHeader(value="Authorization",required=false) String auth){
        if(!isSystemOwner(requireUser(auth))) return error("Huna ruhusa, hii ni ya mmiliki wa mfumo tu");
        return jdbc.queryForList(
            "SELECT u.id,u.name,u.phone,u.role,u.is_blocked,u.last_seen," +
            "(u.last_seen IS NOT NULL AND u.last_seen > NOW() - INTERVAL '2 minutes' " +
            "AND EXISTS (SELECT 1 FROM sessions s WHERE s.user_id=u.id)) AS online " +
            "FROM users u ORDER BY online DESC,u.id");
    }

    @PostMapping("/users")
    public Map<String,Object> addUser(@RequestHeader(value="Authorization",required=false) String auth,
                                      @RequestBody Map<String,Object> body){
        if(!isOwner(requireUser(auth))) return error("Huna ruhusa");
        String name=str(body,"name"), phone=normalizePhone(str(body,"phone")),
               password=str(body,"password"), role=str(body,"role");
        if(!List.of("OWNER","SELLER","CUSTOMER").contains(role)) role="SELLER";
        if(name.length()<3) return error("Weka jina kamili");
        if(!validPhone(phone)) return error("Namba ya simu si sahihi");
        if(password.length()<6) return error("Password iwe herufi 6 au zaidi");
        if(!jdbc.queryForList("SELECT id FROM users WHERE phone=?",phone).isEmpty())
            return error("Namba hii tayari ipo");
        jdbc.update("INSERT INTO users (name,phone,password_hash,role) VALUES (?,?,?,?)",
            name,phone,hashPassword(password),role);
        return Map.of("message","Mtumiaji ameongezwa");
    }

    @PutMapping("/users/{id}/block")
    public Map<String,Object> blockUser(@RequestHeader(value="Authorization",required=false) String auth,
                                        @PathVariable long id,@RequestBody Map<String,Object> body){
        var user=requireUser(auth);
        if(!isSystemOwner(user)) return error("Huna ruhusa, hii ni ya mmiliki wa mfumo tu");
        if(((Number)user.get("id")).longValue()==id) return error("Huwezi kujiblock mwenyewe");
        var rows=jdbc.queryForList("SELECT name,role FROM users WHERE id=?",id);
        if(rows.isEmpty()) return error("Mtumiaji hakupatikana");
        if("SYSTEM_OWNER".equals(rows.get(0).get("role"))) return error("Mmiliki wa mfumo hawezi kublandiwa");
        boolean blocked=Boolean.TRUE.equals(body.get("blocked"));
        jdbc.update("UPDATE users SET is_blocked=? WHERE id=?",blocked,id);
        if(blocked) jdbc.update("DELETE FROM sessions WHERE user_id=?",id);
        return Map.of("message",blocked?rows.get(0).get("name")+" ameblandiwa 🚫"
                                        :rows.get(0).get("name")+" amefunguliwa ✅");
    }

    @DeleteMapping("/users/{id}")
    public Map<String,Object> deleteUser(@RequestHeader(value="Authorization",required=false) String auth,
                                         @PathVariable long id){
        var user=requireUser(auth);
        if(!isSystemOwner(user)) return error("Huna ruhusa, hii ni ya mmiliki wa mfumo tu");
        if(((Number)user.get("id")).longValue()==id) return error("Huwezi kujifuta mwenyewe");
        var rows=jdbc.queryForList("SELECT role FROM users WHERE id=?",id);
        if(!rows.isEmpty()&&"SYSTEM_OWNER".equals(rows.get(0).get("role")))
            return error("Mmiliki wa mfumo hawezi kufutwa");
        jdbc.update("DELETE FROM users WHERE id=?",id);
        return Map.of("message","Mtumiaji amefutwa");
    }
}
