package io.github.isxlan0.miappxspace;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import dalvik.system.PathClassLoader;
import java.util.*;

/** Runs production routing callbacks against a fake resolver and real Android Intent/PM APIs. */
public final class CloneRoutingDeviceTest {
    public static final class Request {
        public int callingUid,realCallingUid;
        Request(int callingUid,int realCallingUid){this.callingUid=callingUid;this.realCallingUid=realCallingUid;}
    }
    static HookCallback.Param scope(int effectiveUid,int realUid)throws Throwable{
        HookCallback.Param p=new HookCallback.Param();p.args=new Object[]{new Request(effectiveUid,realUid)};
        RoutingIdentity.scope.beforeHookedMethod(p);return p;
    }
    public static final class Manager {
        public static final Collection<String> sCrossUserCallingPackagesWhiteList=new HashSet<>();
        public static final Collection<String> sCrossUserAimPackagesWhiteList=new HashSet<>();
        public static final Collection<String> sPublicActionList=new HashSet<>();
        int resolved=-1;
        public boolean isPublicIntent(Intent intent,String caller,ActivityInfo info){return true;}
        public boolean checkCallXSpacePermission(String caller){return false;}
        public boolean isHideApp(String pkg){return false;}
        public Intent getResolverActivity(Intent intent,String pkg,int request,String calling){
            return new Intent("resolver").putExtra("original",intent);
        }
        public ActivityInfo resolveActivity(Intent intent,Object supervisor,String type,int flags,Object profiler,int user,int uid,int pid){
            resolved=user;ActivityInfo info=new ActivityInfo();info.applicationInfo=new ApplicationInfo();info.applicationInfo.uid=user*100000+12345;return info;
        }
    }
    public static final class Packages {
        public ApplicationInfo getApplicationInfo(String pkg,long flags,int user){
            if("example.single.provider".equals(pkg)&&user!=0)return null;
            ApplicationInfo info=new ApplicationInfo();info.packageName=pkg;info.flags=ApplicationInfo.FLAG_INSTALLED;info.uid=user*100000+12345;return info;
        }
    }
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static HookCallback.Param launch(Manager manager,String from,int source,String to,int target,boolean selected)throws Throwable{
        Intent intent=new Intent("example.AUTH").setComponent(new ComponentName(to,to+".Entry"));
        if(selected)intent.putExtra("android.intent.extra.xspace_userid_selected",true);
        ActivityInfo info=new ActivityInfo();info.packageName=to;
        HookCallback.Param p=new HookCallback.Param();p.thisObject=manager;p.args=new Object[]{null,info,intent,false,-1,target,from,source,null};
        ProfileRouting.check(p);return p;
    }
    static void resolve(Manager manager,Intent intent,int source,int target,int expected)throws Throwable{
        HookCallback.Param p=new HookCallback.Param();p.thisObject=manager;
        p.args=new Object[]{null,intent,null,null,null,0,target,"example.client",source,1234};
        ProfileRouting.resolve(p);check(manager.resolved==expected,"resolved actual user="+expected+" instead of "+manager.resolved);
        check(((ActivityInfo)p.getResult()).applicationInfo.uid/100000==expected,"resolved UID belongs to target");
    }
    public static void main(String[] args)throws Throwable{
        ProfileBackend.ums=ProfileBackend.service("user","android.os.IUserManager");ProfileBackend.pm=new Packages();
        Manager manager=new Manager();
        for(int from:new int[]{0,999,998,997,996,995,994})for(int to:new int[]{998,997,996,995,994}){
            check(ProfileRouting.crossUser(from,to)&&ProfileRouting.crossUser(to,from),"registered clone cross-user pair");
        }
        check(!ProfileRouting.crossUser(10,998)&&!ProfileRouting.crossUser(998,10),"second/work spaces remain outside clone routing");
        for(String provider:new String[]{"com.eg.android.AlipayGphone","com.tencent.mm","example.oauth.provider"}){
            for(int user:new int[]{999,998,997,996,995,994}){
                HookCallback.Param choice=launch(manager,"example.client",user,provider,user,false);
                check("resolver".equals(((Intent)choice.getResult()).getAction()),"all brands show chooser "+provider+"/"+user);
                HookCallback.Param dialog=scope(user*100000+12345,1000);
                try{
                    // MIUI passes user 0 for the system resolver's real UID, even though
                    // startActivityAsCaller preserved the original app's clone UID.
                    launch(manager,"example.client",0,provider,0,true);
                    HookCallback.Param nested=scope(-1,10345);
                    try{check(RoutingIdentity.user(-1)==0,"nested request identity");}
                    finally{RoutingIdentity.scope.afterHookedMethod(nested);}
                    check(RoutingIdentity.user(-1)==user,"outer identity restored");
                }finally{RoutingIdentity.scope.afterHookedMethod(dialog);}
                check(RoutingIdentity.user(-1)==-1,"request identity cleared");
                Intent callback=(Intent)launch(manager,provider,0,"example.client",0,false).getResult();
                check(callback.getIntExtra(ProfileRouting.CACHED,-1)==user,"callback user "+user);
                Intent replay=new Intent(callback);replay.removeExtra(ProfileRouting.CACHED);
                HookCallback.Param repeated=new HookCallback.Param();repeated.thisObject=manager;
                ActivityInfo destination=new ActivityInfo();destination.packageName="example.client";
                repeated.args=new Object[]{null,destination,replay,false,-1,0,provider,0,null};
                ProfileRouting.check(repeated);
                check(((Intent)repeated.getResult()).getIntExtra(ProfileRouting.CACHED,-1)==user,"ROM consent replay retains callback destination");
                if(user!=999)resolve(manager,callback,0,0,user);
            }
        }
        Intent single=(Intent)launch(manager,"example.client",998,"example.single.provider",998,false).getResult();
        resolve(manager,single,998,998,0);
        Intent callback=(Intent)launch(manager,"example.single.provider",0,"example.client",0,false).getResult();
        check(callback.getIntExtra(ProfileRouting.CACHED,-1)==998,"single-instance provider returns to clone");
        launch(manager,"example.client",998,"example.oauth.provider",0,true);
        launch(manager,"example.client",997,"example.oauth.provider",0,true);
        Intent ambiguous=(Intent)launch(manager,"example.oauth.provider",0,"example.client",0,false).getResult();
        check("resolver".equals(ambiguous.getAction())&&ambiguous.getBooleanExtra(ProfileRouting.FORCE_ASK,false),"ambiguous callbacks override saved defaults");
        for(String action:new String[]{"android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION","android.settings.action.MANAGE_OVERLAY_PERMISSION",
                "android.settings.action.MANAGE_WRITE_SETTINGS","android.settings.MANAGE_UNKNOWN_APP_SOURCES","android.settings.REQUEST_SCHEDULE_EXACT_ALARM",
                "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS","android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"}){
            Intent request=new Intent(action,Uri.parse("package:example.client"));check(ManagementIntent.supported(request),"special action "+action);
            for(int user:new int[]{999,998,997,996,995,994}){
                Intent corrected=ManagementIntent.withIdentity(request,user,user*100000+12345);
                Parcel parcel=Parcel.obtain();corrected.writeToParcel(parcel,0);parcel.setDataPosition(0);corrected=Intent.CREATOR.createFromParcel(parcel);parcel.recycle();
                UserHandle handle=corrected.getParcelableExtra(ManagementIntent.USER_HANDLE);
                check(handle.hashCode()==user&&ManagementIntent.user(corrected,0)==user,"Settings user survives Binder");
                check(corrected.getIntExtra("app_uid",-1)==user*100000+12345,"Settings actual UID");
                check(corrected.getIntExtra("uid",-1)==user*100000+12345&&corrected.getIntExtra("UserId",-1)==user,"SecurityCenter battery identity");
            }
        }
        ClassLoader loader=new PathClassLoader("/system/framework/services.jar:/system_ext/framework/miui-services.jar",CloneRoutingDeviceTest.class.getClassLoader());
        Class<?> managerType=Class.forName("com.miui.server.xspace.XSpaceManagerServiceImpl",false,loader);
        managerType.getDeclaredMethod("resolveActivity",Intent.class,Class.forName("com.android.server.wm.ActivityTaskSupervisor",false,loader),String.class,int.class,Class.forName("android.app.ProfilerInfo"),int.class,int.class,int.class);
        Class<?> request=Class.forName("com.android.server.wm.ActivityStarter$Request",false,loader);
        request.getDeclaredField("callingUid");request.getDeclaredField("realCallingUid");
        Class.forName("com.android.server.wm.ActivityStarterImpl",false,loader).getDeclaredMethod("resolveXSpaceIntent",request,
            Class.forName("com.android.server.wm.ActivityTaskSupervisor",false,loader));
        Class.forName("android.app.IActivityManager").getMethod("getLaunchedFromUid",IBinder.class);
        Class<?> notification=Class.forName("com.android.server.notification.NotificationManagerService",false,loader);
        notification.getDeclaredField("mConditionProviders");notification.getDeclaredField("mZenModeHelper");notification.getDeclaredField("mDpm");
        Class.forName("com.android.server.notification.NotificationManagerService$Stub",false,loader).getDeclaredField("this$0");
        Class.forName("com.android.server.notification.ZenModeHelper",false,loader).getDeclaredMethod("removeAutomaticZenRules",UserHandle.class,String.class,int.class,String.class,int.class);
        Class.forName("android.app.INotificationManager").getMethod("setNotificationPolicyAccessGrantedForUser",String.class,int.class,boolean.class);
        check(!ProfileBackend.settings(0,android.os.Process.myPid())&&!ProfileBackend.settings(10340,android.os.Process.myPid()),"notification policy endpoint excludes root/app callers");
        android.content.Intent.class.getDeclaredMethod("removeLaunchSecurityProtection");
        System.out.println("PASS: production routing callbacks on Android, generic chooser, return UIDs, Settings intents and actual ROM contracts");
    }
}
