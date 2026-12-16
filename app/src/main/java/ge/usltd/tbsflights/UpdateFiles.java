package ge.usltd.tbsflights;

import java.io.*;
import java.security.*;
import java.util.*;
import java.util.regex.*;

final class UpdateFiles {
    static final int MAX=32*1024*1024;
    static final Pattern VERSION=Pattern.compile("([0-9]{1,9})[.]([0-9]{1,9})[.]([0-9]{1,9})(?:-dev[.]([0-9]{1,9}))?");
    static int compare(String left,String right){
        Matcher a=VERSION.matcher(left), b=VERSION.matcher(right);
        if(!a.matches()||!b.matches())throw new IllegalArgumentException("Invalid version");
        for(int i=1;i<=4;i++){
            int x=a.group(i)==null?Integer.MAX_VALUE:Integer.parseInt(a.group(i));
            int y=b.group(i)==null?Integer.MAX_VALUE:Integer.parseInt(b.group(i));
            if(x!=y)return Integer.compare(x,y);
        }
        return 0;
    }
    static String checksum(String line,String name)throws IOException{
        String[] parts=line.trim().split("\\s+");
        if(parts.length!=2||!parts[1].equals(name)||!parts[0].matches("[a-fA-F0-9]{64}"))
            throw new IOException("Invalid SHA-256 file");
        return parts[0].toLowerCase(Locale.US);
    }
    static boolean valid(File file,long size,String hash)throws Exception{
        if(size<=0||size>MAX||!file.isFile()||file.length()!=size)return false;
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[16384];
            for(int n;(n=in.read(buf))!=-1;)digest.update(buf,0,n);
        }
        StringBuilder hex=new StringBuilder();
        for(byte v:digest.digest())hex.append(Integer.toHexString((v&255)+256).substring(1));
        return hash.equalsIgnoreCase(hex.toString());
    }
    interface Source {InputStream open()throws Exception;}
    interface Progress {void update(int percent);}
    static void obtain(File target,long size,String hash,Source source,Progress progress)throws Exception{
        if(valid(target,size,hash))return;
        if(size<=0||size>MAX)throw new IOException("Unsupported APK size");
        File part=new File(target.getParentFile(),"download.part");
        try{
            try(InputStream in=source.open();FileOutputStream out=new FileOutputStream(part)){
                byte[] buf=new byte[16384];
                long count=0;
                for(int n;(n=in.read(buf))!=-1;){
                    count+=n;
                    if(count>size)throw new IOException("APK larger than expected");
                    out.write(buf,0,n);
                    progress.update((int)(count*100/size));
                }
                out.getFD().sync();
            }
            if(!valid(part,size,hash))throw new IOException("APK incomplete or SHA-256 mismatch");
            if(!part.renameTo(target))throw new IOException("Could not save APK");
        }finally{part.delete();}
    }
}
