package ge.usltd.tbsflights;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.Build;
import java.util.*;
import static ge.usltd.tbsflights.Ui.tr;

/** One best-effort periodic job shared by pins and all home widgets. */
public final class WatchJob extends JobService {
    private static final int JOB=2134;
    static final String CHANNEL="pinned";
    private Thread worker;

    static FlightLogic.Window window(SharedPreferences p,long now,boolean next){
        return Board.duty(p,FlightLogic.dutyDate(now)+(next?FlightLogic.DAY:0));
    }
    static void schedule(Context c){
        JobScheduler scheduler=(JobScheduler)c.getSystemService(JOB_SCHEDULER_SERVICE);
        if(c.getSharedPreferences("settings",0).getStringSet("pins",Collections.emptySet()).isEmpty()&&!ShiftWidget.installed(c)){
            scheduler.cancel(JOB);
            return;
        }
        long interval=c.getSharedPreferences("settings",0).getInt("jobMin",15)*60000L;
        for(JobInfo job:scheduler.getAllPendingJobs())if(job.getId()==JOB&&job.getIntervalMillis()==interval)return;
        scheduler.schedule(new JobInfo.Builder(JOB,new ComponentName(c,WatchJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(interval).build());
    }
    static void ensureChannel(Context c){
        if(Build.VERSION.SDK_INT>=26)((NotificationManager)c.getSystemService(NOTIFICATION_SERVICE))
            .createNotificationChannel(new NotificationChannel(CHANNEL,tr("Flight alerts"),NotificationManager.IMPORTANCE_DEFAULT));
    }
    enum Permission { ALLOWED, APP_OFF, CHANNEL_OFF }
    static Permission permission(Context c){
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
            return Permission.APP_OFF;
        NotificationManager m=(NotificationManager)c.getSystemService(NOTIFICATION_SERVICE);
        if(Build.VERSION.SDK_INT>=24&&!m.areNotificationsEnabled())return Permission.APP_OFF;
        if(Build.VERSION.SDK_INT>=26){
            NotificationChannel channel=m.getNotificationChannel(CHANNEL);
            if(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE)return Permission.CHANNEL_OFF;
        }
        return Permission.ALLOWED;
    }
    static String signature(Flight f){
        return f.scheduled+"|"+f.estimated+"|"+f.actual+"|"+f.gate+"|"+f.remark;
    }
    static synchronized String inspect(Context c,MainActivity.Snapshot snap){
        SharedPreferences p=c.getSharedPreferences("settings",0);
        Set<String> pins=p.getStringSet("pins",Collections.emptySet());
        StringBuilder messages=new StringBuilder();
        Map<String,String> alerts=Journal.observe(c,snap);
        if(DutyData.quiet(p,snap.fetched))return "";
        for(Flight f:snap.flights){
            String msg=alerts.get(f.key);
            if(msg==null||!pins.contains(f.key))continue;
            if(messages.length()>0)messages.append('\n');
            messages.append(msg);
            if(permission(c)!=Permission.ALLOWED)continue;
            // A settings change between checking permission and posting must
            // never turn a successful schedule refresh into a failed one.
            try{
            NotificationManager manager=(NotificationManager)c.getSystemService(NOTIFICATION_SERVICE);
            Notification.Builder b=new Notification.Builder(c);
            if(Build.VERSION.SDK_INT>=26){
                ensureChannel(c);
                b.setChannelId(CHANNEL);
            }else{
                String sound=p.getString("sound",android.provider.Settings.System.DEFAULT_NOTIFICATION_URI.toString());
                if(!sound.isEmpty())b.setSound(android.net.Uri.parse(sound));
            }
            int icon=c.getResources().getIdentifier("ic_plane","drawable",c.getPackageName());
            manager.notify(f.key,1,b.setSmallIcon(icon).setContentTitle("TBS Flights").setContentText(msg)
                .setStyle(new Notification.BigTextStyle().bigText(msg)).setAutoCancel(true).setContentIntent(ShiftWidget.launch(c)).build());
            }catch(SecurityException denied){android.util.Log.w("TBS","Notification blocked");}
        }
        return messages.toString();
    }
    @Override public boolean onStartJob(JobParameters params){
        worker=new Thread(()->{
            try{
                SharedPreferences p=getSharedPreferences("settings",0);
                Ui.ka=p.getBoolean("ka","ka".equals(Locale.getDefault().getLanguage()));
                long now=System.currentTimeMillis();
                Set<String> pending=new HashSet<>(p.getStringSet("pins",Collections.emptySet()));
                SharedPreferences.Editor cleanup=p.edit();
                for(String id:new HashSet<>(pending)){
                    String key="pin."+id;
                    if(p.getLong(key+".until",Long.MAX_VALUE)<now){
                        pending.remove(id);
                        cleanup.remove(key).remove(key+".at").remove(key+".until");
                    }
                }
                cleanup.putStringSet("pins",new HashSet<>(pending)).apply();
                if(pending.isEmpty()&&!ShiftWidget.installed(this)){schedule(this);return;}
                for(boolean next:new boolean[]{false,true}){
                    if(next&&pending.isEmpty())break;
                    FlightLogic.Window w=window(p,now,next);
                    if(Thread.currentThread().isInterrupted())return;
                    org.json.JSONObject a=TavApi.fetch("ARR",w),d=TavApi.fetch("DEP",w);
                    if(Thread.currentThread().isInterrupted())return;
                    MainActivity.Snapshot snap=new MainActivity.Snapshot(w,a,d,System.currentTimeMillis());
                    if(snap.flights.isEmpty())continue;
                    MainActivity.saveCache(this,w,a,d,snap.fetched);
                    for(Flight f:snap.flights)pending.remove(f.key);
                    DutyData.archive(p,snap,w);inspect(this,snap);
                    if(!next)ShiftWidget.draw(this,snap);
                }
            }catch(Exception e){android.util.Log.w("TBS","Background refresh failed",e);}
            finally{if(!Thread.currentThread().isInterrupted())jobFinished(params,false);}
        });
        worker.start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        if(worker!=null)worker.interrupt();
        return true;
    }
}
