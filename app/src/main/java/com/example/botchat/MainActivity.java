package com.example.botchat;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.security.keystore.*;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import okhttp3.*;
import org.json.*;
import java.io.*;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    // BotChat 3: independent bot-account workspace, not a Discord user client.
    static final int BG=0xFF202127, PANEL=0xFF292C35, PANEL2=0xFF30343F, CARD=0xFF353A46;
    static final int TEXT=0xFFF2F3F5, MUTED=0xFFA7ADBA, ACCENT=0xFF6875F5, GREEN=0xFF3BA675, RED=0xFFE05D67;
    static final String API="https://discord.com/api/v10";
    final OkHttpClient http=new OkHttpClient.Builder().build();
    final Handler ui=new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    String token="", botId="", botName="", profileId="", guild="", channel="", channelName="", replyTo="", editId="", status="online";
    int screen=0, generation=0, reconnects=0;
    boolean visible=false, heartbeatAck=true, gatewayReady=false;
    long heartbeatMs=0, typedAt=0;
    Object sequence=JSONObject.NULL;
    WebSocket socket;
    Runnable heartbeat, reconnectTask, poll;
    LinearLayout root, body, messages;
    ScrollView messageScroll;
    EditText composer;
    TextView typingView;
    final LinkedHashMap<String,JSONObject> guilds=new LinkedHashMap<>();
    final ArrayList<JSONObject> channels=new ArrayList<>();

    interface Done { void run(String body) throws Exception; }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        prefs=getSharedPreferences("botchat_v3",MODE_PRIVATE);
        profileId=prefs.getString("active_profile","");
        status=prefs.getString("status","online");
        if(!profileId.isEmpty()) loadProfile(profileId);
        if(token.isEmpty()) accountPicker(); else { loadGuildCache(); accountHome(); }
    }
    @Override protected void onStart(){super.onStart();visible=true;if(!token.isEmpty())connectGateway();if(screen==4)startPolling();}
    @Override protected void onStop(){super.onStop();visible=false;stopPolling();disconnectGateway();}
    int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(1);return x;}
    LinearLayout row(){LinearLayout x=new LinearLayout(this);x.setOrientation(0);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    TextView heading(String s){TextView t=text(s,21,TEXT);t.setTypeface(null,Typeface.BOLD);t.setPadding(0,dp(8),0,dp(10));return t;}
    TextView action(String s,Runnable r){TextView t=text(s,14,Color.WHITE);t.setGravity(Gravity.CENTER);t.setPadding(dp(14),dp(12),dp(14),dp(12));t.setBackground(shape(ACCENT,12));t.setOnClickListener(v->r.run());return t;}
    TextView subtleAction(String s,Runnable r){TextView t=text(s,14,TEXT);t.setGravity(Gravity.CENTER);t.setPadding(dp(12),dp(10),dp(12),dp(10));t.setBackground(shape(PANEL2,10));t.setOnClickListener(v->r.run());return t;}
    EditText field(String hint,boolean secret){EditText e=new EditText(this);e.setSingleLine(!hint.toLowerCase().contains("ข้อความ"));e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setTextSize(15);e.setPadding(dp(14),dp(10),dp(14),dp(10));e.setBackground(shape(PANEL2,10));if(secret)e.setInputType(129);return e;}
    void page(String title,int number){
        generation++;screen=number;stopPolling();
        root=col();root.setBackgroundColor(BG);
        LinearLayout top=row();top.setPadding(dp(18),dp(12),dp(18),dp(12));top.setBackgroundColor(PANEL);
        TextView brand=text("BOTCHAT",12,ACCENT);brand.setTypeface(null,Typeface.BOLD);top.addView(brand);
        TextView titleView=text("  /  "+title,17,TEXT);titleView.setTypeface(null,Typeface.BOLD);top.addView(titleView,new LinearLayout.LayoutParams(0,-2,1));
        TextView more=text("⋯",27,TEXT);more.setGravity(Gravity.CENTER);more.setOnClickListener(v->globalMenu());top.addView(more,new LinearLayout.LayoutParams(dp(40),dp(40)));
        root.addView(top);body=col();body.setPadding(dp(16),dp(14),dp(16),dp(16));root.addView(body,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
    }
    LinearLayout scrollBody(){
        ScrollView s=new ScrollView(this);s.setFillViewport(false);LinearLayout c=col();s.addView(c);body.addView(s,new LinearLayout.LayoutParams(-1,0,1));return c;
    }
    void card(LinearLayout parent,View child){LinearLayout wrap=col();wrap.setPadding(dp(14),dp(12),dp(14),dp(12));wrap.setBackground(shape(CARD,14));wrap.addView(child);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);parent.addView(wrap,p);}
    void gap(LinearLayout p,int h){View v=new View(this);p.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    String accountKey(String id){return "account_"+id;}
    JSONObject accounts(){try{return new JSONObject(prefs.getString("accounts","{}"));}catch(Exception e){return new JSONObject();}}
    void saveAccounts(JSONObject a){prefs.edit().putString("accounts",a.toString()).apply();}
    void loadProfile(String id){
        profileId=id;try{JSONObject a=accounts().optJSONObject(id);if(a==null){token="";return;}token=unseal(a.optString("token",""));botId=a.optString("botId","");botName=a.optString("name","Bot");}catch(Exception e){token="";toast("อ่านข้อมูลบัญชีไม่ได้ กรุณาเพิ่ม Token ใหม่");}
    }
    void accountPicker(){
        page("บัญชีบอท",0);LinearLayout c=scrollBody();
        c.addView(heading("Bot accounts"));
        TextView intro=text("จัดการบัญชีบอทแยกจากบัญชีผู้ใช้ Discord",14,MUTED);c.addView(intro);gap(c,16);
        JSONObject a=accounts();JSONArray names=a.names();
        if(names!=null)for(int i=0;i<names.length();i++){String id=names.optString(i);JSONObject item=a.optJSONObject(id);if(item==null)continue;
            LinearLayout r=row();LinearLayout info=col();TextView n=text(item.optString("name","Discord Bot"),16,TEXT);n.setTypeface(null,Typeface.BOLD);info.addView(n);info.addView(text("Bot ID: "+item.optString("botId","—"),12,MUTED));r.addView(info,new LinearLayout.LayoutParams(0,-2,1));r.addView(action("เลือก",()->{disconnectGateway();loadProfile(id);prefs.edit().putString("active_profile",id).apply();loadGuildCache();accountHome();connectGateway();}));card(c,r);
        }
        gap(c,8);c.addView(action("+ เพิ่มบัญชีบอท",()->addAccount()));
        c.addView(text("ใช้ Bot Token จาก Discord Developer Portal เท่านั้น อย่าใส่ User Token และอย่าแชร์ Token ให้ผู้อื่น",12,MUTED));
    }
    void addAccount(){
        page("เพิ่มบัญชีบอท",1);LinearLayout c=scrollBody();c.addView(heading("เชื่อมต่อ Bot Token"));
        c.addView(text("วาง Token ของบอทที่คุณเป็นเจ้าของหรือได้รับอนุญาตให้จัดการ",14,MUTED));gap(c,14);
        EditText t=field("Bot Token",true);c.addView(t);gap(c,12);
        c.addView(action("ตรวจสอบ Token",()->{String value=t.getText().toString().trim();if(value.isEmpty()){toast("กรุณากรอก Token");return;}token=value;
            api("GET","/users/@me",null,r->{JSONObject me=new JSONObject(r);botId=me.optString("id");botName=me.optString("username","Discord Bot");profileId=UUID.randomUUID().toString();
                JSONObject item=new JSONObject().put("name",botName).put("botId",botId).put("token",seal(token));JSONObject all=accounts();all.put(profileId,item);saveAccounts(all);prefs.edit().putString("active_profile",profileId).apply();guilds.clear();saveGuildCache();toast("เชื่อมต่อ "+botName+" สำเร็จ");accountHome();connectGateway();
            });
        }));
        gap(c,10);c.addView(subtleAction("กลับไปหน้าบัญชี",()->accountPicker()));
    }

    SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias("botchat_v3_aes"))return (SecretKey)ks.getKey("botchat_v3_aes",null);
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("botchat_v3_aes",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());return g.generateKey();
    }
    String seal(String value)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());return android.util.Base64.encodeToString(c.getIV(),2)+":"+android.util.Base64.encodeToString(c.doFinal(value.getBytes("UTF-8")),2);}
    String unseal(String value)throws Exception{if(value.isEmpty())return "";String[] p=value.split(":");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,android.util.Base64.decode(p[0],2)));return new String(c.doFinal(android.util.Base64.decode(p[1],2)),"UTF-8");}

    String guildPref(){return "guild_cache_"+profileId;}
    void loadGuildCache(){guilds.clear();try{JSONArray a=new JSONArray(prefs.getString(guildPref(),"[]"));for(int i=0;i<a.length();i++){JSONObject g=a.getJSONObject(i);guilds.put(g.optString("id"),g);}}catch(Exception ignored){}}
    void saveGuildCache(){JSONArray a=new JSONArray();for(JSONObject g:guilds.values())a.put(g);prefs.edit().putString(guildPref(),a.toString()).apply();}
    void accountHome(){
        page("ภาพรวมบัญชี",2);LinearLayout c=scrollBody();
        c.addView(heading(botName.isEmpty()?"Bot workspace":botName));
        c.addView(text("BOT ACCOUNT  •  "+botId,12,MUTED));gap(c,14);
        LinearLayout stats=row();stats.addView(text("เซิร์ฟเวอร์ที่พบ",13,MUTED));TextView count=text("  "+guilds.size(),19,TEXT);count.setTypeface(null,Typeface.BOLD);stats.addView(count);card(c,stats);
        c.addView(action("เปิดรายการเซิร์ฟเวอร์",()->serverPicker()));gap(c,10);
        c.addView(subtleAction("รีเฟรชข้อมูลเซิร์ฟเวอร์",()->{guilds.clear();saveGuildCache();disconnectGateway();connectGateway();toast("กำลังเชื่อมต่อ Gateway เพื่อโหลดรายการเซิร์ฟเวอร์");}));
        gap(c,10);c.addView(subtleAction("จัดการบัญชีบอท",()->accountPicker()));
        gap(c,10);c.addView(subtleAction("การตั้งค่าบอทและสถานะ",()->settings()));
        gap(c,18);c.addView(text("หมายเหตุ: รายการเซิร์ฟเวอร์มาจาก Gateway ของบอท ไม่ใช่รายการเซิร์ฟเวอร์ของบัญชีผู้ใช้",12,MUTED));
    }
    void serverPicker(){
        page("เลือกเซิร์ฟเวอร์",3);LinearLayout c=scrollBody();c.addView(heading("Your bot servers"));
        c.addView(text("เลือกเซิร์ฟเวอร์ที่บอทเข้าร่วมแล้ว จากนั้นยืนยัน Server ID ก่อนเปิดใช้งาน",13,MUTED));gap(c,12);
        if(guilds.isEmpty()){card(c,text("ยังไม่พบเซิร์ฟเวอร์ — รอ Gateway ส่งข้อมูล หรือใช้ปุ่มกรอก Server ID",14,MUTED));}
        for(JSONObject g:new ArrayList<>(guilds.values())){String id=g.optString("id");LinearLayout r=row();TextView icon=text(g.optString("name","?").substring(0,1).toUpperCase(),18,Color.WHITE);icon.setGravity(Gravity.CENTER);icon.setBackground(shape(ACCENT,12));r.addView(icon,new LinearLayout.LayoutParams(dp(42),dp(42)));
            LinearLayout info=col();TextView n=text(g.optString("name","Unknown server"),15,TEXT);n.setTypeface(null,Typeface.BOLD);info.addView(n);info.addView(text("ID  "+id,11,MUTED));LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,-2,1);ip.leftMargin=dp(12);r.addView(info,ip);r.addView(subtleAction("เลือก",()->confirmGuild(g)));card(c,r);
        }
        gap(c,10);c.addView(action("กรอก Server ID เอง",()->manualGuild()));
        gap(c,8);c.addView(subtleAction("กลับภาพรวม",()->accountHome()));
    }
    void confirmGuild(JSONObject item){
        EditText id=field("ยืนยัน Server ID",false);id.setText(item.optString("id"));
        new AlertDialog.Builder(this).setTitle(item.optString("name")).setMessage("กรอกหรือยืนยัน ID ของเซิร์ฟเวอร์ก่อนเข้า").setView(id).setNegativeButton("ยกเลิก",null).setPositiveButton("เข้าเซิร์ฟเวอร์",(d,w)->verifyGuild(id.getText().toString().trim())).show();
    }
    void manualGuild(){EditText e=field("Server ID",false);new AlertDialog.Builder(this).setTitle("เพิ่มเซิร์ฟเวอร์ด้วย ID").setView(e).setNegativeButton("ยกเลิก",null).setPositiveButton("ตรวจสอบ",(d,w)->verifyGuild(e.getText().toString().trim())).show();}
    void verifyGuild(String id){if(!id.matches("[0-9]{17,20}")){toast("รูปแบบ Server ID ไม่ถูกต้อง");return;}guild=id;api("GET","/guilds/"+id,null,r->{JSONObject g=new JSONObject(r);guild=g.optString("id");toast("เข้าเซิร์ฟเวอร์ "+g.optString("name")+" สำเร็จ");serverHome(g);});}
    void serverHome(JSONObject g){
        guild=g.optString("id");page("เซิร์ฟเวอร์",5);LinearLayout c=scrollBody();c.addView(heading(g.optString("name","Discord Server")));
        c.addView(text("SERVER ID  •  "+guild,12,MUTED));gap(c,12);
        c.addView(action("ดูช่องข้อความทั้งหมด",()->loadChannels()));gap(c,10);
        c.addView(subtleAction("กลับรายการเซิร์ฟเวอร์",()->serverPicker()));
        gap(c,8);c.addView(subtleAction("ข้อมูลเซิร์ฟเวอร์ / โหลดใหม่",()->verifyGuild(guild)));
    }
    void loadChannels(){
        page("ช่องในเซิร์ฟเวอร์",6);LinearLayout c=scrollBody();c.addView(heading("Channels"));c.addView(subtleAction("กลับเซิร์ฟเวอร์",()->verifyGuild(guild)));gap(c,10);
        api("GET","/guilds/"+guild+"/channels",null,r->{channels.clear();JSONArray a=new JSONArray(r);for(int i=0;i<a.length();i++)channels.add(a.getJSONObject(i));channels.sort((x,y)->x.optInt("position")-y.optInt("position"));
            LinearLayout list=col();String lastCategory="";for(JSONObject ch:channels){int type=ch.optInt("type");if(type==4){TextView cat=text("⌄  "+ch.optString("name").toUpperCase(),11,MUTED);cat.setTypeface(null,Typeface.BOLD);cat.setPadding(dp(4),dp(15),0,dp(6));list.addView(cat);continue;}
                if(type!=0&&type!=5&&type!=15)continue;String name=ch.optString("name"),id=ch.optString("id");TextView item=text((type==5?"▤  ":"#  ")+name+"     ›",15,TEXT);item.setPadding(dp(12),dp(13),dp(8),dp(13));item.setBackground(shape(PANEL,10));item.setOnClickListener(v->openChat(id,name));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(5);list.addView(item,p);
            }c.addView(list);
        });
    }

    void openChat(String id,String name){
        channel=id;channelName=name;replyTo=null;editId=null;page("# "+name,4);
        LinearLayout tools=row();tools.addView(subtleAction("‹ ช่อง",()->loadChannels()),new LinearLayout.LayoutParams(-2,-2));tools.addView(text("   "+name,15,TEXT),new LinearLayout.LayoutParams(0,-2,1));tools.addView(subtleAction("↻",()->loadMessages()));body.addView(tools);
        messageScroll=new ScrollView(this);messageScroll.setFillViewport(false);messages=col();messages.setPadding(dp(4),dp(10),dp(4),dp(10));messageScroll.addView(messages);body.addView(messageScroll,new LinearLayout.LayoutParams(-1,0,1));
        typingView=text("",12,MUTED);body.addView(typingView);
        LinearLayout bar=row();bar.setPadding(dp(4),dp(6),dp(4),dp(4));bar.setBackground(shape(PANEL,14));
        TextView attach=subtleAction("+",()->pickImage());bar.addView(attach);
        composer=field("ส่งข้อความใน #"+name,false);composer.setSingleLine(false);composer.setMinLines(1);composer.setMaxLines(4);bar.addView(composer,new LinearLayout.LayoutParams(0,-2,1));
        TextView send=action("➤",()->sendMessage());bar.addView(send);body.addView(bar);
        composer.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){}public void afterTextChanged(Editable e){if(e.length()>0&&System.currentTimeMillis()-typedAt>5000){typedAt=System.currentTimeMillis();api("POST","/channels/"+channel+"/typing",new byte[0],null,r->{});}}});
        loadMessages();startPolling();
    }
    void sendMessage(){
        String value=composer.getText().toString().trim();if(value.isEmpty())return;
        try{JSONObject j=new JSONObject().put("content",value);if(replyTo!=null&&editId==null)j.put("message_reference",new JSONObject().put("message_id",replyTo));
            String path="/channels/"+channel+"/messages"+(editId==null?"":"/"+editId);
            api(editId==null?"POST":"PATCH",path,j.toString().getBytes("UTF-8"),"application/json",r->{composer.setText("");replyTo=null;editId=null;composer.setHint("ส่งข้อความใน #"+channelName);hideKeyboard();loadMessages();});
        }catch(Exception e){toast("สร้างข้อความไม่สำเร็จ");}
    }
    void hideKeyboard(){try{((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(composer.getWindowToken(),0);}catch(Exception ignored){}}
    void pickImage(){Intent i=new Intent(Intent.ACTION_GET_CONTENT);i.setType("image/*");startActivityForResult(i,71);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=71||result!=RESULT_OK||data==null)return;
        try(InputStream in=getContentResolver().openInputStream(data.getData())){String mime=getContentResolver().getType(data.getData());if(mime==null)mime="image/jpeg";ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)out.write(b,0,n);
            RequestBody file=RequestBody.create(out.toByteArray(),MediaType.parse(mime));MultipartBody body=new MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("files[0]","upload."+(mime.contains("/")?mime.substring(mime.indexOf('/')+1):"jpg"),file).build();
            apiBody("POST","/channels/"+channel+"/messages",body,r->{toast("ส่งไฟล์แล้ว");loadMessages();});
        }catch(Exception e){toast("แนบไฟล์ไม่สำเร็จ");}
    }
    void startPolling(){stopPolling();poll=new Runnable(){public void run(){if(screen==4&&visible){loadMessages();ui.postDelayed(this,12000);}}};ui.postDelayed(poll,12000);}
    void stopPolling(){if(poll!=null)ui.removeCallbacks(poll);}
    void loadMessages(){
        String selected=channel;api("GET","/channels/"+selected+"/messages?limit=50",null,r->{if(screen!=4||!selected.equals(channel))return;boolean bottom=!messageScroll.canScrollVertically(1);messages.removeAllViews();JSONArray a=new JSONArray(r);
            for(int i=a.length()-1;i>=0;i--)renderMessage(a.getJSONObject(i));if(bottom)messageScroll.post(()->messageScroll.fullScroll(View.FOCUS_DOWN));
        });
    }
    void renderMessage(JSONObject m)throws Exception{
        JSONObject author=m.getJSONObject("author");String id=m.optString("id"),uid=author.optString("id"),name=author.optString("global_name",author.optString("username","Unknown")),raw=m.optString("content");
        LinearLayout card=col();card.setPadding(dp(10),dp(9),dp(10),dp(9));card.setBackground(shape(PANEL,12));
        LinearLayout head=row();TextView avatar=text(name.isEmpty()?"?":name.substring(0,1).toUpperCase(),13,Color.WHITE);avatar.setGravity(Gravity.CENTER);avatar.setBackground(shape(ACCENT,18));head.addView(avatar,new LinearLayout.LayoutParams(dp(30),dp(30)));
        LinearLayout meta=col();TextView authorView=text(name+(uid.equals(botId)?"  •  BOT":""),14,TEXT);authorView.setTypeface(null,Typeface.BOLD);meta.addView(authorView);
        String time=m.optString("timestamp");TextView stamp=text(formatTime(time)+(m.isNull("edited_timestamp")?"":"  •  แก้ไขแล้ว"),10,MUTED);meta.addView(stamp);LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(0,-2,1);mp.leftMargin=dp(8);head.addView(meta,mp);
        card.addView(head);
        if(!raw.isEmpty()){TextView content=text(raw,14,TEXT);content.setGravity(Gravity.TOP);content.setPadding(dp(38),dp(7),0,dp(4));content.setAutoLinkMask(Linkify.WEB_URLS|Linkify.EMAIL_ADDRESSES);content.setMovementMethod(LinkMovementMethod.getInstance());card.addView(content);}
        JSONArray attachments=m.optJSONArray("attachments");for(int i=0;attachments!=null&&i<attachments.length();i++){JSONObject f=attachments.getJSONObject(i);TextView file=text("▧  "+f.optString("filename","ไฟล์แนบ")+"  ↗",12,ACCENT);file.setPadding(dp(38),dp(5),0,dp(5));file.setOnClickListener(v->openUrl(f.optString("url")));card.addView(file);}
        JSONArray embeds=m.optJSONArray("embeds");for(int i=0;embeds!=null&&i<embeds.length();i++){JSONObject e=embeds.getJSONObject(i);String desc=e.optString("title")+(e.optString("description").isEmpty()?"":"\n"+e.optString("description"));if(!desc.isEmpty()){TextView ev=text(desc,12,MUTED);ev.setPadding(dp(38),dp(4),0,dp(4));card.addView(ev);}}
        JSONArray reactions=m.optJSONArray("reactions");if(reactions!=null&&reactions.length()>0){LinearLayout rr=row();for(int i=0;i<reactions.length();i++){JSONObject x=reactions.getJSONObject(i);String emoji=x.optJSONObject("emoji")==null?"?":x.getJSONObject("emoji").optString("name");TextView chip=text(emoji+" "+x.optInt("count"),12,TEXT);chip.setPadding(dp(8),dp(5),dp(8),dp(5));chip.setBackground(shape(PANEL2,8));chip.setOnClickListener(v->react(id,emoji));LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.rightMargin=dp(5);rr.addView(chip,rp);}card.addView(rr);}
        card.setOnLongClickListener(v->{messageMenu(id,name,raw,uid.equals(botId));return true;});
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);messages.addView(card,p);
    }
    String formatTime(String iso){try{java.text.SimpleDateFormat in=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US);Date d=in.parse(iso.substring(0,19));return new SimpleDateFormat("dd MMM  HH:mm",Locale.getDefault()).format(d);}catch(Exception e){return iso;}}
    void openUrl(String u){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u)));}catch(Exception e){toast("เปิดลิงก์ไม่ได้");}}
    void messageMenu(String id,String author,String raw,boolean mine){
        ArrayList<String> opts=new ArrayList<>(Arrays.asList("ตอบกลับ","คัดลอกข้อความ","👍","❤️","😂","เพิ่ม Reaction"));
        if(mine){opts.add("แก้ไขข้อความ");opts.add("ลบข้อความ");}
        String path="/channels/"+channel+"/messages/"+id;
        new AlertDialog.Builder(this).setItems(opts.toArray(new String[0]),(d,i)->{String a=opts.get(i);
            if(a.equals("ตอบกลับ")){replyTo=id;editId=null;composer.setHint("ตอบกลับ "+author);}
            else if(a.equals("คัดลอกข้อความ")){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("message",raw));toast("คัดลอกแล้ว");}
            else if(a.equals("แก้ไขข้อความ")){editId=id;replyTo=null;composer.setText(raw);composer.setHint("แก้ไขข้อความ");composer.requestFocus();}
            else if(a.equals("ลบข้อความ"))new AlertDialog.Builder(this).setMessage("ยืนยันลบข้อความนี้?").setPositiveButton("ลบ",(x,y)->api("DELETE",path,null,r->loadMessages())).setNegativeButton("ยกเลิก",null).show();
            else if(a.equals("เพิ่ม Reaction")){EditText e=field("Emoji เช่น ⭐ หรือ :custom:",false);new AlertDialog.Builder(this).setTitle("Reaction").setView(e).setPositiveButton("เพิ่ม",(x,y)->react(id,e.getText().toString())).show();}
            else react(id,a);
        }).show();
    }
    void react(String id,String emoji){api("PUT","/channels/"+channel+"/messages/"+id+"/reactions/"+Uri.encode(emoji)+"/@me",new byte[0],null,r->loadMessages());}

    void settings(){
        page("การตั้งค่า",7);LinearLayout c=scrollBody();c.addView(heading("Bot settings"));
        c.addView(text("สถานะปัจจุบัน: "+status,14,MUTED));gap(c,10);c.addView(action("เปลี่ยนสถานะบอท",()->chooseStatus()));gap(c,10);
        c.addView(subtleAction("สลับบัญชีบอท",()->{disconnectGateway();accountPicker();}));
        gap(c,10);c.addView(subtleAction("ออกจากบัญชีนี้",()->new AlertDialog.Builder(this).setMessage("นำบัญชีนี้ออกจากเครื่อง?").setNegativeButton("ยกเลิก",null).setPositiveButton("นำออก",(d,w)->{JSONObject a=accounts();a.remove(profileId);saveAccounts(a);disconnectGateway();token="";botId="";botName="";profileId="";prefs.edit().remove("active_profile").apply();accountPicker();}).show()));
        gap(c,18);c.addView(text("Token ถูกเข้ารหัสด้วย Android Keystore ในเครื่องนี้ แต่การเข้ารหัสไม่ได้ทำให้ Token ปลอดภัยหากอุปกรณ์ถูกเข้าถึงโดยผู้อื่น",12,MUTED));
    }
    void chooseStatus(){String[] values={"online","idle","dnd","invisible"};new AlertDialog.Builder(this).setTitle("สถานะบอท").setItems(values,(d,i)->{status=values[i];prefs.edit().putString("status",status).apply();sendPresence();settings();}).show();}
    void sendPresence(){try{if(socket!=null)socket.send(new JSONObject().put("op",3).put("d",new JSONObject().put("since",JSONObject.NULL).put("activities",new JSONArray()).put("status",status).put("afk",false)).toString());}catch(Exception ignored){}}
    void globalMenu(){String[] a={"ภาพรวมบัญชี","เซิร์ฟเวอร์","ช่องข้อความ","ตั้งค่า","บัญชีบอท"};new AlertDialog.Builder(this).setItems(a,(d,i)->{if(i==0)accountHome();else if(i==1)serverPicker();else if(i==2)loadChannels();else if(i==3)settings();else accountPicker();}).show();}

    void connectGateway(){
        if(socket!=null||!visible||token.isEmpty())return;gatewayReady=false;
        Request request=new Request.Builder().url("wss://gateway.discord.gg/?v=10&encoding=json").build();
        socket=http.newWebSocket(request,new WebSocketListener(){
            @Override public void onMessage(WebSocket ws,String s){ui.post(()->gateway(ws,s));}
            @Override public void onFailure(WebSocket ws,Throwable t,Response r){ui.post(()->scheduleReconnect(ws));}
            @Override public void onClosed(WebSocket ws,int code,String reason){ui.post(()->{if(socket==ws)socket=null;if(visible&&!token.isEmpty())scheduleReconnect(null);});}
            @Override public void onClosing(WebSocket ws,int code,String reason){ws.close(1000,null);}
        });
    }
    void gateway(WebSocket ws,String raw){
        if(ws!=socket)return;
        try{JSONObject m=new JSONObject(raw);if(!m.isNull("s"))sequence=m.get("s");int op=m.optInt("op");
            if(op==10){heartbeatMs=m.getJSONObject("d").getLong("heartbeat_interval");heartbeatAck=true;
                heartbeat=new Runnable(){public void run(){if(socket!=ws)return;if(!heartbeatAck){scheduleReconnect(ws);return;}heartbeatAck=false;try{ws.send(new JSONObject().put("op",1).put("d",sequence).toString());}catch(Exception e){scheduleReconnect(ws);return;}ui.postDelayed(this,heartbeatMs);}};ui.postDelayed(heartbeat,heartbeatMs/2);
                JSONObject props=new JSONObject().put("os","android").put("browser","BotChat").put("device","BotChat");
                int intents=1|512|1024|2048|32768;
                ws.send(new JSONObject().put("op",2).put("d",new JSONObject().put("token",token).put("intents",intents).put("properties",props).put("presence",new JSONObject().put("since",JSONObject.NULL).put("activities",new JSONArray()).put("status",status).put("afk",false))).toString());
            }else if(op==1){ws.send(new JSONObject().put("op",1).put("d",sequence).toString());}
            else if(op==11){heartbeatAck=true;}
            else if(op==7||op==9){scheduleReconnect(ws);}
            else if(op==0){String type=m.optString("t");JSONObject d=m.optJSONObject("d");if(d==null)return;
                if(type.equals("READY")){gatewayReady=true;reconnects=0;JSONArray list=d.optJSONArray("guilds");if(list!=null)for(int i=0;i<list.length();i++)cacheGuild(list.optJSONObject(i));}
                else if(type.equals("GUILD_CREATE"))cacheGuild(d);
                else if(type.equals("GUILD_DELETE")){guilds.remove(d.optString("id"));saveGuildCache();}
                if(screen==4&&channel.equals(d.optString("channel_id"))){if(type.equals("TYPING_START"))typingView.setText("มีคนกำลังพิมพ์...");if(type.startsWith("MESSAGE_"))loadMessages();}
            }
        }catch(Exception ignored){}
    }
    void cacheGuild(JSONObject partial){
        if(partial==null)return;String id=partial.optString("id");if(id.isEmpty())return;
        api("GET","/guilds/"+id,null,r->{JSONObject full=new JSONObject(r);guilds.put(id,full);saveGuildCache();});
    }
    void scheduleReconnect(WebSocket ws){
        if(ws!=null&&socket!=ws)return;disconnectGateway();if(!visible||token.isEmpty())return;
        if(reconnectTask!=null)ui.removeCallbacks(reconnectTask);long delay=Math.min(30000,3000L*(++reconnects));
        reconnectTask=()->connectGateway();ui.postDelayed(reconnectTask,delay);
    }
    void disconnectGateway(){if(heartbeat!=null)ui.removeCallbacks(heartbeat);if(reconnectTask!=null)ui.removeCallbacks(reconnectTask);if(socket!=null){WebSocket old=socket;socket=null;old.close(1000,"switch account");}sequence=JSONObject.NULL;gatewayReady=false;}

    void api(String method,String path,byte[] data,Done done){api(method,path,data,null,done);}
    void api(String method,String path,byte[] data,String type,Done done){
        RequestBody b=data==null?null:RequestBody.create(data,type==null?null:MediaType.parse(type));apiBody(method,path,b,done);
    }
    void apiBody(String method,String path,RequestBody body,Done done){
        int requestGeneration=generation;
        Request.Builder b=new Request.Builder().url(API+path).header("Authorization","Bot "+token).header("User-Agent","DiscordBot (https://github.com/KonthaiKoi/mod, 3.0)");
        if(body!=null)b.method(method,body);else if(method.equals("GET")||method.equals("DELETE"))b.method(method,null);else b.method(method,RequestBody.create(new byte[0],null));
        http.newCall(b.build()).enqueue(new Callback(){
            public void onFailure(Call call,IOException e){ui.post(()->{if(requestGeneration==generation)toast("เชื่อมต่อ Discord ไม่สำเร็จ ตรวจอินเทอร์เน็ตแล้วลองอีกครั้ง");});}
            public void onResponse(Call call,Response response)throws IOException{try(ResponseBody rb=response.body()){String content=rb==null?"":rb.string();int code=response.code();ui.post(()->{if(requestGeneration!=generation)return;try{
                if(code==401)toast("Token ไม่ถูกต้องหรือหมดอายุ");
                else if(code==403)toast("บอทไม่มีสิทธิ์เข้าถึงข้อมูลนี้");
                else if(code==404)toast("ไม่พบเซิร์ฟเวอร์ ช่อง หรือข้อความ");
                else if(code==429)toast("Discord จำกัดคำขอชั่วคราว กรุณารอสักครู่");
                else if(code>=400)toast("Discord API Error "+code);
                else if(done!=null)done.run(content);
            }catch(Exception e){toast("อ่านข้อมูลจาก Discord ไม่สำเร็จ");}});}}
        });
    }
    @Override public void onBackPressed(){if(screen==4)loadChannels();else if(screen==6)verifyGuild(guild);else if(screen==5)serverPicker();else if(screen==3||screen==7)accountHome();else if(screen==2)accountPicker();else super.onBackPressed();}
}
