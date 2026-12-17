package ge.usltd.tbsflights;

import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

final class Board {
    static JSONArray array(String data){
        try{return new JSONArray(data);}catch(JSONException ignored){return new JSONArray();}
    }
    static int max(SharedPreferences p){
        int n=p.getInt("lead",120);
        for(String k:p.getStringSet("rules",Collections.emptySet()))n=Math.max(n,p.getInt(k,n));
        return n;
    }
    static long lead(SharedPreferences p,Flight f){
        return 60000L*p.getInt("D:"+f.route.toUpperCase(Locale.ROOT),
            p.getInt("A:"+f.code.toUpperCase(Locale.ROOT),p.getInt("lead",120)));
    }
    static long eta(Flight f){return f.estimated==null?f.scheduled:f.estimated;}
    static long activity(SharedPreferences p,Flight f){return f.arrival?eta(f):f.scheduled-lead(p,f);}
    static boolean includes(SharedPreferences p,FlightLogic.Window w,Flight f){
        return f.arrival?w.includesFlight(true,f.scheduled,f.estimated):
            activity(p,f)<w.end&&Math.max(eta(f),f.scheduled)>w.start;
    }
    static boolean overlap(SharedPreferences p,Flight f,long start,long end,long now){
        long t=activity(p,f);
        return f.actual==null&&f.status(now).state.isOpen()&&t<end&&
            (f.arrival?t+1800000L:Math.max(f.scheduled,eta(f)))>start;
    }
}
