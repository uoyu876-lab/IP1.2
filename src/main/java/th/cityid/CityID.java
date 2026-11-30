package th.cityid;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

public final class CityID extends JavaPlugin {
    private static final String[] MON = {"ม.ค.", "ก.พ.", "มี.ค.", "เม.ย.", "พ.ค.", "มิ.ย.", "ก.ค.", "ส.ค.", "ก.ย.", "ต.ค.", "พ.ย.", "ธ.ค."};
    private File dataFile;
    private YamlConfiguration data;
    private Font baseFont;

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        getConfig().addDefault("server-name", "Kuroba");
        getConfig().options().copyDefaults(true);
        saveConfig();
        dataFile = new File(getDataFolder(), "cards.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        File ff = new File(getDataFolder(), "font.ttf"); // ใส่ฟอนต์ไทย (เช่น Sarabun/Prompt) ไว้ที่นี่
        if (ff.exists()) {
            try { baseFont = Font.createFont(Font.TRUETYPE_FONT, ff); }
            catch (Exception e) { getLogger().warning("โหลด font.ttf ไม่ได้: " + e.getMessage()); }
        }
    }

    private Font font(int style, float size) {
        return baseFont != null ? baseFont.deriveFont(style, size) : new Font("Dialog", style, Math.round(size));
    }

    private void save() {
        try { data.save(dataFile); } catch (IOException e) { getLogger().warning("บันทึก cards.yml ไม่ได้: " + e.getMessage()); }
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("ใช้ได้เฉพาะผู้เล่น"); return true; }
        String uid = p.getUniqueId().toString(), b = "cards." + uid + ".";
        if (c.getName().equalsIgnoreCase("mycard")) {
            if (!data.contains(b + "no")) { p.sendMessage("§cคุณยังไม่ได้ลงทะเบียน ใช้ /register <รหัสยืนยัน> จากหน้าเว็บ"); return true; }
            give(p);
            return true;
        }
        if (a.length != 1) { p.sendMessage("§eใช้: /register <รหัสยืนยัน> (คัดลอกจากหน้าเว็บ)"); return true; }
        if (data.contains(b + "no")) { p.sendMessage("§eคุณลงทะเบียนแล้ว ใช้ /mycard เพื่อรับบัตรใหม่"); return true; }
        String[] f = decode(a[0]); // ver|nick|name|sur|gen|bd|job|no
        if (f == null) { p.sendMessage("§cรหัสยืนยันไม่ถูกต้อง ลองคัดลอกจากหน้าเว็บใหม่"); return true; }
        if (!norm(f[1]).equals(norm(p.getName()))) { p.sendMessage("§cชื่อในเกมไม่ตรงกับที่กรอกในเว็บ (" + f[1] + ")"); return true; }
        if (!f[7].equals(numberFor(f[1]))) { p.sendMessage("§cเลขบัตรไม่ถูกต้อง"); return true; }
        ConfigurationSection cs = data.getConfigurationSection("cards");
        if (cs != null) for (String k : cs.getKeys(false)) {
            if (f[7].equals(cs.getString(k + ".no"))) { p.sendMessage("§cเลขบัตรนี้ถูกใช้แล้ว"); return true; }
        }
        int seq = data.getInt("next-seq", 1);
        data.set("next-seq", seq + 1);
        String[] keys = {"nick", "name", "sur", "gen", "bd", "job", "no"};
        for (int i = 0; i < keys.length; i++) data.set(b + keys[i], f[i + 1]);
        data.set(b + "seq", seq);
        data.set(b + "issued", LocalDate.now().toString());
        save();
        p.sendMessage("§aลงทะเบียนสำเร็จ! คุณคือพลเมืองคนที่ §e" + seq);
        give(p);
        return true;
    }

    private static String norm(String n) {
        return n.replaceFirst("^[.*]", "").replace(' ', '_').trim().toLowerCase(Locale.ROOT);
    }

    // ตรวจรหัสจากเว็บ: base64url(ข้อมูล).fnv1a-hex
    private String[] decode(String code) {
        try {
            int i = code.lastIndexOf('.');
            if (i < 1) return null;
            byte[] raw = Base64.getUrlDecoder().decode(code.substring(0, i));
            if (!fnv(raw).equals(code.substring(i + 1))) return null;
            String[] f = new String(raw, StandardCharsets.UTF_8).split("\\|", -1);
            return f.length == 8 && f[0].equals("1") && f[7].matches("\\d{13}") ? f : null;
        } catch (IllegalArgumentException e) { return null; }
    }

    private static String fnv(byte[] b) {
        int h = 0x811c9dc5;
        for (byte x : b) { h ^= (x & 0xff); h *= 0x01000193; }
        return String.format("%08x", h);
    }

    // สูตรเดียวกับเว็บ: เลขบัตรสร้างจากชื่อในเกม
    private static long hash32(String s, int seed) {
        int h = seed;
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) { h ^= (b & 0xff); h *= 0x01000193; }
        h ^= h >>> 16; h *= 0x85ebca6b; h ^= h >>> 13; h *= 0xc2b2ae35; h ^= h >>> 16;
        return h & 0xffffffffL;
    }

    private static String numberFor(String nick) {
        String k = nick.trim().toLowerCase(Locale.ROOT);
        long v = (hash32(k + "#a", 0x811c9dc5) << 32) | hash32("b#" + k, 0x9747b28c);
        return String.format("0%012d", Long.remainderUnsigned(v, 1_000_000_000_000L));
    }

    private static String fmt(String n) {
        return n.charAt(0) + "-" + n.substring(1, 5) + "-" + n.substring(5, 10) + "-" + n.substring(10, 12) + "-" + n.charAt(12);
    }

    private static String thDate(String iso) {
        try { LocalDate d = LocalDate.parse(iso); return d.getDayOfMonth() + " " + MON[d.getMonthValue() - 1] + " " + (d.getYear() + 543); }
        catch (Exception e) { return "-"; }
    }

    // สร้างแมพบัตรแล้วใส่ในช่องเก็บของ
    private void give(Player p) {
        String uid = p.getUniqueId().toString(), b = "cards." + uid + ".";
        URL skin = null;
        try { skin = p.getPlayerProfile().getTextures().getSkin(); } catch (Throwable ignored) {}
        final URL skinUrl = skin;
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            BufferedImage face = loadFace(skinUrl);
            BufferedImage img = draw(uid, face);
            Bukkit.getScheduler().runTask(this, () -> {
                MapView view = data.contains(b + "map") ? Bukkit.getMap(data.getInt(b + "map")) : null;
                if (view == null) { view = Bukkit.createMap(p.getWorld()); data.set(b + "map", view.getId()); save(); }
                for (MapRenderer r : new ArrayList<>(view.getRenderers())) view.removeRenderer(r);
                view.setTrackingPosition(false);
                view.addRenderer(new MapRenderer() {
                    private boolean done;
                    @Override public void render(MapView m, MapCanvas cv, Player pl) {
                        if (done) return;
                        cv.drawImage(0, 0, img);
                        done = true;
                    }
                });
                p.sendMap(view);
                ItemStack it = new ItemStack(Material.FILLED_MAP);
                MapMeta m = (MapMeta) it.getItemMeta();
                m.setMapView(view);
                m.setDisplayName("§6บัตรประจำตัวประชาชน §7- §f" + data.getString(b + "name") + " " + data.getString(b + "sur"));
                m.setLore(List.of("§7เลขบัตร: §f" + fmt(data.getString(b + "no")),
                        "§7พลเมืองคนที่ §f" + data.getInt(b + "seq"),
                        "§7อาชีพ: §f" + data.getString(b + "job")));
                m.getPersistentDataContainer().set(new NamespacedKey(this, "owner"), PersistentDataType.STRING, uid);
                it.setItemMeta(m);
                p.getInventory().addItem(it).values().forEach(x -> p.getWorld().dropItem(p.getLocation(), x));
            });
        });
    }

    private BufferedImage loadFace(URL u) {
        if (u == null) return null;
        try {
            BufferedImage sk = ImageIO.read(u);
            BufferedImage f = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = f.createGraphics();
            g.drawImage(sk.getSubimage(8, 8, 8, 8), 0, 0, null);
            if (sk.getHeight() >= 64) g.drawImage(sk.getSubimage(40, 8, 8, 8), 0, 0, null);
            g.dispose();
            return f;
        } catch (Exception e) { return null; }
    }

    private BufferedImage draw(String uid, BufferedImage face) {
        String b = "cards." + uid + ".";
        BufferedImage im = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        Color ink = new Color(0x2A2418);
        g.setColor(new Color(0xEFE3C2)); g.fillRect(0, 0, 128, 128);
        g.setColor(new Color(0xB8322A)); g.fillRect(0, 0, 128, 21);
        g.setColor(Color.WHITE);
        g.setFont(font(Font.BOLD, 9)); g.drawString("บัตรประจำตัวประชาชน", 4, 9);
        g.setFont(font(Font.PLAIN, 8)); g.drawString(getConfig().getString("server-name", "Kuroba"), 4, 19);
        g.setColor(ink); g.fillRect(5, 27, 44, 44);
        if (face != null) g.drawImage(face, 7, 29, 40, 40, null);
        else { g.setColor(new Color(0xCFC3A0)); g.fillRect(7, 29, 40, 40); }
        g.setColor(ink);
        fit(g, data.getString(b + "name") + " " + data.getString(b + "sur"), Font.BOLD, 10, 54, 38, 70);
        fit(g, "อาชีพ " + data.getString(b + "job"), Font.PLAIN, 9, 54, 52, 70);
        fit(g, "เกิด " + thDate(data.getString(b + "bd", "")), Font.PLAIN, 9, 54, 64, 70);
        fit(g, "ชื่อเกม " + data.getString(b + "nick"), Font.PLAIN, 8, 54, 76, 70);
        g.setColor(new Color(0xDACDAA)); g.fillRect(4, 84, 120, 16);
        g.setColor(new Color(0xB8322A)); g.fillRect(4, 84, 3, 16);
        g.setColor(ink); g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
        g.drawString(fmt(data.getString(b + "no")), 11, 96);
        g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{3, 3}, 0));
        g.drawLine(4, 105, 124, 105);
        g.setFont(font(Font.PLAIN, 8));
        g.drawString("พลเมืองคนที่ " + data.getInt(b + "seq"), 5, 117);
        String is = "ออก " + thDate(data.getString(b + "issued", ""));
        g.drawString(is, 124 - g.getFontMetrics().stringWidth(is), 117);
        g.setStroke(new BasicStroke(1)); g.drawRect(0, 0, 127, 127);
        g.dispose();
        return im;
    }

    private void fit(Graphics2D g, String t, int style, int size, int x, int y, int maxW) {
        for (int s = size; s >= 6; s--) {
            g.setFont(font(style, s));
            if (g.getFontMetrics().stringWidth(t) <= maxW) break;
        }
        g.drawString(t, x, y);
    }
}
