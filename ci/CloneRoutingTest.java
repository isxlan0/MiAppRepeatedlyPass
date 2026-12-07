package io.github.isxlan0.miappxspace;

import java.util.*;

public final class CloneRoutingTest {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args){
        for(String provider:new String[]{"com.eg.android.AlipayGphone","com.tencent.mm","example.oauth.provider"}){
            CallingRelations routes=new CallingRelations();
            for(int user:new int[]{0,999,998,997,996,995,994}){
                routes.remember("example.client",user,provider,0,100);
                check(routes.take(provider,0,"example.client",101)==user,"return to originating user "+user);
                check(routes.take(provider,0,"example.client",102)==CallingRelations.NONE,"one-shot return route");
            }
            routes.remember("example.client",998,provider,0,200);
            routes.remember("example.client",997,provider,999,200);
            check(routes.take(provider,999,"example.client",201)==997,"provider clone isolated");
            check(routes.take(provider,0,"example.client",201)==998,"provider owner isolated");
            routes.remember("example.client",998,provider,0,300);
            routes.remember("example.client",997,provider,0,301);
            check(routes.take(provider,0,"example.client",302)==CallingRelations.AMBIGUOUS,"concurrent ambiguous callbacks never guess");
            check(routes.take(provider,0,"other.client",302)==CallingRelations.NONE,"other package cannot consume route");
            routes.remember("example.client",998,provider,0,300);
            check(routes.take(provider,0,"example.client",700000)==CallingRelations.NONE,"stale login expires");
        }
        Map<String,Object> values=new HashMap<>();int[] users={0,999,998,997};
        check(ResolverDefaults.selected(values,"app","entry",2,users)==999,"existing ROM defaults migrate");
        values.put("app|*",-1);
        check(ResolverDefaults.selected(values,"app","entry",2,users)==-1,"explicit ask beats stale ROM default");
        values.put("app|*",997);values.put("app|entry",-1);
        check(ResolverDefaults.selected(values,"app","entry",1,users)==-1,"per-action ask beats global default");
        values.put("app|entry",998);
        check(ResolverDefaults.hasOverrides(values,"app"),"global row must expose remembered component choice so Ask is selectable");
        check(!ResolverDefaults.hasOverrides(values,"other"),"component choices do not affect another package");
        check(ResolverDefaults.selected(values,"app","entry",0,users)==998,"extra clone default");
        check(ResolverDefaults.selected(values,"app","entry",1,new int[]{0,999})==-1,"deleted clone asks instead of silently choosing owner");
        values.clear();values.put("app|*",-1);values.put("app|entry",-1);
        check(!ResolverDefaults.hasOverrides(values,"app"),"matching ask choices need no custom state");
        ReturnRouteTokens tokens=new ReturnRouteTokens();String token=tokens.issue("provider",0,"client",998,100);
        check(tokens.lookup(token,"provider",0,"client",101)==998,"consent replay retains target");
        check(tokens.lookup(token,"provider",0,"client",102)==998,"replayed Intent uses same target");
        check(tokens.lookup(token,"other",0,"client",102)==CallingRelations.NONE,"token is bound to calling package");
        check(tokens.lookup(token,"provider",999,"client",102)==CallingRelations.NONE,"token is bound to calling user");
        check(tokens.lookup(token,"provider",0,"other",102)==CallingRelations.NONE,"token is bound to target package");
        check(tokens.lookup(token,"provider",0,"client",200000)==CallingRelations.NONE,"consent token expires");
        System.out.println("PASS: generic callback routes, provider identity, ambiguity/expiry, explicit ask and removed defaults");
    }
}
