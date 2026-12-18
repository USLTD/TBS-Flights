package ge.usltd.tbsflights;

import android.app.*;
import android.appwidget.*;
import android.widget.RemoteViews;
import android.content.*;
import java.util.*;
import static ge.usltd.tbsflights.Ui.tr;

public final class ShiftWidget extends AppWidgetProvider {
    static PendingIntent launch(Context c){
        Intent open=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    static boolean installed(Context c){
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c,ShiftWidget.class)).length>0;
    }
    private static int id(Context c,String name){
        return c.getResources().getIdentifier(name,"id",c.getPackageName());
    }
    static void draw(Context c,MainActivity.Snapshot data){
        if(!installed(c))return;
        SharedPreferences p=c.getSharedPreferences("settings",0);
        long now=System.currentTimeMillis();
        FlightLogic.Window w=WatchJob.window(p,now,false);
        Ui.ka=p.getBoolean("ka","ka".equals(Locale.getDefault().getLanguage()));
        int layout=c.getResources().getIdentifier("shift_widget","layout",c.getPackageName());
        RemoteViews v=new RemoteViews(c.getPackageName(),layout);
        v.setTextViewText(id(c,"widget_title"),"TBS · "+tr("On duty")+" · "+tr("Sector")+" "+Board.roster(p).at(w.date));
        if(data!=null&&w.key().equals(data.key)){
            int a=0,d=0,published=0;
            for(Flight f:data.flights)if(Board.includes(p,w,f)){
                published++;if(f.status(now).state!=FlightLogic.State.REMAINING)continue;
                if(f.arrival)a++;else d++;
            }
            v.setTextViewText(id(c,"widget_counts"),published==0?"—":tr("Arrivals")+" "+a+"  ·  "+tr("Departures")+" "+d);
            v.setTextViewText(id(c,"widget_time"),published==0?tr("No flights published"):tr("Remaining")+" "+(a+d)+" · "+FlightLogic.fmt(data.fetched,"dd/MM HH:mm"));
        }else v.setTextViewText(id(c,"widget_time"),tr("Open app to refresh"));
        v.setOnClickPendingIntent(id(c,"widget_root"),launch(c));
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c,ShiftWidget.class),v);
    }
    @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){
        draw(c,MainActivity.readCache(c,WatchJob.window(c.getSharedPreferences("settings",0),System.currentTimeMillis(),false)));
        WatchJob.schedule(c);
    }
    @Override public void onDisabled(Context c){WatchJob.schedule(c);}
}
