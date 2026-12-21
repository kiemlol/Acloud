package online.j2mc.acloud;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Native dashboard components using the web palette, artwork and glyphs. */
abstract class Panel extends Activity {
    static final int BG=0xff101116, CARD=0xff191a21, BORDER=0xff2c2e38, TEXT=0xfff5f5fc,
        DIM=0xffa1a4b6, ACCENT=0xff8057e6, LILAC=0xffbca5ff, MINT=0xff59d6b0,
        RED=0xffffabb9, BLUE=0xff70b8ff, CYAN=0xff54cce3, PINK=0xffec91ba,
        GOLD=0xfff6b773, SOFT=0xff23242e, INPUT=0xff14151b;
    LinearLayout body;

    int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
    int width() { return getResources().getConfiguration().screenWidthDp; }
    GradientDrawable shape(int color,int radius,int border) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        if (border!=0) d.setStroke(dp(1),border);
        return d;
    }
    LinearLayout box(boolean horizontal) {
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if (horizontal) layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }
    void pad(View v,int x,int y) { v.setPadding(dp(x),dp(y),dp(x),dp(y)); }
    void add(LinearLayout parent,View child,int gap) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(gap);
        parent.addView(child,p);
    }
    void inline(LinearLayout parent,View child,int gap) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);
        p.leftMargin=dp(gap);
        parent.addView(child,p);
    }
    void grow(LinearLayout parent,View child,int gap) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        p.leftMargin=dp(gap);
        parent.addView(child,p);
    }
    void rule(LinearLayout parent) {
        View v=new View(this);
        v.setBackgroundColor(BORDER);
        parent.addView(v,-1,dp(1));
    }
    LinearLayout surface() {
        LinearLayout c=box(false);
        c.setBackground(shape(CARD,15,BORDER));
        c.setClipToOutline(true);
        return c;
    }
    LinearLayout card() {
        LinearLayout c=surface();
        pad(c,16,16);
        add(body,c,body.getChildCount()==0?0:12);
        return c;
    }
    TextView label(String value,int size,int color,boolean bold) {
        TextView v=new TextView(this);
        v.setText(value);
        v.setTextSize(size); v.setTextColor(color); v.setIncludeFontPadding(false);
        v.setLineSpacing(dp(3),1);
        if (bold) { v.setTypeface(Typeface.DEFAULT_BOLD); v.setLetterSpacing(-0.018f); }
        return v;
    }
    void single(TextView text) {
        text.setSingleLine();
        text.setEllipsize(TextUtils.TruncateAt.END);
    }
    Drawable glyph(int res,int color,int size) {
        Drawable d=getDrawable(res).mutate();
        d.setTint(color);
        d.setBounds(0,0,dp(size),dp(size));
        return d;
    }
    ImageView icon(int res,int color,int size) {
        ImageView view=new ImageView(this);
        view.setImageDrawable(glyph(res,color,size));
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        return view;
    }
    ImageView tile(int res,int color,int size) {
        ImageView view=icon(res,color,size);
        view.setBackground(shape((color&0xffffff)|0x20000000,size/4,0));
        pad(view,size/5,size/5);
        return view;
    }
    void decorate(TextView view,int res,int color) {
        view.setCompoundDrawables(glyph(res,color,17),null,null,null);
        view.setCompoundDrawablePadding(dp(7));
    }
    void style(View view,int color,int radius,int border) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x25ffffff),
            shape(color,radius,border),shape(Color.WHITE,radius,0)));
    }
    Button button(String text,int color,Runnable action) {
        Button b=new Button(this);
        b.setAllCaps(false); b.setText(text); b.setTextSize(14); b.setTextColor(TEXT);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(dp(44));
        style(b,color,9,color==ACCENT?0xff966dff:color==0?0:0xff353640);
        pad(b,12,8);
        b.setOnClickListener(v->action.run());
        return b;
    }
    ImageButton action(int res,String description,int color,Runnable run) {
        ImageButton b=new ImageButton(this);
        b.setContentDescription(description);
        b.setImageDrawable(glyph(res,color,20));
        style(b,0,9,0);
        pad(b,8,8);
        b.setMinimumWidth(dp(40)); b.setMinimumHeight(dp(42));
        b.setOnClickListener(v->run.run());
        return b;
    }
    void enable(View v,boolean active) {
        v.setEnabled(active); v.setAlpha(active?1f:0.45f);
    }
    EditText field(String hint,boolean password) {
        EditText input=new EditText(this);
        input.setSingleLine(); input.setHint(hint); input.setTextColor(TEXT); input.setHintTextColor(DIM);
        input.setTextSize(14);
        input.setInputType(InputType.TYPE_CLASS_TEXT|(password ? InputType.TYPE_TEXT_VARIATION_PASSWORD :
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        input.setBackground(shape(INPUT,9,0xff353640)); pad(input,12,11);
        return input;
    }
    TextView heading(LinearLayout row,int res,String title) {
        row.addView(icon(res,0xffb7b8c9,19));
        TextView text=label(title,16,TEXT,true);
        grow(row,text,9);
        return text;
    }
    void tip(LinearLayout parent,String text) {
        LinearLayout row=box(true);
        row.addView(icon(R.drawable.ic_info,DIM,16));
        grow(row,label(text,13,DIM,false),8);
        add(parent,row,12);
    }
    void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }

    class Metric {
        final LinearLayout frame=surface();
        final TextView number,caption;
        final View fill;
        private final LinearLayout track;
        private String shown="";
        Metric(int res,int color,String title,boolean bar) {
            boolean compact=width()<=400;
            pad(frame,compact?10:13,compact?12:15);
            LinearLayout line=box(true);
            line.addView(tile(res,color,28));
            TextView name=label(title,width()<355?11:12,0xffc9c9d6,false);
            name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            grow(line,name,5); add(frame,line,0);
            number=label("",compact?21:23,TEXT,false);
            single(number);
            number.setAutoSizeTextTypeUniformWithConfiguration(12,compact?21:23,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            number.setHeight(dp(compact?27:29));
            number.setGravity(Gravity.CENTER_VERTICAL);
            add(frame,number,9);
            track=box(true);
            track.setBackground(shape(0xff333540,5,0));
            fill=new View(Panel.this);
            fill.setBackground(shape(color,5,0));
            track.setWeightSum(1);
            track.addView(fill,new LinearLayout.LayoutParams(0,dp(5),0));
            caption=label("",11,DIM,false);
            single(caption);
            if (bar) add(frame,track,13); else add(frame,caption,4);
        }
        void set(String value,String unit,double progress) {
            String display=value+unit;
            if (!shown.equals(display)) {
                shown=display;
                SpannableString text=new SpannableString(display);
                text.setSpan(new StyleSpan(Typeface.BOLD),0,value.length(),0);
                if (!unit.isEmpty()) {
                    text.setSpan(new RelativeSizeSpan(0.53f),value.length(),display.length(),0);
                    text.setSpan(new ForegroundColorSpan(DIM),value.length(),display.length(),0);
                }
                number.setText(text);
            }
            LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)fill.getLayoutParams();
            float fraction=(float)Math.max(0,Math.min(1,progress));
            if (p.weight!=fraction) { p.weight=fraction; fill.setLayoutParams(p); }
        }
    }
    void pair(Metric a,Metric b) {
        LinearLayout row=box(true);
        row.setGravity(Gravity.TOP);
        grow(row,a.frame,0); grow(row,b.frame,12);
        add(body,row,12);
    }
    private Bitmap scene;
    Drawable landscape() {
        if (scene==null) scene=BitmapFactory.decodeResource(getResources(),R.drawable.landscape);
        return new Drawable() {
            final Paint paint=new Paint();
            final Matrix transform=new Matrix();
            Shader horizontal,vertical;
            @Override protected void onBoundsChange(Rect r) {
                float w=r.width(),h=r.height();
                if (w==0 || h==0) return;
                float scale=Math.max(w/scene.getWidth(),h/scene.getHeight());
                transform.setScale(scale,scale);
                transform.postTranslate((w-scene.getWidth()*scale)*0.91f,(h-scene.getHeight()*scale)*0.5f);
                horizontal=new LinearGradient(0,0,w,0,new int[]{0xf51d1932,0xaf211c37,0x08211c37},
                    new float[]{0,0.52f,0.90f},Shader.TileMode.CLAMP);
                vertical=new LinearGradient(0,h,0,h*0.4f,0xa6161325,0x00161325,Shader.TileMode.CLAMP);
            }
            @Override public void draw(Canvas c) {
                paint.setShader(null); paint.setFilterBitmap(false);
                c.drawBitmap(scene,transform,paint);
                paint.setShader(vertical); c.drawRect(getBounds(),paint);
                paint.setShader(horizontal); c.drawRect(getBounds(),paint);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }
}
