package ge.usltd.tbsflights;

import android.app.*;
import static ge.usltd.tbsflights.Ui.tr;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

final class Updates {
    private static final String ROOT="https://github.com/USLTD/TBS-Flights/releases/";
    private static final String API="https://api.github.com/repos/USLTD/TBS-Flights/releases";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Activity a;
    private final ImageButton icon;
    private final SharedPreferences prefs;
    private final File dir;
    private final String installed;
    private boolean preview,busy,dead,ready;
    private JSONObject selected;
    private AlertDialog dialog,notice;
    private TextView status,notes;
    private CheckBox channel;
    private ProgressBar progress;
    private Button action,refresh;
    private String message="";

    Updates(Activity activity,ImageButton icon){
        a=activity;this.icon=icon;
        dir=new File(a.getFilesDir(),"updates");
        prefs=a.getSharedPreferences("updates",0);
        try{installed=a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}
        catch(Exception ex){throw new IllegalStateException(ex);}
        preview=prefs.getBoolean("preview",installed.contains("-dev."));
        icon.setOnClickListener(v->open());
        check(false);
    }
    private int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private void open(){
        LinearLayout box=new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(8),dp(20),0);
        TextView current=new TextView(a);
        current.setText(tr("Installed")+"  v"+installed);
        box.addView(current);
        channel=new CheckBox(a);
        channel.setText(tr("Include prereleases"));
        channel.setChecked(preview);
        box.addView(channel);
        status=new TextView(a);
        status.setTypeface(null,Typeface.BOLD);
        status.setTextSize(15);
        box.addView(status);
        progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        box.addView(progress,new LinearLayout.LayoutParams(-1,dp(8)));
        notes=new TextView(a);
        notes.setTextSize(14);
        notes.setMovementMethod(LinkMovementMethod.getInstance());
        notes.setLineSpacing(dp(2),1);
        notes.setPadding(0,dp(6),0,dp(10));
        box.addView(notes);
        ScrollView scroll=new ScrollView(a);
        scroll.addView(box);
        dialog=new AlertDialog.Builder(a).setTitle(tr("App updates")).setView(scroll)
            .setNeutralButton(tr("Check"),null).setNegativeButton(tr("Close"),null).setPositiveButton(tr("Download"),null).show();
        refresh=dialog.getButton(-3);action=dialog.getButton(-1);
        refresh.setOnClickListener(v->check(true));
        action.setOnClickListener(v->prepare());
        channel.setOnCheckedChangeListener((b,on)->{
            preview=on;prefs.edit().putBoolean("preview",on).apply();check(true);
        });
        render();
        if(!busy)check(true);
    }
    private void render(){
        if(dead)return;
        boolean newer=selected!=null&&UpdateFiles.compare(selected.optString("version"),installed)>0;
        icon.setColorFilter(newer?0xffffce65:Color.WHITE);
        icon.setContentDescription(newer?tr("Update available"):tr("App updates"));
        if(dialog==null||!dialog.isShowing())return;
        status.setText(message);
        channel.setEnabled(!busy);refresh.setEnabled(!busy);
        action.setVisibility(newer?View.VISIBLE:View.GONE);
        action.setEnabled(!busy);
        action.setText(ready?tr("Install"):tr("Download"));
        progress.setVisibility(busy?View.VISIBLE:View.GONE);
        if(busy)progress.setIndeterminate(true);
        notes.setText(selected==null?"":markdown(selected.optString("notes")));
    }
    private static InputStream get(String address)throws IOException{
        URL url=new URL(address);
        for(int i=0;i<5;i++){
            String host=url.getHost();
            if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null||
                !(host.equals("api.github.com")||host.equals("github.com")||host.endsWith(".githubusercontent.com")))
                throw new IOException("Invalid download host");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent","TBS-Flights-Android");
            c.setUseCaches(false);
            int code=c.getResponseCode();
            if(code==200)return new FilterInputStream(c.getInputStream()){
                public void close()throws IOException{try{super.close();}finally{c.disconnect();}}
            };
            String location=c.getHeaderField("Location");c.disconnect();
            if(code<300||code>=400||location==null)throw new IOException("GitHub HTTP "+code);
            url=new URL(url,location);
        }
        throw new IOException("Too many redirects");
    }
    private static String read(String address,int max)throws IOException{
        try(InputStream in=get(address)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] b=new byte[8192];
            for(int n;(n=in.read(b))!=-1;){
                if(out.size()+n>max)throw new IOException("Response too large");
                out.write(b,0,n);
            }
            return out.toString("UTF-8");
        }
    }
    private static JSONObject latest(boolean dev)throws Exception{
        JSONArray rows=dev?new JSONArray(read(API+"?per_page=50",3000000)):
            new JSONArray().put(new JSONObject(read(API+"/latest",500000)));
        JSONObject best=null;
        for(int i=0;i<rows.length();i++){
            JSONObject r=rows.getJSONObject(i);
            String tag=r.optString("tag_name");
            if(r.optBoolean("draft")||!tag.startsWith("v")||(!dev&&r.optBoolean("prerelease")))continue;
            String version=tag.substring(1);
            if(!UpdateFiles.VERSION.matcher(version).matches()||
                (best!=null&&UpdateFiles.compare(version,best.getString("version"))<=0))continue;
            String name="TBS-Flights-v"+version.split("-")[0]+".apk";
            JSONArray assets=r.getJSONArray("assets");
            JSONObject apk=null;boolean checksum=false;
            for(int j=0;j<assets.length();j++){
                JSONObject item=assets.getJSONObject(j);
                if(!"uploaded".equals(item.optString("state")))continue;
                if(name.equals(item.optString("name")))apk=item;
                if((name+".sha256").equals(item.optString("name")))checksum=true;
            }
            if(apk==null||!checksum)continue;
            String notes=r.optString("body","");
            best=new JSONObject().put("version",version).put("name",name).put("size",apk.getLong("size"))
                .put("url",ROOT+"download/"+tag+"/"+name).put("digest",apk.optString("digest",""))
                .put("notes",notes.substring(0,Math.min(notes.length(),12000)));
        }
        if(best==null)throw new IOException("No complete release found");
        String hash=UpdateFiles.checksum(read(best.getString("url")+".sha256",1024),best.getString("name"));
        String digest=best.optString("digest");
        if(digest.startsWith("sha256:")&&!digest.equalsIgnoreCase("sha256:"+hash))
            throw new IOException("GitHub checksum mismatch");
        return best.put("hash",hash);
    }
    private File file(JSONObject r){return new File(dir,r.optString("hash")+".apk");}
    private void notifyUpdate(JSONObject release){
        if(release==null||a.isFinishing()||a.isDestroyed()||dialog!=null&&dialog.isShowing())return;
        String version=release.optString("version");
        if(UpdateFiles.compare(version,installed)<=0||version.equals(prefs.getString("notified","")))return;
        notice=new AlertDialog.Builder(a).setTitle(tr("Update available"))
            .setMessage("TBS Flights  v"+version)
            .setPositiveButton(tr("View update"),(d,w)->open())
            .setNegativeButton(tr("Later"),null).show();
        prefs.edit().putString("notified",version).apply();
    }
    void resume(){
        if(!busy && (dialog==null||!dialog.isShowing()) && System.currentTimeMillis()-prefs.getLong((preview?"dev":"stable")+"Time",0)>86400000L)check(false);
    }
    private void check(boolean force){
        if(busy)return;
        busy=true;ready=false;selected=null;message=tr("Checking for updates…");render();
        boolean dev=preview;
        String key=dev?"dev":"stable";
        IO.execute(()->{
            dir.mkdirs();
            JSONObject release=null;
            String error="";
            try{
                if(prefs.contains(key))release=new JSONObject(prefs.getString(key,""));
                if(force||release==null||System.currentTimeMillis()-prefs.getLong(key+"Time",0)>86400000L){
                    release=latest(dev);
                    prefs.edit().putString(key,release.toString()).putLong(key+"Time",System.currentTimeMillis()).commit();
                }
            }catch(Exception e){error=reason(e);}
            boolean cached=false;
            if(release!=null){
                File target=file(release);
                boolean newer=UpdateFiles.compare(release.optString("version"),installed)>0;
                File[] files=dir.listFiles();
                if(files!=null)for(File f:files)if(!newer||!target.equals(f))f.delete();
                try{
                    cached=newer&&UpdateFiles.valid(target,release.optLong("size"),release.optString("hash"));
                    if(!cached)target.delete();
                }catch(Exception ignored){}
            }
            JSONObject result=release;
            boolean verified=cached;
            String failure=error;
            a.runOnUiThread(()->{
                if(dead)return;
                busy=false;selected=result;ready=verified;
                message=result==null?"":UpdateFiles.compare(result.optString("version"),installed)>0?
                    "v"+result.optString("version")+(ready?" · "+tr("SHA-256 verified"):" "+tr("available")):
                    tr("Up to date · Latest v")+result.optString("version");
                if(!failure.isEmpty())message+="\n"+tr("Check failed")+" · "+failure+(result==null?"":"\n"+tr("Using saved release info"));
                render();
                if(!force)notifyUpdate(result);
            });
        });
    }
    private static String reason(Exception e){
        return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
    }
    private void verify(File f,JSONObject r)throws Exception{
        PackageManager pm=a.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo local=pm.getPackageInfo(a.getPackageName(),flags);
        PackageInfo apk=pm.getPackageArchiveInfo(f.getPath(),flags);
        if(apk==null||!local.packageName.equals(apk.packageName)||!r.getString("version").equals(apk.versionName)
            ||UpdateFiles.compare(apk.versionName,installed)<=0||apk.versionCode<local.versionCode)
            throw new IOException("Wrong package or version");
        Signature[] one=Build.VERSION.SDK_INT>=28?local.signingInfo.getApkContentsSigners():local.signatures;
        Signature[] two=Build.VERSION.SDK_INT>=28?apk.signingInfo.getApkContentsSigners():apk.signatures;
        if(one==null||one.length==0||!Arrays.equals(one,two))throw new IOException("Signing certificate mismatch");
    }
    private void prepare(){
        if(busy||selected==null)return;
        JSONObject r=selected;
        boolean installing=ready;
        busy=true;message=ready?tr("Verifying saved APK…"):tr("Downloading v")+r.optString("version")+"…";render();
        IO.execute(()->{
            File f=file(r);
            try{
                UpdateFiles.obtain(f,r.getLong("size"),r.getString("hash"),()->get(r.getString("url")),
                    pct->a.runOnUiThread(()->{if(!dead&&busy){progress.setIndeterminate(false);progress.setProgress(pct);}}));
                try{verify(f,r);}catch(Exception ex){f.delete();throw ex;}
                a.runOnUiThread(()->{
                    if(dead)return;
                    busy=false;ready=true;message="v"+r.optString("version")+" · "+tr("Verified and saved");render();
                    if(installing&&dialog.isShowing()&&!a.isFinishing()&&dialog.getWindow().getDecorView().hasWindowFocus())install(r);
                });
            }catch(Exception e){
                a.runOnUiThread(()->{busy=false;ready=false;message=tr("Update failed")+" · "+reason(e);render();});
            }
        });
    }
    private void install(JSONObject r){
        try{
            if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){
                message=tr("Allow installs from TBS Flights, then return and tap Install. APK saved.");render();
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
                return;
            }
            Uri uri=UpdateProvider.uri(a,r.optString("hash"));
            a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,UpdateProvider.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException ex){message=tr("Installer unavailable · APK saved. Retry Install.");render();}
    }
    void close(){dead=true;if(notice!=null)notice.dismiss();if(dialog!=null)dialog.dismiss();}

    // Render release notes as native text. Never execute remote markup.
    static CharSequence markdown(String raw){
        SpannableStringBuilder out=new SpannableStringBuilder();
        Pattern tokens=Pattern.compile("\\*\\*([^*]+)\\*\\*|`([^`]+)`|\\[([^\\]]+)\\]\\((https://github[.]com/[^ )]+)\\)|https://github[.]com/[^ )]+");
        for(String line:raw.replace("\r","").split("\n")){
            int start=out.length();
            boolean heading=line.matches("#{1,6} .+");
            line=line.replaceFirst("^#{1,6} +","").replaceFirst("^[-*+] +","•  ");
            Matcher m=tokens.matcher(line);
            int cursor=0;
            while(m.find()){
                out.append(line.substring(cursor,m.start()));
                int from=out.length();
                Object style;
                if(m.group(1)!=null){out.append(m.group(1));style=new StyleSpan(Typeface.BOLD);}
                else if(m.group(2)!=null){out.append(m.group(2));style=new TypefaceSpan("monospace");}
                else{
                    out.append(m.group(3)==null?"View on GitHub":m.group(3));
                    style=new URLSpan(m.group(4)==null?m.group():m.group(4));
                }
                out.setSpan(style,from,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                cursor=m.end();
            }
            out.append(line.substring(cursor));
            if(heading){
                out.setSpan(new StyleSpan(Typeface.BOLD),start,out.length(),33);
                out.setSpan(new RelativeSizeSpan(1.12f),start,out.length(),33);
            }
            out.append("\n");
        }
        return out;
    }
}
