package io.github.isxlan0.permissionprobe;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

/** No root, no picker, no network: results are measured using this process's real UID. */
public final class ProbeActivity extends Activity {
    private LinearLayout content;
    private TextView status;
    private final List<String> events=new java.util.concurrent.CopyOnWriteArrayList<>();
    private boolean running;
    private boolean rescan;
    private final Map<String,Button> permissionButtons=new HashMap<>();
    private static final String PREFIX="MiApp-permission-probe-";

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);content.setPadding(24,24,24,24);
        scroll.addView(content);setContentView(scroll);
        status=new TextView(this);status.setTextIsSelectable(true);content.addView(status);
        button("刷新权限与直接读取测试",this::scan);
        button("生成本应用测试图片",this::seed);
        button("照片与视频授权",()->requestPermissions(new String[]{"android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO","android.permission.READ_MEDIA_VISUAL_USER_SELECTED"},1));
        String[][] settings={
            {"所有文件访问","android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION"},
            {"悬浮窗","android.settings.action.MANAGE_OVERLAY_PERMISSION"},
            {"修改系统设置","android.settings.action.MANAGE_WRITE_SETTINGS"},
            {"安装未知应用","android.settings.MANAGE_UNKNOWN_APP_SOURCES"},
            {"使用情况访问","android.settings.USAGE_ACCESS_SETTINGS"},
            {"精确闹钟","android.settings.REQUEST_SCHEDULE_EXACT_ALARM"},
            {"全屏通知","android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT"},
            {"勿扰模式","android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS"},
            {"电池优化豁免","android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"},
            {"应用详情与权限管理","android.settings.APPLICATION_DETAILS_SETTINGS"}
        };
        for(String[] setting:settings)button(setting[0],()->open(setting[1]));
        button("复制完整报告",()->{
            try{String report=new String(java.nio.file.Files.readAllBytes(new File(getFilesDir(),"report.json").toPath()),java.nio.charset.StandardCharsets.UTF_8);
                ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("权限诊断",report));
            }catch(Exception e){event(e.toString());}
        });
        TextView hint=new TextView(this);hint.setText("以下逐项发起运行时权限请求。签名/特权权限会在报告中标为普通应用不可申请；特殊权限需打开上面的系统页面。拒绝或未请求不等于模块故障。");content.addView(hint);
        try{
            String[] names=getPackageManager().getPackageInfo(getPackageName(),PackageManager.GET_PERMISSIONS).requestedPermissions;
            Arrays.sort(names);
            for(String name:names)try{
                PermissionInfo info=getPackageManager().getPermissionInfo(name,0);
                if((info.protectionLevel&PermissionInfo.PROTECTION_MASK_BASE)==PermissionInfo.PROTECTION_DANGEROUS){
                    Button button=button(name.substring("android.permission.".length()),()->request(name));permissionButtons.put(name,button);
                }
            }catch(PackageManager.NameNotFoundException ignored){}
        }catch(Exception e){event(e.toString());}
        command(getIntent());
    }
    private Button button(String title,Runnable action){Button b=new Button(this);b.setText(title);b.setOnClickListener(v->action.run());content.addView(b);return b;}
    private void event(String message){events.add(message);android.util.Log.i("MiAppPermissionProbe",message);}
    private void request(String name){try{
        if(checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED){
            Toast.makeText(this,"该权限已授权，系统不会重复弹窗；可到应用详情的权限管理中撤销后再测。",Toast.LENGTH_LONG).show();return;
        }
        // Android requires coarse and fine to be requested together.
        String[] names=name.equals("android.permission.ACCESS_FINE_LOCATION")?
            new String[]{"android.permission.ACCESS_COARSE_LOCATION",name}:new String[]{name};
        event("request "+Arrays.toString(names));requestPermissions(names,1);
    }catch(Exception e){event(e.toString());scan();}}
    private void open(String action){try{startActivity(new Intent(action,Uri.parse("package:"+getPackageName())));}
        catch(Exception e){event(action+": "+e);scan();}}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);command(intent);}
    private void command(Intent intent){
        String request=intent.getStringExtra("request");if(request!=null&&request.startsWith("android.permission."))request(request);
        String settings=intent.getStringExtra("settings");if(settings!=null&&settings.startsWith("android.settings."))open(settings);
        if(intent.getBooleanExtra("seed",false))seed();
        scan();
    }
    @Override protected void onResume(){super.onResume();permissionLabels();scan();}
    private void permissionLabels(){for(Map.Entry<String,Button> entry:permissionButtons.entrySet()){
        String name=entry.getKey();entry.getValue().setText((checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED?"已授权 · ":"未授权 · ")+name.substring("android.permission.".length()));
    }}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        for(int i=0;i<permissions.length;i++)event(permissions[i]+" request result="+(grants[i]==PackageManager.PERMISSION_GRANTED));permissionLabels();scan();
    }
    private void seed(){
        int user=android.os.Process.myUid()/100000;Uri uri=null;
        try{
            ContentValues values=new ContentValues();values.put(MediaStore.Images.Media.DISPLAY_NAME,PREFIX+user+".png");
            values.put(MediaStore.Images.Media.MIME_TYPE,"image/png");values.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/MiAppPermissionProbe");
            values.put(MediaStore.Images.Media.IS_PENDING,1);
            uri=getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
            if(uri==null)throw new IOException("MediaStore insert returned null");
            try(OutputStream out=getContentResolver().openOutputStream(uri)){
                Bitmap bitmap=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888);bitmap.eraseColor(0xff336699);
                if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG write failed");bitmap.recycle();
            }
            values.clear();values.put(MediaStore.Images.Media.IS_PENDING,0);getContentResolver().update(uri,values,null,null);
            event("seed="+uri);
        }catch(Exception e){if(uri!=null)getContentResolver().delete(uri,null,null);event("seed failed: "+e);}scan();
    }
    private synchronized void scan(){
        if(running){rescan=true;return;}running=true;
        new Thread(()->{
            String text;
            try{
                JSONObject report=new JSONObject();int uid=android.os.Process.myUid();
                report.put("uid",uid).put("user",uid/100000).put("sdk",Build.VERSION.SDK_INT)
                    .put("fingerprint",Build.FINGERPRINT).put("time",System.currentTimeMillis());
                JSONArray permissions=new JSONArray();PackageManager pm=getPackageManager();
                for(String name:pm.getPackageInfo(getPackageName(),PackageManager.GET_PERMISSIONS).requestedPermissions){
                    JSONObject entry=new JSONObject().put("permission",name).put("granted",checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED);
                    try{PermissionInfo info=pm.getPermissionInfo(name,0);int base=info.protectionLevel&PermissionInfo.PROTECTION_MASK_BASE;
                        boolean special=Arrays.asList("MANAGE_EXTERNAL_STORAGE","SYSTEM_ALERT_WINDOW","WRITE_SETTINGS","REQUEST_INSTALL_PACKAGES",
                            "PACKAGE_USAGE_STATS","SCHEDULE_EXACT_ALARM","USE_FULL_SCREEN_INTENT","ACCESS_NOTIFICATION_POLICY",
                            "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS").contains(name.substring("android.permission.".length()));
                        entry.put("protectionLevel",info.protectionLevel).put("type",special?"special access":base==0?"normal":base==1?"runtime":"signature/privileged or role; not user-grantable");
                        entry.put("appOp",AppOpsManager.permissionToOp(name));
                    }catch(PackageManager.NameNotFoundException e){entry.put("type","not provided by this ROM");}
                    permissions.put(entry);
                }
                report.put("permissions",permissions);
                JSONObject special=new JSONObject();
                special.put("allFiles",Environment.isExternalStorageManager()).put("overlay",Settings.canDrawOverlays(this))
                    .put("writeSettings",Settings.System.canWrite(this)).put("unknownSources",pm.canRequestPackageInstalls())
                    .put("exactAlarms",getSystemService(AlarmManager.class).canScheduleExactAlarms())
                    .put("notificationPolicy",getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted())
                    .put("fullScreenIntent",getSystemService(NotificationManager.class).canUseFullScreenIntent())
                    .put("ignoreBatteryOptimizations",getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()));
                AppOpsManager ops=getSystemService(AppOpsManager.class);
                special.put("usageAccessMode",ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,uid,getPackageName()));
                report.put("special",special);report.put("media",media());report.put("files",files());
                report.put("events",new JSONArray(new ArrayList<>(events)));
                text=report.toString(2);
                try(FileOutputStream out=openFileOutput("report.json",MODE_PRIVATE)){out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            }catch(Exception e){text=e.toString();}
            String shown=text;runOnUiThread(()->{
                try{JSONObject report=new JSONObject(shown);status.setText("UID="+android.os.Process.myUid()+" 用户="+android.os.Process.myUid()/100000
                    +"\n所有文件访问："+report.getJSONObject("special").getBoolean("allFiles")
                    +"\n媒体查询："+report.getJSONObject("media").toString()
                    +"\n完整报告保存在 files/report.json，可复制或用 adb run-as 导出。");}
                catch(Exception e){status.setText(shown);}
                running=false;if(rescan){rescan=false;scan();}
            });
        },"permission-probe").start();
    }
    private JSONObject media()throws JSONException{
        JSONObject result=new JSONObject();
        for(String kind:new String[]{"images","video","audio"}){
            JSONObject data=new JSONObject();Uri collection=Uri.parse("content://media/external/"+kind+"/media");
            try(Cursor cursor=getContentResolver().query(collection,new String[]{"_id","_display_name","_data"},null,null,null)){
                if(cursor==null)throw new IOException("query returned null");
                data.put("count",cursor.getCount());JSONArray fixtures=new JSONArray();
                while(cursor.moveToNext()){
                    String name=cursor.getString(1);if(name==null||!name.startsWith(PREFIX))continue;
                    JSONObject item=new JSONObject().put("name",name);String path=cursor.getString(2);
                    item.put("path",path);
                    try(InputStream in=getContentResolver().openInputStream(ContentUris.withAppendedId(collection,cursor.getLong(0)))){item.put("contentRead",in.read()>=0);}
                    catch(Exception e){item.put("contentError",e.toString());}
                    try(InputStream in=new FileInputStream(path)){item.put("fileRead",in.read()>=0);}
                    catch(Exception e){item.put("fileError",e.toString());}fixtures.put(item);
                }
                data.put("fixtures",fixtures);
            }catch(Exception e){data.put("error",e.toString());}result.put(kind,data);
        }return result;
    }
    private JSONObject files()throws JSONException{
        JSONObject result=new JSONObject();File root=Environment.getExternalStorageDirectory();result.put("root",root.getPath());
        for(int user:new int[]{0,999,998,997,996,995,994}){
            File f=new File("/storage/emulated/"+user+"/Pictures/MiAppPermissionProbe/"+PREFIX+user+".png");
            JSONObject item=new JSONObject();try(InputStream in=new FileInputStream(f)){item.put("read",in.read()>=0);}
            catch(Exception e){item.put("error",e.toString());}result.put(Integer.toString(user),item);
        }
        File directory=new File(root,"Pictures/MiAppPermissionProbe");String[] names=directory.list();
        result.put("fixtureDirectoryList",names==null?JSONObject.NULL:new JSONArray(Arrays.asList(names)));
        File document=new File("/storage/emulated/0/Download/MiApp-permission-probe.txt");
        try(InputStream in=new FileInputStream(document)){result.put("ownerDocumentRead",in.read()>=0);}
        catch(Exception e){result.put("ownerDocumentError",e.toString());}
        return result;
    }
}
