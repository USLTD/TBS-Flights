package ge.usltd.tbsflights;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

final class AirlineLogos {
    private static final int LIMIT=512*1024;
    private static final long WEEK=7L*86400000;
    private final File directory;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService workers=Executors.newFixedThreadPool(2);
    private final LruCache<String,Bitmap> memory=new LruCache<>(48);
    private final LruCache<String,Long> retry=new LruCache<>(128);
    private final Map<String,List<WeakReference<ImageView>>> pending=new HashMap<>();

    AirlineLogos(File cache){directory=new File(cache,"airline-logos");}

    void bind(ImageView view,String name){
        view.setTag(name);
        if(name.isEmpty())return;
        Bitmap hit=memory.get(name);
        if(hit!=null){view.setImageBitmap(hit);return;}
        Long after=retry.get(name);
        if(after!=null&&after>System.currentTimeMillis())return;
        List<WeakReference<ImageView>> views=pending.get(name);
        if(views!=null){views.add(new WeakReference<>(view));return;}
        views=new ArrayList<>();
        views.add(new WeakReference<>(view));
        pending.put(name,views);
        workers.execute(()->{
            Bitmap result=load(name,128);
            ui.post(()->{
                List<WeakReference<ImageView>> targets=pending.remove(name);
                if(targets==null)return;
                if(result==null){retry.put(name,System.currentTimeMillis()+15*60000L);return;}
                memory.put(name,result);
                for(WeakReference<ImageView> ref:targets){
                    ImageView target=ref.get();
                    if(target!=null&&name.equals(target.getTag()))target.setImageBitmap(result);
                }
            });
        });
    }

    void bindDetail(ImageView view,String name){
        if(name.isEmpty())return;
        view.setTag(name);
        WeakReference<ImageView> ref=new WeakReference<>(view);
        workers.execute(()->{
            Bitmap full=load(name,2048);
            ui.post(()->{
                ImageView target=ref.get();
                if(full==null||target==null||!name.equals(target.getTag()))return;
                target.setImageBitmap(full);
                target.setEnabled(true);
            });
        });
    }

    private Bitmap load(String name,int maxSide){
        File file=new File(directory,name);
        Bitmap cached=null;
        try{
            if(file.isFile()&&file.length()<=LIMIT){
                try(InputStream in=new FileInputStream(file)){cached=decode(read(in),maxSide);}
                if(cached!=null&&System.currentTimeMillis()-file.lastModified()<WEEK)return cached;
            }
        }catch(IOException ignored){}
        HttpURLConnection connection=null;
        try{
            connection=(HttpURLConnection)new URL("https://mobileapp.tavitlab.com/airlines-new/"+name).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(7000);
            if(connection.getResponseCode()!=200||connection.getContentLength()>LIMIT)return cached;
            byte[] data;
            try(InputStream in=connection.getInputStream()){data=read(in);}
            Bitmap image=decode(data,maxSide);
            if(image==null)return cached;
            try{
                directory.mkdirs();
                File tmp=File.createTempFile("new",".tmp",directory);
                try{
                    try(OutputStream out=new FileOutputStream(tmp)){out.write(data);}
                    if(tmp.renameTo(file))trim();
                }finally{tmp.delete();}
            }catch(IOException ignored){}
            return image;
        }catch(IOException|RuntimeException ignored){return cached;}
        finally{if(connection!=null)connection.disconnect();}
    }

    private static byte[] read(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];
        for(int n;(n=in.read(buf))!=-1;){
            if(out.size()+n>LIMIT)throw new IOException("Image too large");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    private static Bitmap decode(byte[] data,int maxSide){
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,options);
        int size=Math.max(options.outWidth,options.outHeight);
        if(!"image/png".equals(options.outMimeType)||size<=0||size>4096)return null;
        options.inJustDecodeBounds=false;
        options.inSampleSize=1;
        while(size>maxSide*options.inSampleSize)options.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(data,0,data.length,options);
    }
    private synchronized void trim(){
        File[] files=directory.listFiles((dir,n)->n.endsWith(".png"));
        if(files==null)return;
        Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        long bytes=0;
        for(File f:files)if((bytes+=f.length())>8*1024*1024||System.currentTimeMillis()-f.lastModified()>4*WEEK)f.delete();
    }
    void close(){pending.clear();workers.shutdownNow();memory.evictAll();}
}
