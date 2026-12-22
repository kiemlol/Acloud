package online.j2mc.acloud;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.util.function.Consumer;

/** Native chart with touch inspection and an accessible sample description. */
final class TpsChart extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<MetricHistory.Point> points=Collections.emptyList();
    private final Consumer<MetricHistory.Point> selected;
    private int selection=-1;
    TpsChart(Context context,Consumer<MetricHistory.Point> selected) {
        super(context); this.selected=selected; setFocusable(true); setClickable(true);
        setContentDescription("Lịch sử TPS. Chưa có dữ liệu.");
    }
    void data(List<MetricHistory.Point> next) {
        if (points.size()==next.size() && (next.isEmpty() || points.get(points.size()-1).time==next.get(next.size()-1).time)) return;
        points=next; selection=-1;
        setContentDescription(next.isEmpty()?"Lịch sử TPS. Chưa có dữ liệu.":
            "Lịch sử "+next.size()+" mẫu. TPS gần nhất "+String.format(Locale.ROOT,"%.1f",next.get(next.size()-1).data.tps));
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density=getResources().getDisplayMetrics().density;
        float left=30*density, right=getWidth()-8*density, top=15*density, bottom=getHeight()-20*density;
        paint.setTextSize(11*density); paint.setStrokeWidth(density); paint.setStyle(Paint.Style.FILL);
        for (int i=0;i<=2;i++) {
            float y=top+(bottom-top)*i/2;
            paint.setColor(0xff32333e); canvas.drawLine(left,y,right,y,paint);
            paint.setColor(0xffa1a4b6); canvas.drawText(Integer.toString(20-i*10),0,y+4*density,paint);
        }
        if (points.isEmpty()) {
            paint.setColor(0xffa1a4b6); canvas.drawText("Chờ dữ liệu Paper",left+8*density,(top+bottom)/2,paint); return;
        }
        Path line=new Path();
        for (int i=0;i<points.size();i++) {
            float x=left+(right-left)*i/Math.max(1,points.size()-1);
            float y=bottom-(float)(points.get(i).data.tps/20)*(bottom-top);
            if (i==0) line.moveTo(x,y); else line.lineTo(x,y);
        }
        Path area=new Path(line); area.lineTo(right,bottom); area.lineTo(left,bottom); area.close();
        paint.setColor(0x2059d6b0); canvas.drawPath(area,paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2*density); paint.setColor(0xff59d6b0);
        canvas.drawPath(line,paint); paint.setStyle(Paint.Style.FILL);
        int index=selection>=0?selection:points.size()-1;
        float x=left+(right-left)*index/Math.max(1,points.size()-1);
        float y=bottom-(float)(points.get(index).data.tps/20)*(bottom-top);
        canvas.drawCircle(x,y,4*density,paint);
    }
    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        if (event.getAction()==MotionEvent.ACTION_UP && !points.isEmpty()) {
            float density=getResources().getDisplayMetrics().density;
            float fraction=(event.getX()-30*density)/Math.max(1,getWidth()-38*density);
            selection=Math.max(0,Math.min(points.size()-1,Math.round(fraction*(points.size()-1))));
            MetricHistory.Point point=points.get(selection); selected.accept(point);
            setContentDescription("Mẫu đã chọn. TPS "+String.format(Locale.ROOT,"%.1f",point.data.tps));
            invalidate(); performClick(); return true;
        }
        return super.onTouchEvent(event);
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
