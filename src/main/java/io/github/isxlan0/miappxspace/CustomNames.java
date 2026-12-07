package io.github.isxlan0.miappxspace;

import android.os.IBinder;
import android.system.Os;
import java.io.*;
import java.util.*;

/** Custom clone display names, keyed by "package<tab>userId". Written either by
 * the launcher process (its own files dir) or root; readable by native Runtime. */
final class CustomNames {
    static final File DIRECTORY=new File("/data/user_de/0/com.miui.home/files");
    static final File FILE=new File(DIRECTORY,"miapp-custom-names.tsv");
    static String sanitize(String name){
        if(name==null)return null;
        String safe=name.replace('\t',' ').replace('\r',' ').replace('\n',' ').trim();
        if(safe.isEmpty())return null;
        try{
            if(safe.getBytes("UTF-8").length>4096)throw new IllegalArgumentException("名称过长（上限 4096 字节）");
        }catch(UnsupportedEncodingException e){throw new IllegalStateException(e);}
        return safe;
    }
    private static int homeUid(){
        int self=android.os.Process.myUid();
        if(self!=0)return self;
        // The CLI (root) has no reliable binder PM context here; the launcher
        // owns its files directory, so inherit that uid for the written file.
        try{return (int)(android.system.Os.stat(DIRECTORY.getPath()).st_uid);}catch(Exception e){return 1000;}
    }
    static String get(String pkg,int user){
        String want=pkg+"\t"+user+"\t";
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(FILE),"UTF-8"))){
            String line;
            while((line=in.readLine())!=null)if(line.startsWith(want))return line.substring(want.length());
        }catch(IOException ignored){}
        return null;
    }
    static void set(String pkg,int user,String name)throws Exception{
        int uid=android.os.Process.myUid(),home=homeUid();
        if(uid!=0&&uid!=home)throw new SecurityException("Only the launcher process or root may edit clone names");
        if(!DIRECTORY.isDirectory())throw new IOException("Launcher files directory unavailable");
        String safe=sanitize(name),want=pkg+"\t"+user+"\t";
        TreeSet<String> rows=new TreeSet<>();
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(FILE),"UTF-8"))){
            String line;
            while((line=in.readLine())!=null)if(!line.startsWith(want))rows.add(line);
        }catch(IOException ignored){}
        if(safe!=null)rows.add(want+safe);
        File temp=File.createTempFile("miapp-names-",".tmp",DIRECTORY);
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){
                for(String key:rows)out.write((key+"\n").getBytes("UTF-8"));
                out.getFD().sync();
            }
            if(uid==0){
                Os.chown(temp.getPath(),home,home);
                try{Reflect.call(Class.forName("android.os.SELinux"),"restorecon",temp.getPath());}catch(Throwable ignored){}
            }
            Os.chmod(temp.getPath(),0600);
            Os.rename(temp.getPath(),FILE.getPath());
        }finally{temp.delete();}
    }
    /** Full rebuild from the registry (root sync); rows are "pkg\tuser\tname". */
    static void replaceAll(java.util.List<String> rows)throws Exception{
        int uid=android.os.Process.myUid(),home=homeUid();
        if(uid!=0)throw new SecurityException("Only root may rebuild the clone name map");
        if(!DIRECTORY.isDirectory())throw new IOException("Launcher files directory unavailable");
        java.util.TreeSet<String> sorted=new java.util.TreeSet<>(rows);
        File temp=File.createTempFile("miapp-names-",".tmp",DIRECTORY);
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){
                for(String key:sorted)out.write((key+"\n").getBytes("UTF-8"));
                out.getFD().sync();
            }
            Os.chown(temp.getPath(),home,home);
            try{Reflect.call(Class.forName("android.os.SELinux"),"restorecon",temp.getPath());}catch(Throwable ignored){}
            Os.chmod(temp.getPath(),0600);
            Os.rename(temp.getPath(),FILE.getPath());
        }finally{temp.delete();}
    }
}
