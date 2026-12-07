package io.github.isxlan0.miappxspace;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.ResultReceiver;

/** Runs inside com.miui.home: the only process that may write its own files dir.
 * Securitycore's UI sends rename/query broadcasts here; a token plus sender-UID
 * check gates access, and the desktop restarts itself after a rename so the
 * native Runtime re-serializes icon titles. */
final class LauncherRename {
    static final String ACTION_RENAME="io.github.isxlan0.miappxspace.RENAME_CLONE";
    static final String ACTION_QUERY="io.github.isxlan0.miappxspace.QUERY_CLONE_NAME";
    static final String TOKEN="io.github.isxlan0.miappxspace.rename.v1";
    private static volatile boolean registered=false;
    static void install(ClassLoader loader)throws Throwable{
        if(registered)return;
        Hooks.hookAllMethods(Application.class,"attach",new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(registered||m.args.length==0||!(m.args[0] instanceof Context))return;
                register((Context)m.args[0]);
            }
        });
    }
    private static void handle(Context c,Intent intent,ResultReceiver result){
        try{
            String action=intent.getAction(),pkg=intent.getStringExtra("pkg");
            int user=intent.getIntExtra("user",-1);
            if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches()||user<900||user>999)
                throw new IllegalArgumentException("Invalid rename target");
            Bundle reply=new Bundle();
            if(ACTION_RENAME.equals(action)){
                CustomNames.set(pkg,user,intent.getStringExtra("name"));
                reply.putString("name",CustomNames.get(pkg,user));
            }else{
                reply.putString("name",CustomNames.get(pkg,user));
            }
            if(result!=null)result.send(0,reply);
            // Icons persist through the native Runtime; relaunch the desktop to re-render.
            if(ACTION_RENAME.equals(action))new Handler(Looper.getMainLooper()).postDelayed(()->Process.killProcess(Process.myPid()),600);
        }catch(Throwable e){
            if(result!=null){Bundle error=new Bundle();error.putString("error",e.toString());result.send(1,error);}
        }
    }
    private static synchronized void register(Context context){
        if(registered)return;
        try{
            IntentFilter filter=new IntentFilter(ACTION_RENAME);filter.addAction(ACTION_QUERY);
            BroadcastReceiver receiver=new BroadcastReceiver(){
                @Override public void onReceive(Context c,Intent intent){
                    int sender=getSentFromUid();
                    if(!TOKEN.equals(intent.getStringExtra("token"))||(sender!=Process.SYSTEM_UID&&sender!=0))return;
                    ResultReceiver result=(ResultReceiver)intent.getParcelableExtra("reply",ResultReceiver.class);
                    PendingResult pending=goAsync();
                    new Thread(()->{try{handle(c,intent,result);}finally{pending.finish();}},"MiAppRename").start();
                }
            };
            context.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED);
            registered=true;
            Hooks.log(ProfileHook.TAG+": clone rename receiver registered");
        }catch(Throwable e){Hooks.log(ProfileHook.TAG+": clone rename receiver failed "+e);}
    }
}
