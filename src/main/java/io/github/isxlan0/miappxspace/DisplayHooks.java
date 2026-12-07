package io.github.isxlan0.miappxspace;

import android.app.ActivityManager;
import android.content.*;
import android.content.pm.*;
import android.os.Binder;
import java.util.*;


/** Labels only copies returned to launcher/UI callers; stored package identity is unchanged. */
final class DisplayHooks {
    static final String TAG="MiAppXSpace";
    static Context context;
    static boolean isClone(int id){return id==999||ProfileHook.extra(id);}
    static boolean uiCaller(){
        try{
            if(ProfileBackend.pm==null)ProfileBackend.pm=ProfileBackend.service("package","android.content.pm.IPackageManager");
            String[] names=(String[])Reflect.call(ProfileBackend.pm,"getPackagesForUid",Binder.getCallingUid());
            if(names!=null)for(String name:names)if(name.equals("com.miui.home")||name.equals("com.android.systemui")||name.equals("com.miui.securitycore")||name.equals("com.miui.securitycenter")||name.equals("com.android.settings"))return true;
        }catch(Exception ignored){}
        return false;
    }
    static CharSequence baseLabel(String pkg)throws Exception{
        if(ProfileBackend.pm==null)ProfileBackend.pm=ProfileBackend.service("package","android.content.pm.IPackageManager");
        ApplicationInfo owner=(ApplicationInfo)Reflect.call(ProfileBackend.pm,"getApplicationInfo",pkg,0L,0);
        if(owner==null)return pkg;
        if(context==null)context=(Context)HookReflect.callMethod(HookReflect.callStaticMethod(Class.forName("android.app.ActivityThread"),"currentActivityThread"),"getSystemContext");
        return owner.loadLabel(context.getPackageManager());
    }
    static ApplicationInfo app(ApplicationInfo original,int id)throws Exception{
        ApplicationInfo copy=new ApplicationInfo(original);copy.nonLocalizedLabel=title(copy.packageName,id);copy.labelRes=0;return copy;
    }
    static ActivityInfo activity(ActivityInfo original,int id)throws Exception{
        ActivityInfo copy=new ActivityInfo(original);copy.nonLocalizedLabel=title(copy.packageName,id);copy.labelRes=0;
        copy.applicationInfo=app(original.applicationInfo,id);return copy;
    }
    static volatile java.util.Properties nameCache;
    static volatile long nameStamp;
    /** Registry custom names (name.<id>.<pkg>), cached on file mtime. */
    static java.util.Properties registry(){
        long stamp=CloneRegistry.FILE.lastModified();
        if(nameCache==null||stamp!=nameStamp)try{nameCache=CloneRegistry.read();nameStamp=stamp;}catch(Exception ignored){}
        return nameCache;
    }
    /** User-defined clone name wins; fall back to the numeric stock label. */
    static CharSequence title(String pkg,int id)throws Exception{
        java.util.Properties p=registry();
        String custom=p==null?null:p.getProperty("name."+id+"."+pkg);
        if(custom!=null&&!custom.isEmpty())return custom;
        return CloneSlots.label(baseLabel(pkg),id);
    }
    static void install(ClassLoader loader)throws Throwable{
        Class<?> users=HookReflect.findClass("com.android.server.pm.UserManagerService",loader);
        Hooks.hookAllMethods(users,"hasBadge",new HookCallback(){
            @Override protected void afterHookedMethod(Param m){if(!m.hasThrowable()&&isClone((Integer)m.args[0]))m.setResult(false);}
        });
        Class<?> packages=HookReflect.findClass("com.android.server.pm.PackageManagerService$IPackageManagerImpl",loader);
        for(String method:new String[]{"getApplicationInfo","getActivityInfo","getPackageInfo"})Hooks.hookAllMethods(Reflect.declaringClass(packages,method),method,new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.getResult()==null||!uiCaller())return;
                Object value=m.getResult();ApplicationInfo info=value instanceof ActivityInfo?((ActivityInfo)value).applicationInfo:value instanceof PackageInfo?((PackageInfo)value).applicationInfo:value instanceof ApplicationInfo?(ApplicationInfo)value:null;
                if(info==null||!isClone(info.uid/100000))return;
                int id=info.uid/100000;
                if(value instanceof PackageInfo){PackageInfo copy=ManagementHooks.copy((PackageInfo)value);copy.applicationInfo=app(info,id);m.setResult(copy);}
                else m.setResult(value instanceof ActivityInfo?activity((ActivityInfo)value,id):app(info,id));
            }
        });
        Class<?> launcher=HookReflect.findClass("com.android.server.pm.LauncherAppsService$LauncherAppsImpl",loader);
        HookCallback launcherLabels=new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.getResult()==null)return;
                Object result=m.getResult();List<?> list;
                if(result instanceof List)list=(List<?>)result;
                else try{list=(List<?>)Reflect.call(result,"getList");}catch(Throwable notList){return;}
                int patched=0;
                for(Object entry:list){
                    ActivityInfo info=(ActivityInfo)Reflect.call(entry,"getActivityInfo");int id=info.applicationInfo.uid/100000;
                    if(isClone(id)){Reflect.field(entry,"mActivityInfo",activity(info,id));patched++;}
                }
                if(patched>0)Hooks.log(TAG+": "+m.method.getName()+" patched="+patched);
            }
        };
        Hooks.hookAllMethods(launcher,"getLauncherActivities",launcherLabels);
        Hooks.hookAllMethods(launcher,"getActivityList",launcherLabels);
        Hooks.hookAllMethods(launcher,"getShortcutConfigActivities",launcherLabels);
        Hooks.hookAllMethods(launcher,"resolveActivity",new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||!(m.getResult() instanceof ResolveInfo))return;
                ResolveInfo ri=(ResolveInfo)m.getResult();
                if(ri.activityInfo==null||ri.activityInfo.applicationInfo==null)return;
                int id=ri.activityInfo.applicationInfo.uid/100000;
                if(isClone(id)){
                    ri.activityInfo=activity(ri.activityInfo,id);
                    ri.labelRes=0;ri.nonLocalizedLabel=ri.activityInfo.nonLocalizedLabel;
                }
            }
        });
        Hooks.log(TAG+": launcher hooks installed");
        // Launcher resolve path: the launcher's native parser calls
        // IPackageManager.queryIntentActivities and persists the returned label
        // into its own database, so clone icons must carry the custom name here.
        HookCallback resolveLabels=new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.getResult()==null||!uiCaller())return;
                List<?> list;
                try{list=(List<?>)Reflect.call(m.getResult(),"getList");}catch(Throwable notSlice){return;}
                for(Object entry:list){
                    try{
                        ResolveInfo ri=(ResolveInfo)entry;
                        if(ri.activityInfo==null||ri.activityInfo.applicationInfo==null)continue;
                        int id=ri.activityInfo.applicationInfo.uid/100000;
                        if(!isClone(id))continue;
                        CharSequence label=title(ri.activityInfo.packageName,id);
                        ri.labelRes=0;ri.nonLocalizedLabel=label;
                        ri.activityInfo.labelRes=0;ri.activityInfo.nonLocalizedLabel=label;
                        ri.activityInfo.applicationInfo.labelRes=0;ri.activityInfo.applicationInfo.nonLocalizedLabel=label;
                    }catch(Throwable malformed){continue;}
                }
            }
        };
        Hooks.hookAllMethods(Reflect.declaringClass(packages,"queryIntentActivities"),"queryIntentActivities",resolveLabels);
        Class<?> tasks=HookReflect.findClass("com.android.server.wm.ActivityTaskManagerService",loader);
        HookCallback taskLabels=new HookCallback(){
            @Override protected void afterHookedMethod(Param m)throws Throwable{
                if(m.hasThrowable()||m.getResult()==null||m.args.length==0)return;
                Object result=m.getResult();List<?> list=result instanceof List?(List<?>)result:(List<?>)Reflect.call(result,"getList");
                for(Object task:list){
                    int id=HookReflect.getIntField(task,"userId");if(!isClone(id))continue;
                    Intent base=(Intent)HookReflect.getObjectField(task,"baseIntent");
                    if(base==null||base.getComponent()==null)continue;
                    ActivityManager.TaskDescription old=(ActivityManager.TaskDescription)HookReflect.getObjectField(task,"taskDescription");
                    if(old==null)continue;
                    ActivityManager.TaskDescription copy=new ActivityManager.TaskDescription(old);
                    // Prefer the registry custom name (e.g. 东哥放过我), fall back to numeric suffix.
                    CharSequence custom=title(base.getComponent().getPackageName(),id);
                    HookReflect.callMethod(copy,"setLabel",custom);
                    HookReflect.setObjectField(task,"taskDescription",copy);
                }
            }
        };
        Hooks.hookAllMethods(tasks,"getRecentTasks",taskLabels);Hooks.hookAllMethods(tasks,"getTasks",taskLabels);
    }
}
