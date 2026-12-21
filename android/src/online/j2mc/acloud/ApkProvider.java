package online.j2mc.acloud;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Read-only URI grant for one verified file. No world or profile paths are addressable. */
public final class ApkProvider extends ContentProvider {
    private static final String AUTHORITY="online.j2mc.acloud.updates";
    static Uri uri(File apk) { return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(apk.getName()).build(); }
    static File file(Context context,String name) {
        if (name==null || !name.matches("update-[0-9]+[.]apk")) throw new IllegalArgumentException();
        return new File(context.getCacheDir(),name);
    }
    private File resolve(Uri uri) {
        if (!AUTHORITY.equals(uri.getAuthority()) || uri.getPathSegments().size()!=1) throw new IllegalArgumentException();
        return file(getContext(),uri.getLastPathSegment());
    }
    public boolean onCreate() { return true; }
    public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
    public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] columns,String s,String[] args,String order) {
        File apk=resolve(uri);
        if (columns==null) columns=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(columns);
        MatrixCursor.RowBuilder row=cursor.newRow();
        for (String col:columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(col)) row.add("Acloud.apk");
            else if (OpenableColumns.SIZE.equals(col)) row.add(apk.length());
            else row.add(null);
        }
        return cursor;
    }
    public Uri insert(Uri u,ContentValues v) { throw new UnsupportedOperationException(); }
    public int update(Uri u,ContentValues v,String s,String[] a) { throw new UnsupportedOperationException(); }
    public int delete(Uri u,String s,String[] a) { throw new UnsupportedOperationException(); }
}
