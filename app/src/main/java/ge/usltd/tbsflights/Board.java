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
        return w.includesFlight(f.arrival,f.scheduled,f.estimated,lead(p,f));
    }
    static FlightLogic.Roster roster(SharedPreferences p){
        return new FlightLogic.Roster(p.getLong("anchor",FlightLogic.stamp("17.12.2026 00:00")),p.getInt("sector",1),
                p.getLong("first",0),p.getLong("last",0),p.getInt("away",0));
    }
    static FlightLogic.Window duty(SharedPreferences p,long date){
        return FlightLogic.forDate(date,p.getInt("startMin",590),p.getInt("lastMin",590),max(p));
    }
    static boolean overlap(SharedPreferences p,Flight f,long start,long end,long now){
        long t=activity(p,f);
        return f.actual==null&&f.status(now).state.isOpen()&&t<end&&
            (f.arrival?t+p.getInt("arrival",30)*60000L:Math.max(f.scheduled,eta(f)))>start;
    }
}
