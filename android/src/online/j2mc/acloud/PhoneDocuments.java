package online.j2mc.acloud;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.util.*;

/** Uses only the temporary grants returned by the system document picker. */
final class PhoneDocuments {
    private static final String[] COLUMNS={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE,Document.COLUMN_FLAGS};
    private final ContentResolver resolver;
    private final Set<Uri> seen=new HashSet<>();
    final List<LocalImport.Item> roots=new ArrayList<>();
    long total;
    boolean known=true,canMove;
    int files,folders;

    PhoneDocuments(ContentResolver resolver,Intent intent,boolean tree) throws IOException {
        this.resolver=resolver;
        canMove=(intent.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=0;
        Set<Uri> targets=new LinkedHashSet<>();
        ClipData clip=intent.getClipData();
        if(!tree&&clip!=null) for(int i=0;i<clip.getItemCount();i++) targets.add(clip.getItemAt(i).getUri());
        if(intent.getData()!=null) targets.add(intent.getData());
        if(targets.isEmpty()) throw new IOException("Chưa chọn dữ liệu.");
        for(Uri uri:targets) {
            if(uri==null||!"content".equals(uri.getScheme())) throw new IOException("Nguồn không hợp lệ.");
            Uri document=tree?DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri)):uri;
            try(Cursor cursor=query(document)) {
                if(!cursor.moveToFirst()) throw new IOException("Không tìm thấy dữ liệu đã chọn.");
                LocalImport.Item root=read(cursor,document,0);
                if(tree!=root.directory()) throw new IOException("Hãy chọn đúng loại tệp hoặc thư mục.");
                roots.add(root);
            }
        }
    }
    private Cursor query(Uri uri) throws IOException {
        Cursor cursor=resolver.query(uri,COLUMNS,null,null,null);
        if(cursor==null) throw new IOException("Không đọc được dữ liệu trên điện thoại.");
        if(cursor.getExtras().getBoolean(DocumentsContract.EXTRA_LOADING,false)||cursor.getExtras().containsKey(DocumentsContract.EXTRA_ERROR)) {
            cursor.close();
            throw new IOException("Danh sách tệp chưa tải xong. Hãy thử lại.");
        }
        return cursor;
    }
    private Uri children(Uri document) {
        return DocumentsContract.buildChildDocumentsUriUsingTree(document,DocumentsContract.getDocumentId(document));
    }
    private LocalImport.Item read(Cursor cursor,Uri uri,int depth) throws IOException {
        if(depth>64||seen.size()>=LocalImport.MAX_ENTRIES||!seen.add(uri)) throw new IOException("Thư mục quá sâu, bị lặp hoặc vượt 100.000 mục.");
        String name=FileWorkspace.child("",cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)));
        boolean directory=Document.MIME_TYPE_DIR.equals(cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)));
        int flags=cursor.getColumnIndex(Document.COLUMN_FLAGS);
        if(flags<0||(cursor.getInt(flags)&Document.FLAG_SUPPORTS_DELETE)==0) canMove=false;
        int column=cursor.getColumnIndex(Document.COLUMN_SIZE);
        long size=column<0||cursor.isNull(column)?-1:cursor.getLong(column);
        List<LocalImport.Item> items=null;
        if(directory) {
            folders++;
            items=new ArrayList<>();
            try(Cursor child=query(children(uri))) {
                while(child.moveToNext()) {
                    String id=child.getString(child.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID));
                    items.add(read(child,DocumentsContract.buildDocumentUriUsingTree(uri,id),depth+1));
                }
            }
        } else {
            files++;
            if(size<0||Long.MAX_VALUE-total<size) known=false;
            else total+=size;
        }
        return new LocalImport.Item(name,size,new LocalImport.Source(){
            public InputStream open() throws IOException {
                InputStream in=resolver.openInputStream(uri);
                if(in==null) throw new IOException("Không thể đọc "+name);
                return in;
            }
            public boolean deleteIfEmpty() throws IOException {
                if(!canMove) return false;
                if(directory) try(Cursor child=query(children(uri))) {if(child.moveToFirst()) return false;}
                return DocumentsContract.deleteDocument(resolver,uri);
            }
        },items);
    }
}
