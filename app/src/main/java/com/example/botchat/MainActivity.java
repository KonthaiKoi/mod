package com.example.botchat;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    final ExecutorService io = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    String token = "", guild, channel, replyTo, lastSeen = "";
    int screen;
    LinearLayout root, list;
    ScrollView scroll;
    EditText input;
    interface Done { void run(String body) throws Exception; }

    final Runnable poll = new Runnable() {
        public void run() {
            if (screen != 3) return;
            loadMessages();
            ui.postDelayed(this, 4000);
        }
    };

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("p", MODE_PRIVATE);
        token = prefs.getString("token", "");
        if (token.isEmpty() || prefs.getString("server", "").isEmpty()) login(); else guilds();
    }
    @Override protected void onStop() { super.onStop(); ui.removeCallbacks(poll); }
    @Override protected void onStart() { super.onStart(); if (screen == 3) ui.post(poll); }

    void page(String title) {
        ui.removeCallbacks(poll);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF313338);
        root.setFitsSystemWindows(true);
        TextView t = text(title, 20);
        t.setBackgroundColor(0xFF1E1F22);
        root.addView(t);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }
    TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(0xFFDBDEE1);
        t.setPadding(32, 24, 32, 24);
        return t;
    }
    Button button(LinearLayout parent, String label, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(label); x.setAllCaps(false); x.setOnClickListener(l);
        parent.addView(x);
        return x;
    }
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    void login() {
        screen = 0;
        page("เข้าสู่ระบบบอท");
        EditText tk = new EditText(this);
        tk.setHint("โทเคนบอท");
        tk.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText g = new EditText(this);
        g.setHint("Server ID (จำเป็น)");
        g.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_CLASS_NUMBER);
        g.setText(prefs.getString("server", ""));
        list.addView(tk); list.addView(g);
        list.addView(text("Bot Token ใช้ดึงรายชื่อเซิร์ฟเวอร์แบบ OAuth ไม่ได้ กรุณาใส่ Server ID ที่เชิญบอทไว้", 13));
        button(list, "เข้าสู่ระบบ", v -> {
            String enteredToken = tk.getText().toString().trim();
            String enteredServer = g.getText().toString().trim();
            if (enteredToken.isEmpty() || enteredServer.isEmpty()) {
                toast("กรุณากรอก Bot Token และ Server ID"); return;
            }
            token = enteredToken;
            prefs.edit().putString("token", token).putString("server", enteredServer).apply();
            guilds();
        });
    }

    void guilds() {
        screen = 1;
        page("เซิร์ฟเวอร์");
        button(list, "ออกจากระบบ (ลบโทเคน)", v -> { prefs.edit().clear().apply(); token = ""; login(); });
        guild = prefs.getString("server", "");
        TextView info = text("Server ID: " + guild, 14);
        list.addView(info);
        button(list, "เปิดรายการช่องแชต", v -> channels());
        api("GET", "/guilds/" + guild, null, null, body -> {
            if (screen != 1) return;
            JSONObject server = new JSONObject(body);
            info.setText("เซิร์ฟเวอร์: " + server.optString("name", guild));
        });
    }

    void channels() {
        screen = 2;
        page("ช่องแชต");
        api("GET", "/guilds/" + guild + "/channels", null, null, body -> {
            if (screen != 2) return;
            JSONArray a = new JSONArray(body);
            java.util.List<JSONObject> c = new java.util.ArrayList<>();
            for (int i = 0; i < a.length(); i++) {
                int type = a.getJSONObject(i).getInt("type");
                if (type == 0 || type == 5) c.add(a.getJSONObject(i));
            }
            c.sort((x, y) -> x.optInt("position") - y.optInt("position"));
            for (JSONObject o : c) {
                String id = o.getString("id"), name = o.getString("name");
                button(list, "# " + name, v -> chat(id, name));
            }
        });
    }

    void chat(String id, String name) {
        screen = 3; channel = id; replyTo = null; lastSeen = "";
        page("# " + name);
        LinearLayout bar = new LinearLayout(this);
        button(bar, "รูป", v -> {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(i, 1);
        });
        input = new EditText(this);
        input.setHint("ส่งข้อความ");
        input.setTextColor(0xFFFFFFFF);
        bar.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        button(bar, "ส่ง", v -> send());
        root.addView(bar);
        ui.post(poll);
    }

    void send() {
        String s = input.getText().toString().trim();
        if (s.isEmpty()) return;
        try {
            JSONObject o = new JSONObject().put("content", s);
            if (replyTo != null) o.put("message_reference", new JSONObject().put("message_id", replyTo));
            api("POST", "/channels/" + channel + "/messages", o.toString().getBytes("UTF-8"), "application/json", r -> {
                input.setText(""); input.setHint("ส่งข้อความ"); replyTo = null; loadMessages();
            });
        } catch (Exception e) { toast(e.toString()); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 1 || res != RESULT_OK || data == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            String mime = getContentResolver().getType(data.getData());
            String ext = mime == null ? "png" : mime.substring(mime.indexOf('/') + 1);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(("--XX\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"image." + ext
                    + "\"\r\nContent-Type: " + mime + "\r\n\r\n").getBytes("UTF-8"));
            copy(in, out);
            out.write("\r\n--XX--\r\n".getBytes("UTF-8"));
            api("POST", "/channels/" + channel + "/messages", out.toByteArray(),
                    "multipart/form-data; boundary=XX", r -> loadMessages());
        } catch (Exception e) { toast(e.toString()); }
    }

    void loadMessages() {
        String ch = channel;
        api("GET", "/channels/" + ch + "/messages?limit=50", null, null, body -> {
            if (screen != 3 || !ch.equals(channel) || body.equals(lastSeen)) return;
            lastSeen = body;
            JSONArray a = new JSONArray(body);
            list.removeAllViews();
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject m = a.getJSONObject(i);
                String id = m.getString("id");
                String who = m.getJSONObject("author").getString("username");
                StringBuilder s = new StringBuilder(who + "\n" + m.optString("content"));
                JSONArray files = m.optJSONArray("attachments");
                for (int j = 0; files != null && j < files.length(); j++)
                    s.append("\n").append(files.getJSONObject(j).getString("url"));
                JSONArray rs = m.optJSONArray("reactions");
                for (int j = 0; rs != null && j < rs.length(); j++)
                    s.append("  ").append(rs.getJSONObject(j).getJSONObject("emoji").optString("name"))
                     .append(rs.getJSONObject(j).getInt("count"));
                TextView t = text(s.toString(), 15);
                t.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);
                t.setText(s.toString());
                t.setOnLongClickListener(v -> { actions(id, who); return true; });
                list.addView(t);
            }
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    void actions(String id, String who) {
        String[] items = {"ตอบกลับ", "👍", "❤️", "😂"};
        new AlertDialog.Builder(this).setItems(items, (d, i) -> {
            if (i == 0) { replyTo = id; input.setHint("ตอบกลับ " + who); return; }
            api("PUT", "/channels/" + channel + "/messages/" + id + "/reactions/" + Uri.encode(items[i]) + "/@me",
                    new byte[0], null, r -> loadMessages());
        }).show();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }

    void api(String method, String path, byte[] data, String type, Done done) {
        String auth = "Bot " + token;
        io.execute(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://discord.com/api/v10" + path).openConnection();
                c.setRequestMethod(method);
                c.setConnectTimeout(10000); c.setReadTimeout(20000);
                c.setRequestProperty("Authorization", auth);
                c.setRequestProperty("User-Agent", "DiscordBot (https://example.com, 1.0)");
                if (type != null) c.setRequestProperty("Content-Type", type);
                if (data != null) {
                    c.setDoOutput(true);
                    try (OutputStream o = c.getOutputStream()) { o.write(data); }
                }
                int code = c.getResponseCode();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
                if (in != null) copy(in, out);
                String body = out.toString("UTF-8");
                ui.post(() -> {
                    try {
                        if (code >= 400) toast("ผิดพลาด " + code + ": " + body);
                        else done.run(body);
                    } catch (Exception e) { toast(e.toString()); }
                });
            } catch (Exception e) { ui.post(() -> toast(e.toString())); }
        });
    }

    @Override public void onBackPressed() {
        if (screen == 3) channels();
        else if (screen == 2) guilds();
        else super.onBackPressed();
    }
}
