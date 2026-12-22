package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Full-height editor with private draft recovery and optimistic save checks. */
public final class FileEditorActivity extends Panel {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Handler clock=new Handler(Looper.getMainLooper());
    private FileWorkspace files;
    private EditText editor,find;
    private TextView status,position;
    private Button save;
    private String profile,path,revision,original="",draft;
    private boolean loaded,saving,highlighting,closing,discarded,modified;
    private int generation;
    private final Runnable draftWrite=()->persist();
    private final Runnable decorate=()->decorateCode();
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        profile=getIntent().getStringExtra("profile");path=getIntent().getStringExtra("path");
        try {files=ServerService.workspace(this,profile);ServerFiles.resolve(files.root,path);}
        catch(Exception e){toast("Không mở được tệp.");finish();return;}
        draft=state==null?UUID.randomUUID().toString():state.getString("draft",UUID.randomUUID().toString());
        if(!draft.matches("[a-f0-9-]{36}")){finish();return;}
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        LinearLayout root=box(false);root.setBackgroundColor(BG);root.setFitsSystemWindows(true);
        LinearLayout header=box(true);pad(header,8,6);
        header.addView(action(R.drawable.ic_right,"Quay lại danh sách tệp",DIM,this::onBackPressed));
        TextView title=label(path.substring(path.lastIndexOf('/')+1),17,TEXT,true);single(title);grow(header,title,6);
        save=button("Lưu",ACCENT,()->save(false));header.addView(save);add(root,header,0);
        TextView location=label(path,12,DIM,false);single(location);pad(location,16,8);add(root,location,0);
        LinearLayout tools=box(true);pad(tools,12,4);
        find=field("Tìm trong tệp",false);grow(tools,find,0);
        tools.addView(action(R.drawable.ic_down,"Tìm kết quả tiếp theo",LILAC,this::findNext));
        tools.addView(action(R.drawable.ic_restart,"Tải lại tệp",DIM,()->reload(true)));
        tools.addView(action(R.drawable.ic_edit,"Chèn hai dấu cách",DIM,()->{if(loaded&&!saving){int a=Math.max(0,editor.getSelectionStart()),b=Math.max(a,editor.getSelectionEnd());editor.getText().replace(a,b,"  ");}}));add(root,tools,0);
        status=label("Đang mở tệp…",12,DIM,false);pad(status,16,8);add(root,status,0);rule(root);
        editor=new EditText(this);editor.setSaveEnabled(false);editor.setTextSize(14);editor.setTextColor(TEXT);editor.setHintTextColor(DIM);
        editor.setTypeface(Typeface.MONOSPACE);editor.setGravity(Gravity.TOP|Gravity.START);editor.setBackgroundColor(INPUT);
        editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setFilters(new InputFilter[]{new InputFilter.LengthFilter(FileWorkspace.TEXT_LIMIT)});editor.setHorizontallyScrolling(true);editor.setPadding(dp(16),dp(12),dp(16),dp(12));editor.setEnabled(false);
        root.addView(editor,new LinearLayout.LayoutParams(-1,0,1));
        position=label("UTF-8",12,DIM,false);pad(position,16,10);add(root,position,0);setContentView(root);
        editor.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int c,int n){}public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable value){if(!loaded||highlighting)return;modified=true;update();clock.removeCallbacks(draftWrite);clock.postDelayed(draftWrite,700);clock.removeCallbacks(decorate);clock.postDelayed(decorate,250);}
        });
        editor.setOnClickListener(v->update());reload(false);
    }
    private boolean dirty(){return loaded&&modified&&(editor.length()>100000||!original.contentEquals(editor.getText()));}
    private File draftFile(){return new File(getNoBackupFilesDir(),"editor-"+draft);}
    private void persist(){
        if(!loaded||discarded)return;
        String text=editor.getText().toString(),base=revision;
        IO.execute(()->{try {
            File target=draftFile();File temp=File.createTempFile("editor-",".part",getNoBackupFilesDir());
            try {try(DataOutputStream out=new DataOutputStream(new FileOutputStream(temp))){out.writeUTF(profile);out.writeUTF(path);out.writeUTF(base);byte[] b=text.getBytes(StandardCharsets.UTF_8);out.writeInt(b.length);out.write(b);}
                java.nio.file.Files.move(temp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } finally {temp.delete();}
        }catch(IOException ignored){ /* Saving the server file remains explicit. */ }});
    }
    private void update(){
        boolean changed=dirty();enable(save,loaded&&changed&&!saving&&FileWorkspace.writable(path));save.setText(saving?"Đang lưu…":changed?"Lưu *":"Lưu");
        int cursor=Math.max(0,editor.getSelectionStart()),line=1,column=1;CharSequence text=editor.getText();
        android.text.Layout layout=editor.getLayout();
        if(layout!=null) {
            line=layout.getLineForOffset(cursor)+1;
            column=cursor-layout.getLineStart(line-1)+1;
        } else for(int i=0;i<Math.min(cursor,text.length());i++){if(text.charAt(i)=='\n'){line++;column=1;}else column++;}
        position.setText("Dòng "+line+", cột "+column+"  ·  UTF-8  ·  "+text.length()+" ký tự");
    }
    private void reload(boolean confirm){
        if(saving)return;
        if(confirm&&dirty()){new AlertDialog.Builder(this).setTitle("Bỏ nội dung chưa lưu?").setMessage("Tải lại phiên bản đang được lưu của tệp.")
            .setNegativeButton("Tiếp tục sửa",null).setPositiveButton("Tải lại",(d,w)->load(false)).show();return;}
        load(!confirm);
    }
    private void load(boolean recoverDraft){
        final int ticket=++generation;enable(save,false);
        IO.execute(()->{try{
            FileWorkspace.Document doc=files.open(path);String restored=null,base=doc.revision;
            if(recoverDraft&&draftFile().isFile())try(DataInputStream in=new DataInputStream(new FileInputStream(draftFile()))){
                if(profile.equals(in.readUTF())&&path.equals(in.readUTF())){base=in.readUTF();int n=in.readInt();if(n<0||n>FileWorkspace.TEXT_LIMIT)throw new IOException();byte[] b=new byte[n];in.readFully(b);restored=new String(b,StandardCharsets.UTF_8);}
            }
            String content=restored==null?doc.text:restored,expected=base;
            runOnUiThread(()->{if(isDestroyed()||ticket!=generation)return;loaded=false;original=doc.text;revision=expected;editor.setText(content);modified=!original.equals(content);loaded=true;
                editor.setEnabled(FileWorkspace.writable(path));status.setText(!FileWorkspace.writable(path)?"Chỉ xem · tệp do runtime quản lý":doc.pending?"Đã lưu · chờ khởi động lại để áp dụng":"Sửa nội dung rồi nhấn Lưu. Thay đổi khi đang chạy cần khởi động lại.");
                if(path.equals("server.properties"))status.append(" Người chơi (1–32) và tầm nhìn (2–12) đồng bộ Cấu hình; kết nối do Acloud quản lý.");update();decorateCode();});
        }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){status.setText(e.getMessage());enable(save,false);}});}});
    }
    private void save(boolean exit){
        if(!loaded||saving)return;String text=editor.getText().toString(),expected=revision;saving=true;update();
        IO.execute(()->{try{
            files.save(path,text,expected);
            boolean applied=false;String note="";
            try{applied=ServerService.flushFilesIfStopped(this,profile);}catch(IOException deferred){note=" Chưa áp dụng đầy đủ: "+deferred.getMessage();}
            FileWorkspace.Document doc=files.open(path);boolean disk=applied;String extra=note;
            runOnUiThread(()->{if(isDestroyed())return;saving=false;original=text;modified=!text.contentEquals(editor.getText());revision=doc.revision;status.setText((disk?"Đã lưu vào máy chủ.":"Đã lưu · chờ khởi động lại để áp dụng.")+extra);update();persist();if(exit&&!dirty())closeEditor();});
        }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){saving=false;status.setText(e.getMessage());toast(e.getMessage());update();}});}});
    }
    private void findNext(){
        String needle=find.getText().toString();if(needle.isEmpty()||!loaded)return;
        int[] found=EditorText.find(editor.getText().toString(),needle,editor.getSelectionEnd());
        if(found==null){toast("Không tìm thấy.");return;}editor.requestFocus();editor.setSelection(found[0],found[1]);update();
    }
    private void decorateCode(){
        if(!loaded||editor.length()>50000)return;highlighting=true;Editable text=editor.getText();
        for(ForegroundColorSpan span:text.getSpans(0,text.length(),ForegroundColorSpan.class))text.removeSpan(span);
        Pattern[] patterns={Pattern.compile("(?m)#.*$|//.*$"),Pattern.compile("\\b(true|false|null|yes|no|[0-9]+)\\b"),Pattern.compile("\"[^\"\\n]*\"|(?m)^[ \\t]*[A-Za-z0-9_.-]+(?=\\s*[:=])")};
        int[] colors={DIM,MINT,BLUE};for(int p=0;p<patterns.length;p++){Matcher m=patterns[p].matcher(text);while(m.find())text.setSpan(new ForegroundColorSpan(colors[p]),m.start(),m.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
        highlighting=false;
    }
    private void closeEditor(){discarded=true;closing=true;clock.removeCallbacks(draftWrite);IO.execute(()->draftFile().delete());finish();}
    @Override public void onBackPressed(){
        if(saving){toast("Đang lưu tệp…");return;}
        if(!dirty()){closeEditor();return;}
        new AlertDialog.Builder(this).setTitle("Nội dung chưa lưu").setMessage("Lưu thay đổi trước khi đóng tệp?")
            .setNegativeButton("Tiếp tục sửa",null).setNeutralButton("Bỏ thay đổi",(d,w)->closeEditor()).setPositiveButton("Lưu và đóng",(d,w)->save(true)).show();
    }
    @Override protected void onSaveInstanceState(Bundle state){persist();state.putString("draft",draft);super.onSaveInstanceState(state);}
    @Override protected void onPause(){if(!closing)persist();super.onPause();}
    @Override protected void onDestroy(){generation++;clock.removeCallbacksAndMessages(null);super.onDestroy();}
}
