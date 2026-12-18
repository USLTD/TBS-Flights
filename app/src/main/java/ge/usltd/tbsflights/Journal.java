package ge.usltd.tbsflights;

import android.content.*;
import org.json.*;
import java.util.*;
import static ge.usltd.tbsflights.Ui.tr;

/** A change is recorded once, even when foreground and job requests overlap. */
final class Journal {
    private static final String[] labels={"Gate","Status","Estimated","Scheduled","Actual"};
    static JSONArray values(Flight f){
        return new JSONArray().put(f.gate).put(f.remark).put((Object)f.estimated).put((Object)f.scheduled).put((Object)f.actual);
    }
    static String show(JSONArray a,int i){
        if(a.isNull(i)||a.optString(i).isEmpty())return "—";
        return i<2?tr(a.optString(i)):FlightLogic.fmt(a.optLong(i),"dd/MM HH:mm");
    }
    static String diff(JSONArray a,JSONArray b,int mask){
        List<String> parts=new ArrayList<>();
        for(int i=0;i<labels.length;i++)
            if((mask&(i==4?8:1<<Math.min(i,2)))!=0&&!Objects.equals(a.opt(i),b.opt(i)))
                {
                    long from=a.optLong(i),to=b.optLong(i);
                    boolean same=i>1&&from!=0&&to!=0&&FlightLogic.midnight(from)==FlightLogic.midnight(to);
                    String change=Ui.change(labels[i],same?FlightLogic.fmt(from,"HH:mm"):show(a,i),
                            same?FlightLogic.fmt(to,"HH:mm"):show(b,i));
                    if(!change.isEmpty())parts.add(change);
                }
        return android.text.TextUtils.join(" · ",parts);
    }
    static SharedPreferences store(Context c){return c.getSharedPreferences("observations",0);}
    static JSONArray events(Context c){return Board.array(store(c).getString("events","[]"));}
    static int unread(Context c){return store(c).getInt("unread",0);}
    static synchronized void read(Context c,String key,int index){
        JSONArray rows=events(c);int n=0;
        for(int i=0;i<rows.length();i++){
            JSONArray row=rows.optJSONArray(i);
            if((key==null||key.equals(row.optString(0)))&&(index<0||i==index))
                try{row.put(5,true);}catch(JSONException ignored){}
            if(!row.optBoolean(5))n++;
        }
        store(c).edit().putInt("unread",n).putString("events",rows.toString()).apply();
    }
    static synchronized void prune(Context c,boolean clear){
        int days=c.getSharedPreferences("settings",0).getInt("retention",0);
        if(clear){store(c).edit().remove("events").putInt("unread",0).apply();return;}
        if(days<1)return;
        long cutoff=System.currentTimeMillis()-days*FlightLogic.DAY;
        JSONArray old=events(c),keep=new JSONArray();
        for(int i=0;i<old.length();i++){
            JSONArray e=old.optJSONArray(i);
            if(!e.optBoolean(5)||e.optLong(2)>=cutoff)keep.put(e);
        }
        if(old.length()!=keep.length())store(c).edit().putString("events",keep.toString()).apply();
    }
    static synchronized Map<String,String> observe(Context c,MainActivity.Snapshot snap){
        SharedPreferences p=store(c),settings=c.getSharedPreferences("settings",0);
        SharedPreferences.Editor ed=p.edit();
        int unread=unread(c);
        Map<String,String> messages=new HashMap<>();
        JSONArray log=null;
        for(Flight f:snap.flights){
            String key="seen."+f.key;
            JSONArray seen=Board.array(p.getString(key,"[]"));
            if(seen.optLong(0)>snap.fetched)continue;
            JSONArray a=seen.optJSONArray(1),b=values(f);
            ed.putString(key,new JSONArray().put((Object)snap.fetched).put(b).toString());
            if(a==null||diff(a,b,15).isEmpty())continue;
            if(log==null)log=events(c);
            log.put(new JSONArray().put(f.key).put(f.number).put((Object)snap.fetched).put(a).put(b).put(false));
            unread++;
            int mask=settings.getInt("mask."+f.key,7),delay=settings.getInt("delay."+f.key,0);
            int actual=settings.getInt("actualDelay."+f.key,delay);
            if((mask&4)!=0&&(actual==0||f.actual!=null&&f.actual-f.scheduled>=actual*60000L))mask|=8;
            if(delay>0&&Board.eta(f)-f.scheduled<60000L*delay)mask&=~4;
            String message=diff(a,b,mask);
            if(!message.isEmpty())messages.put(f.key,f.number+" · "+tr(f.arrival?"Arrival":"Departure")+" · "+message);
        }
        if(log!=null)ed.putString("events",log.toString()).putInt("unread",unread);
        ed.apply();prune(c,false);
        return messages;
    }
}
