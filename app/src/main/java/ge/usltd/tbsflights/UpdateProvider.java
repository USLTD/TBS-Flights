package ge.usltd.tbsflights;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

public final class UpdateProvider extends ContentProvider {
    static final String MIME="application/vnd.android.package-archive";
    static Uri uri(Context c,String hash){
        return Uri.parse("content://"+c.getPackageName()+".updates/"+hash+".apk");
    }
    private File file(Uri uri){
        String name=uri.getLastPathSegment();
        if(name==null||!name.matches("[0-9a-f]{64}[.]apk")||uri.getPathSegments().size()!=1)
            throw new SecurityException("Invalid update URI");
        return new File(new File(getContext().getFilesDir(),"updates"),name);
    }
    public boolean onCreate(){return true;}
    public String getType(Uri u){return MIME;}
    public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new SecurityException("Read only");
        return ParcelFileDescriptor.open(file(u),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri u,String[] cols,String selection,String[] args,String sort){
        File f=file(u);
        if(cols==null)cols=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(cols);
        MatrixCursor.RowBuilder row=c.newRow();
        for(String col:cols){
            if(OpenableColumns.DISPLAY_NAME.equals(col))row.add("TBS-Flights.apk");
            else if(OpenableColumns.SIZE.equals(col))row.add(f.length());
            else row.add(null);
        }
        return c;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
