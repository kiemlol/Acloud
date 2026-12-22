package online.j2mc.acloud;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;

/** Copy complete ZIPs into a user-selected SAF folder without deleting user files. */
final class BackupDirectory {
    static int sync(Context context,Uri tree,File backups) throws IOException {
        if (!DocumentsContract.isTreeUri(tree)) throw new IOException("Chọn lại thư mục sao lưu.");
        File[] files=BackupStore.list(backups);
        if (files.length==0) throw new IOException("Chưa có bản sao ZIP để đồng bộ.");
        Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
        Set<String> existing=new HashSet<>();
        try (Cursor cursor=context.getContentResolver().query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)) {
            if (cursor==null) throw new IOException("Không đọc được thư mục. Hãy liên kết lại.");
            while (cursor.moveToNext()) existing.add(cursor.getString(0));
        }
        int copied=0;
        for (File file:files) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Đã hủy đồng bộ.");
            if (existing.contains(file.getName())) continue;
            Uri temporary=null;
            try {
                temporary=DocumentsContract.createDocument(context.getContentResolver(),parent,"application/zip",file.getName()+".part-"+UUID.randomUUID());
                if (temporary==null) throw new IOException("Không tạo được tệp trong thư mục đã chọn.");
                try (OutputStream out=context.getContentResolver().openOutputStream(temporary,"wt")) {
                    if (out==null) throw new IOException("Không ghi được bản sao lưu.");
                    ServerFiles.copy(backups,file.getName(),out);
                }
                Uri renamed=DocumentsContract.renameDocument(context.getContentResolver(),temporary,file.getName());
                if (renamed==null) throw new IOException("Không hoàn tất được tệp ZIP. Hãy dùng Xuất ZIP hoặc chọn thư mục khác.");
                temporary=null;copied++;
            } catch(RuntimeException e) { throw new IOException("Không đồng bộ được. Kiểm tra quyền thư mục hoặc dùng Xuất ZIP.",e); }
            finally {
                if (temporary!=null) try {DocumentsContract.deleteDocument(context.getContentResolver(),temporary);}
                catch(Exception ignored) { /* An incomplete .part file is never treated as a ZIP backup. */ }
            }
        }
        return copied;
    }
}
