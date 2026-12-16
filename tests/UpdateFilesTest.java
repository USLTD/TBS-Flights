package ge.usltd.tbsflights;
import java.io.*;
import java.nio.file.*;
final class UpdateFilesTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        check(UpdateFiles.compare("2.13.0-dev.10","2.13.0-dev.9")>0);
        check(UpdateFiles.compare("2.13.0","2.13.0-dev.10")>0);
        check(UpdateFiles.compare("2.13.0-dev.11","2.13.0")<0);
        check(UpdateFiles.compare("2.14.0-dev.1","2.13.0")>0);
        check(UpdateFiles.compare("2.13.0","2.13.0")==0);
        String hash="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        check(UpdateFiles.checksum(hash+"  app.apk\n","app.apk").equals(hash));
        try{UpdateFiles.checksum(hash+"  other.apk","app.apk");throw new AssertionError();}catch(IOException expected){}
        File dir=Files.createTempDirectory("updater").toFile(),f=new File(dir,"app.apk");
        for(String bad:new String[]{"","ab","abcx","abd"}){
            try{UpdateFiles.obtain(f,3,hash,()->new ByteArrayInputStream(bad.getBytes()),p->{});throw new AssertionError();}catch(IOException expected){}
            check(dir.list().length==0);
        }
        UpdateFiles.Source src=()->new ByteArrayInputStream("abc".getBytes());
        UpdateFiles.obtain(f,3,hash,src,p->{});
        UpdateFiles.obtain(f,3,hash,()->{throw new AssertionError("redownload");},p->{});
        Files.write(f.toPath(),"xyz".getBytes());
        check(!UpdateFiles.valid(f,3,hash));
        UpdateFiles.obtain(f,3,hash,src,p->{});
        check(UpdateFiles.valid(f,3,hash));
        f.delete();dir.delete();
        System.out.println("Passed update ordering, SHA-256, cache reuse and recovery tests");
    }
}
