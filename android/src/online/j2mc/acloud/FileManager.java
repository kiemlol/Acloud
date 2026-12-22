package online.j2mc.acloud;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static online.j2mc.acloud.Panel.*;

/** Compact whole-row navigation and live queued file operations. */
final class FileManager {
    private static final int UPLOAD=71,EXPORT=72,EDITOR=73,PAGE_SIZE=50;
    private final MainActivity ui;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler clock=new Handler(Looper.getMainLooper());
    private final SharedPreferences picker;
    private String profile="",path="",query="";
    private boolean descending,processing,selecting;
    private final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private List<FileWorkspace.Entry> shown=Collections.emptyList();
    private LinearLayout selectedBar;
    private TextView selectedLabel;
    private int page,generation;
    private LinearLayout listing;
    private TextView summary,pending;
    private final Runnable search=()->{page=0;load();};
    FileManager(MainActivity ui){this.ui=ui;picker=ui.getSharedPreferences("file-picker",0);}
    void close(){generation++;clock.removeCallbacksAndMessages(null);worker.shutdown();}
    void save(Bundle out){out.putString("files.profile",profile);out.putString("files.path",path);out.putString("files.query",query);out.putBoolean("files.desc",descending);out.putInt("files.page",page);out.putStringArrayList("files.selected",new ArrayList<>(selected));out.putBoolean("files.selecting",selecting);}
    void restore(Bundle in){if(in!=null){profile=in.getString("files.profile","");path=in.getString("files.path","");query=in.getString("files.query","");descending=in.getBoolean("files.desc");page=in.getInt("files.page");selecting=in.getBoolean("files.selecting");List<String> old=in.getStringArrayList("files.selected");if(old!=null)selected.addAll(old);}}
    private FileWorkspace workspace(){return ServerService.workspace(ui,ui.currentId());}
    void show(){
        generation++;
        if(!profile.equals(ui.currentId())){profile=ui.currentId();path="";query="";page=0;selected.clear();selecting=false;}
        LinearLayout frame=ui.surface();ui.add(ui.body,frame,0);
        LinearLayout heading=ui.box(true);ui.pad(heading,12,8);
        ui.grow(heading,ui.label(path.isEmpty()?"Thư mục gốc":"Tệp máy chủ",15,TEXT,true),0);
        heading.addView(ui.action(R.drawable.ic_restart,"Làm mới thư mục",DIM,this::load));
        ImageButton more=ui.action(R.drawable.ic_plus,"Tạo, tải lên và quản lý thay đổi",LILAC,()->{});more.setOnClickListener(v->tools(more));heading.addView(more);ui.add(frame,heading,0);
        HorizontalScrollView breadcrumbs=new HorizontalScrollView(ui);breadcrumbs.setHorizontalScrollBarEnabled(false);LinearLayout line=ui.box(true);ui.pad(line,8,0);
        crumb(line,"Máy chủ","");String partial="";
        for(String part:path.split("/"))if(!part.isEmpty()){partial=partial.isEmpty()?part:partial+"/"+part;ui.inline(line,ui.label("/",13,DIM,false),0);crumb(line,part,partial);}
        breadcrumbs.addView(line);ui.add(frame,breadcrumbs,0);
        selectedBar=ui.box(true);ui.pad(selectedBar,12,4);selectedLabel=ui.label("",13,LILAC,true);ui.grow(selectedBar,selectedLabel,0);
        selectedBar.addView(ui.button("Di chuyển",SOFT,()->destination(new ArrayList<>(selected))));
        selectedBar.addView(ui.action(R.drawable.ic_trash,"Xóa các mục đã chọn",RED,this::deleteSelected));
        selectedBar.addView(ui.action(R.drawable.ic_restart,"Bỏ chọn",DIM,()->{selected.clear();selecting=false;ui.redraw();}));ui.add(frame,selectedBar,0);selectionStatus();
        LinearLayout filter=ui.box(true);ui.pad(filter,12,8);EditText input=ui.field("Tìm trong thư mục",false);input.setText(query);ui.grow(filter,input,0);
        ImageButton order=ui.action(R.drawable.ic_down,"Sắp xếp tên "+(descending?"Z–A":"A–Z"),DIM,()->{descending=!descending;page=0;load();});filter.addView(order);ui.add(frame,filter,0);
        input.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int n){}public void onTextChanged(CharSequence s,int a,int b,int c){query=s.toString();selected.clear();clock.removeCallbacks(search);clock.postDelayed(search,300);}public void afterTextChanged(Editable s){}});
        pending=ui.label("",12,GOLD,false);ui.pad(pending,16,8);ui.add(frame,pending,0);pending.setVisibility(View.GONE);
        ui.rule(frame);summary=ui.label("Đang đọc…",12,DIM,false);ui.pad(summary,16,10);ui.add(frame,summary,0);
        listing=ui.box(false);ui.add(frame,listing,0);load();
    }
    private void crumb(LinearLayout line,String text,String target){Button b=ui.button(text,0,()->{path=target;page=0;query="";selected.clear();selecting=false;ui.redraw();});b.setTextSize(12);b.setTextColor(target.equals(path)?TEXT:LILAC);ui.inline(line,b,0);}
    private void tools(View anchor){
        PopupMenu menu=new PopupMenu(ui,anchor);String[] titles={"Tạo tệp văn bản","Tạo thư mục","Tải tệp lên","Khởi động lại máy chủ","Bỏ các thay đổi chưa áp dụng","Thùng rác và bản trước","Chọn nhiều tệp/thư mục","Chọn tất cả trong thư mục"};
        for(int i=0;i<titles.length;i++)menu.getMenu().add(0,i,i,titles[i]);
        menu.setOnMenuItemClickListener(item->{switch(item.getItemId()){
            case 0:name("Tạo tệp văn bản","config.yml",value->{String file=FileWorkspace.child(path,value);work(w->{w.save(file,"",null);});});break;
            case 1:name("Tạo thư mục","Tên thư mục",value->{String folder=FileWorkspace.child(path,value);work(w->w.mkdir(folder));});break;
            case 2:pickUpload();break;
            case 3:ui.requestRestart();break;
            case 4:confirm("Bỏ thay đổi đang chờ?","Bỏ những thay đổi chưa áp dụng. Thay đổi đã áp dụng sẽ giữ nguyên; bản trước nằm trong Thùng rác.",()->work(FileWorkspace::discard));break;
            case 5:trash();break;
            case 6:selecting=true;ui.redraw();break;
            case 7:selecting=true;selected.clear();for(FileWorkspace.Entry e:shown){if(selected.size()==FileWorkspace.MAX_OPERATIONS)break;selected.add(e.path);}ui.redraw();break;
        }return true;});menu.show();
    }
    private interface Named{void run(String name)throws Exception;}
    private void name(String title,String value,Named action){
        EditText field=ui.field(value,false);LinearLayout form=ui.box(false);ui.pad(form,18,8);ui.add(form,field,0);
        if(title.startsWith("Đổi")){field.setText(value);field.selectAll();}
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle(title).setView(form).setNegativeButton("Hủy",null).setPositiveButton("Lưu",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{try{action.run(field.getText().toString().trim());dialog.dismiss();}catch(Exception e){field.setError(e.getMessage());}}));dialog.show();
    }
    private void confirm(String title,String message,Runnable run){new AlertDialog.Builder(ui).setTitle(title).setMessage(message).setNegativeButton("Hủy",null).setPositiveButton("Tiếp tục",(d,w)->run.run()).show();}
    private void load(){
        if(listing==null||worker.isShutdown())return;int ticket=++generation;String folder=path,filter=query;boolean order=descending;String activeProfile=ui.currentId();FileWorkspace files=workspace();
        worker.execute(()->{try{
            // Keep the queue/discard controls usable if an interrupted apply needs attention.
            try{ServerService.flushFilesIfStopped(ui,activeProfile);}catch(IOException deferred){ /* Show the durable pending view. */ }
            List<FileWorkspace.Entry> entries=files.list(folder,filter,order);int waiting=files.pending();
            ui.runOnUiThread(()->{if(ui.isDestroyed()||ticket!=generation||!activeProfile.equals(ui.currentId())||ui.currentPage()!=ManagementPages.FILES)return;
                shown=entries;listing.removeAllViews();selectionStatus();int folders=0;for(FileWorkspace.Entry e:entries)if(e.directory)folders++;
                summary.setText(folders+" thư mục · "+(entries.size()-folders)+" tệp  ·  "+(order?"Tên Z–A":"Tên A–Z"));
                pending.setVisibility(waiting>0?View.VISIBLE:View.GONE);pending.setText(waiting+" thay đổi đã lưu · khởi động lại để áp dụng.");pending.setOnClickListener(v->ui.requestRestart());
                page=Math.min(page,Math.max(0,(entries.size()-1)/PAGE_SIZE));
                if(!folder.isEmpty()){LinearLayout up=row(R.drawable.ic_folder,DIM,"..","Lên một cấp",()->{int i=path.lastIndexOf('/');path=i<0?"":path.substring(0,i);query="";page=0;selected.clear();selecting=false;ui.redraw();},null);listing.addView(up);}
                for(int i=page*PAGE_SIZE;i<Math.min(entries.size(),(page+1)*PAGE_SIZE);i++){
                    FileWorkspace.Entry entry=entries.get(i);ui.rule(listing);
                    LinearLayout row=row(entry.directory?R.drawable.ic_folder:R.drawable.ic_document,entry.directory?GOLD:BLUE,entry.name,
                        (entry.directory?"Thư mục":size(entry.size))+(entry.pending?" · Chờ áp dụng":""),()->open(entry),entry);
                    listing.addView(row);
                }
                if(entries.isEmpty()){TextView empty=ui.label("Thư mục trống hoặc không có kết quả.",14,DIM,false);ui.pad(empty,16,24);ui.add(listing,empty,0);}
                if(entries.size()>PAGE_SIZE){LinearLayout controls=ui.box(true);ui.pad(controls,12,8);Button prev=ui.button("‹",SOFT,()->{page--;load();}),next=ui.button("›",SOFT,()->{page++;load();});ui.enable(prev,page>0);ui.enable(next,(page+1)*PAGE_SIZE<entries.size());controls.addView(prev);ui.grow(controls,ui.label("Trang "+(page+1),13,DIM,false),12);controls.addView(next);ui.add(listing,controls,0);}
            });
        }catch(Exception e){ui.runOnUiThread(()->{if(!ui.isDestroyed()&&ticket==generation){listing.removeAllViews();summary.setText(e.getMessage());}});}});
    }
    private LinearLayout row(int icon,int tint,String name,String detail,Runnable open,FileWorkspace.Entry entry){
        LinearLayout row=ui.box(true);row.setMinimumHeight(ui.dp(64));ui.pad(row,14,9);ui.style(row,CARD,0,0);
        if(selecting&&entry!=null){CheckBox check=new CheckBox(ui);check.setButtonTintList(android.content.res.ColorStateList.valueOf(LILAC));check.setChecked(selected.contains(entry.path));check.setContentDescription("Chọn "+name);check.setOnClickListener(v->toggle(entry));row.addView(check);}
        row.addView(ui.tile(icon,tint,34));LinearLayout text=ui.box(false);TextView title=ui.label(name,14,TEXT,false);ui.single(title);ui.add(text,title,0);ui.add(text,ui.label(detail,11,entry!=null&&entry.pending?GOLD:DIM,false),5);ui.grow(row,text,12);
        row.setOnClickListener(v->{if(selecting&&entry!=null)toggle(entry);else open.run();});row.setFocusable(true);row.setContentDescription(name+", "+detail);
        if(entry!=null){ImageButton more=ui.action(R.drawable.ic_menu,"Thao tác "+name,DIM,()->actions(entry));row.addView(more);row.setOnLongClickListener(v->{selecting=true;toggle(entry);return true;});}
        else row.addView(ui.icon(R.drawable.ic_right,DIM,16));return row;
    }
    private void open(FileWorkspace.Entry entry){
        if(entry.directory){path=entry.path;query="";page=0;selected.clear();selecting=false;ui.redraw();return;}
        if(!FileWorkspace.editable(entry.path)){actions(entry);return;}
        ui.startActivityForResult(new Intent(ui,FileEditorActivity.class).putExtra("profile",ui.currentId()).putExtra("path",entry.path),EDITOR);
    }
    private void actions(FileWorkspace.Entry entry){
        boolean zip=!entry.directory&&entry.name.toLowerCase(Locale.ROOT).endsWith(".zip");
        String[] actions=zip?new String[]{"Mở tệp / chỉnh sửa","Tải xuống","Đổi tên","Xóa","Di chuyển","Chọn nhiều","Giải nén ZIP"}:new String[]{entry.directory?"Mở thư mục":"Mở tệp / chỉnh sửa","Tải xuống","Đổi tên","Xóa","Di chuyển","Chọn nhiều"};
        new AlertDialog.Builder(ui).setTitle(entry.name).setItems(actions,(d,index)->{
            if(index==4)destination(Collections.singletonList(entry.path));
            if(index==5){selecting=true;toggle(entry);}
            if(index==6)extract(entry);
            if(index==0){if(entry.directory||FileWorkspace.editable(entry.path))open(entry);else ui.toast("Tệp nhị phân không mở bằng trình văn bản. Dùng Tải xuống để xem bằng công cụ phù hợp.");}
            if(index==1){if(entry.directory){ui.toast("Dùng Sao lưu để xuất thế giới hoặc toàn bộ máy chủ.");return;}pickExport(entry.path,entry.name);}
            if(index==2)name("Đổi tên",entry.name,value->work(w->w.rename(entry.path,value)));
            if(index==3)confirm("Xóa "+entry.name+"?",(entry.directory?"Xóa cả thư mục và các mục con. ":"")+"Nếu máy chủ đang chạy, việc xóa sẽ chờ khởi động lại. Bản trước khi áp dụng được giữ trong Thùng rác.",()->work(w->w.delete(entry.path)));
        }).setNegativeButton("Đóng",null).show();
    }
    private void selectionStatus(){
        if(selectedBar==null)return;selectedBar.setVisibility(selecting?View.VISIBLE:View.GONE);selectedLabel.setText("Đã chọn "+selected.size());ui.enable(selectedBar.getChildAt(1),!selected.isEmpty());ui.enable(selectedBar.getChildAt(2),!selected.isEmpty());
    }
    private void toggle(FileWorkspace.Entry entry){
        if(!selected.remove(entry.path)){if(selected.size()>=FileWorkspace.MAX_OPERATIONS){ui.toast("Chọn tối đa 200 mục mỗi lần.");return;}selected.add(entry.path);}
        selectionStatus();load();
    }
    private void deleteSelected(){
        if(selected.isEmpty()){ui.toast("Chưa chọn tệp hoặc thư mục.");return;}List<String> paths=new ArrayList<>(selected);
        confirm("Xóa "+paths.size()+" mục?","Bao gồm các mục con trong thư mục. Khi đang chạy, thao tác chờ khởi động lại; bản trước được giữ trong Thùng rác.",()->work(w->w.delete(paths),()->{selected.clear();selecting=false;selectionStatus();}));
    }
    private void destination(List<String> paths){
        if(paths.isEmpty()){ui.toast("Chưa chọn tệp hoặc thư mục.");return;}
        FileWorkspace files=workspace();String selectedProfile=ui.currentId();String[] target={path};int[] ticket={0};
        LinearLayout content=ui.box(false);ui.pad(content,16,8);LinearLayout navigation=ui.box(true);TextView location=ui.label("",12,LILAC,false);ui.add(content,location,0);
        ListView dirs=new ListView(ui);dirs.setBackgroundColor(CARD);dirs.setDivider(new android.graphics.drawable.ColorDrawable(BORDER));dirs.setDividerHeight(ui.dp(1));
        content.addView(navigation);content.addView(dirs,new LinearLayout.LayoutParams(-1,ui.dp(280)));
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle("Di chuyển "+paths.size()+" mục đến").setView(content).setNegativeButton("Hủy",null).setPositiveButton("Di chuyển vào đây",null).create();
        Runnable[] refresh={null};refresh[0]=()->{
            int request=++ticket[0];String folder=target[0];dirs.setAdapter(null);ui.enable(dialog.getButton(-1),false);location.setText(folder.isEmpty()?"Thư mục gốc":"/"+folder);
            worker.execute(()->{try{
                List<FileWorkspace.Entry> entries=files.list(folder,"",false);List<FileWorkspace.Entry> folders=new ArrayList<>();
                for(FileWorkspace.Entry e:entries)if(e.directory){boolean inside=false;for(String source:paths)if(e.path.equals(source)||e.path.startsWith(source+"/")){inside=true;break;}if(!inside)folders.add(e);}
                ui.runOnUiThread(()->{if(ui.isDestroyed()||!dialog.isShowing()||request!=ticket[0])return;
                    List<String> labels=new ArrayList<>();for(FileWorkspace.Entry e:folders)labels.add("▸  "+e.name);
                    ArrayAdapter<String> adapter=new ArrayAdapter<String>(ui,android.R.layout.simple_list_item_1,labels){@Override public View getView(int p,View v,android.view.ViewGroup parent){TextView text=(TextView)super.getView(p,v,parent);text.setTextColor(TEXT);text.setTextSize(14);return text;}};
                    dirs.setAdapter(adapter);ui.enable(dialog.getButton(-1),true);dirs.setOnItemClickListener((parent,v,index,id)->{target[0]=folders.get(index).path;refresh[0].run();});
                });
            }catch(Exception e){ui.runOnUiThread(()->ui.toast(e.getMessage()));}});
        };
        ui.grow(navigation,ui.button("Thư mục gốc",SOFT,()->{target[0]="";refresh[0].run();}),0);
        ui.grow(navigation,ui.button("Lên một cấp",SOFT,()->{int slash=target[0].lastIndexOf('/');target[0]=slash<0?"":target[0].substring(0,slash);refresh[0].run();}),8);
        dialog.setOnShowListener(d->{dialog.getButton(-1).setOnClickListener(v->{
            if(!selectedProfile.equals(ui.currentId())){ui.toast("Máy chủ đã thay đổi.");dialog.dismiss();return;}
            String dest=target[0];work(w->w.move(paths,dest),()->{selected.clear();selecting=false;selectionStatus();});dialog.dismiss();
        });refresh[0].run();});dialog.show();
    }
    private void extract(FileWorkspace.Entry entry){
        LinearLayout form=ui.box(false);ui.pad(form,18,8);EditText destination=ui.field("Để trống để giải nén tại đây",false);
        destination.setText(entry.name.substring(0,entry.name.length()-4));ui.add(form,destination,0);
        CheckBox replace=new CheckBox(ui);replace.setText("Thay thế các tệp trùng tên");replace.setTextColor(TEXT);ui.add(form,replace,10);
        ui.add(form,ui.label("Tối đa 200 mục và 512 MiB chờ; ZIP world lớn dùng Sao lưu. Khi đang chạy, kết quả chờ khởi động lại. Chỉ giải nén ZIP đáng tin cậy; plugin Java có thể truy cập dữ liệu ứng dụng.",12,DIM,false),8);
        String folder=path;
        AlertDialog dialog=new AlertDialog.Builder(ui).setTitle("Giải nén "+entry.name).setView(form).setNegativeButton("Hủy",null).setPositiveButton("Giải nén",null).create();
        dialog.setOnShowListener(d->dialog.getButton(-1).setOnClickListener(v->{try{
            String name=destination.getText().toString().trim();String target=name.isEmpty()?folder:FileWorkspace.child(folder,name);boolean overwrite=replace.isChecked();
            work(w->w.extract(entry.path,target,overwrite));dialog.dismiss();
        }catch(Exception e){destination.setError(e.getMessage());}}));dialog.show();
    }
    private interface Work{void run(FileWorkspace files)throws Exception;}
    private void work(Work task){work(task,()->{});}
    private void work(Work task,Runnable success){
        if(processing){ui.toast("Thao tác trước đang được xử lý.");return;}processing=true;String activeProfile=ui.currentId();FileWorkspace files=workspace();
        worker.execute(()->{String message;boolean ok=false;try{
            task.run(files);ok=true;ServerService.flushFilesIfStopped(ui,activeProfile);message=files.pending()>0?"Đã lưu thay đổi · khởi động lại máy chủ để áp dụng.":"Đã cập nhật tệp máy chủ.";
        }catch(Exception e){message=e.getMessage();}String result=message;boolean complete=ok;
            ui.runOnUiThread(()->{processing=false;if(!ui.isDestroyed()&&activeProfile.equals(ui.currentId())){if(complete)success.run();ui.toast(result);load();}});
        });
    }
    private void pickUpload(){
        picker.edit().clear().putString("profile",ui.currentId()).putString("folder",path).apply();
        ui.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),UPLOAD);
    }
    private void pickExport(String relative,String name){
        picker.edit().clear().putString("profile",ui.currentId()).putString("path",relative).apply();
        ui.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),EXPORT);
    }
    boolean result(int request,int result,Intent intent){
        if(request==EDITOR){ui.redraw();return true;}
        if(request!=UPLOAD&&request!=EXPORT)return false;
        if(result!=Activity.RESULT_OK||intent==null||intent.getData()==null)return true;
        if(!ui.currentId().equals(picker.getString("profile",""))){ui.toast("Máy chủ đã thay đổi. Hãy chọn lại thao tác.");return true;}
        Uri uri=intent.getData();String target=picker.getString("path",""),folder=picker.getString("folder","");
        if(request==EXPORT){work(w->{try(OutputStream out=ui.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Không ghi được tệp.");w.copy(target,out);}});return true;}
        String activeProfile=ui.currentId();FileWorkspace files=workspace();
        worker.execute(()->{try{
            String name;
            try(Cursor c=ui.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c==null||!c.moveToFirst())throw new IOException("Không đọc được tên tệp.");name=c.getString(0);}
            String path=FileWorkspace.child(folder,name),expected=files.revision(path);
            ui.runOnUiThread(()->{if(ui.isDestroyed()||!activeProfile.equals(ui.currentId()))return;
                Runnable upload=()->work(w->{try(InputStream in=ui.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Không đọc được tệp.");w.put(path,in,expected);}});
                if(name.toLowerCase(Locale.ROOT).endsWith(".jar")||expected!=null)confirm("Tải lên "+name+"?",(expected!=null?"Tệp hiện có sẽ được thay thế. ":"")+"Khi đang chạy, thay đổi chờ khởi động lại. Plugin JAR có thể đọc/sửa dữ liệu và truy cập mạng của ứng dụng.",upload);else upload.run();
            });
        }catch(Exception e){ui.runOnUiThread(()->ui.toast(e.getMessage()));}});return true;
    }
    private void trash(){
        String activeProfile=ui.currentId();FileWorkspace files=workspace();
        worker.execute(()->{try{List<FileWorkspace.Trash> trash=files.trash();
            ui.runOnUiThread(()->{if(ui.isDestroyed()||!activeProfile.equals(ui.currentId()))return;
                String[] labels=new String[trash.size()];for(int i=0;i<labels.length;i++)labels[i]=trash.get(i).path+(trash.get(i).directory?"/":"")+" · "+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT,new Locale("vi","VN")).format(new Date(trash.get(i).modified));
                new AlertDialog.Builder(ui).setTitle("Thùng rác / bản trước khi thay đổi").setItems(labels,(d,index)->confirm("Khôi phục mục này?",labels[index]+" sẽ trở về đường dẫn gốc và thay thế mục hiện tại nếu có. Bản hiện tại cũng được giữ trong Thùng rác. Khi đang chạy, chờ khởi động lại để áp dụng.",()->work(w->w.restore(trash.get(index).id,true))))
                    .setNegativeButton("Đóng",null).setNeutralButton("Dọn thùng rác",(d,w)->confirm("Xóa vĩnh viễn?","Xóa các bản trước đang giữ trong thùng rác, không thể hoàn tác.",()->work(FileWorkspace::emptyTrash))).show();
            });
        }catch(Exception e){ui.runOnUiThread(()->ui.toast(e.getMessage()));}});
    }
    private static String size(long bytes){return bytes<1024?bytes+" B":bytes<1048576?String.format(Locale.ROOT,"%.1f KiB",bytes/1024.0):String.format(Locale.ROOT,"%.1f MiB",bytes/1048576.0);}
}
