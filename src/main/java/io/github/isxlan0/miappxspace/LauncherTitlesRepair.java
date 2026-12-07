package io.github.isxlan0.miappxspace;

import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import java.io.File;
import java.util.*;

/** Root-only repair: write custom clone names into the launcher's persisted
 *  favorites.title so cloned icons render the requested name. The native title
 *  hook only affects label resolution at load time; HyperOS caches the title in
 *  its database, so icons created before a rename keep the stock label forever. */
final class LauncherTitlesRepair {
    static final File DATABASES=new File("/data/user_de/0/com.miui.home/databases");

    static void databases(File dir,List<File> out)throws Exception{
        File[] files=dir.listFiles();if(files==null)return;
        for(File f:files){
            String canonical=f.getCanonicalPath();
            if(!canonical.startsWith(DATABASES.getCanonicalPath()+File.separator))throw new Exception("Path escaped: "+canonical);
            if(f.isDirectory())databases(f,out);
            else if(f.getName().startsWith("launcher")&&f.getName().endsWith(".db"))out.add(f);
        }
    }

    /** Return the rows that would change: id -> current title. */
    static Map<Long,String> plan(SQLiteDatabase db,String pkg,int user,String title)throws Exception{
        LinkedHashMap<Long,String> rows=new LinkedHashMap<>();
        // Intent URIs look like "#Intent;component=com.foo/.Bar;i.profile=996;end".
        // Intent.parseUri drops the package for relative component classes, so match
        // the raw string instead (verified against the live database).
        String token="i.profile="+user+";";
        try(Cursor c=db.query("favorites",new String[]{"_id","intent","title"},"itemType=0 AND intent IS NOT NULL",null,null,null,null)){
            while(c.moveToNext()){
                String intent=c.getString(1);
                if(intent==null||!intent.contains(pkg)||!intent.contains(token))continue;
                if(c.getInt(0)<0)continue;
                String current=c.getString(2);
                if(title.equals(current))continue;
                rows.put(c.getLong(0),current);
            }
        }
        return rows;
    }

    static int apply(String pkg,int user,String title)throws Exception{
        if(android.os.Process.myUid()!=0)throw new SecurityException("Root required for launcher title repair");
        ArrayList<File> files=new ArrayList<>();databases(DATABASES,files);Collections.sort(files);
        Map<File,Map<Long,String>> changes=new LinkedHashMap<>();int total=0;
        for(File f:files)try(SQLiteDatabase db=SQLiteDatabase.openDatabase(f.getPath(),null,SQLiteDatabase.OPEN_READONLY)){
            Map<Long,String> rows=plan(db,pkg,user,title);
            if(!rows.isEmpty()){changes.put(f,rows);total+=rows.size();}
        }
        if(total==0){System.out.println("No launcher title to repair for "+pkg+" user "+user);return 0;}
        // Stop the native desktop before writing; its in-memory model otherwise restores rows.
        Control.run("/system/bin/am","force-stop","--user","0","com.miui.home");
        boolean runtimeStopped=false;
        try{
            if("running".equals(Control.run("/system/bin/getprop","init.svc.hyos_spawner"))){
                Control.run("/system/bin/setprop","ctl.stop","hyos_spawner");runtimeStopped=true;
            }
            for(int i=0;i<40;i++){
                java.lang.Process child=new ProcessBuilder("/system/bin/pidof","com.miui.home").start();
                if(child.waitFor()!=0)break;
                if(i==39)throw new Exception("Launcher still running; refusing database writes");
                SystemClock.sleep(100);
            }
            int updated=0;
            for(Map.Entry<File,Map<Long,String>> entry:changes.entrySet())
                try(SQLiteDatabase db=SQLiteDatabase.openDatabase(entry.getKey().getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
                    db.beginTransaction();
                    try{
                        for(Long id:entry.getValue().keySet())
                            updated+=db.update("favorites",contentValues(title),"_id=?",new String[]{Long.toString(id)});
                        db.setTransactionSuccessful();
                    }finally{db.endTransaction();}
                }
            System.out.println("Updated launcher titles: "+updated);
            return updated;
        }finally{
            if(runtimeStopped)Control.run("/system/bin/setprop","ctl.start","hyos_spawner");
            Control.run("/system/bin/am","start","--user","0","-a","android.intent.action.MAIN","-c","android.intent.category.HOME");
        }
    }

    private static android.content.ContentValues contentValues(String title){
        android.content.ContentValues values=new android.content.ContentValues();
        values.put("title",title);return values;
    }
}
