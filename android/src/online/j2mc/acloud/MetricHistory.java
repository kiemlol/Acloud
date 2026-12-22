package online.j2mc.acloud;

import java.util.*;

/** Bounded snapshots, recorded by the service even while the activity is paused. */
final class MetricHistory {
    static final int LIMIT=60;
    static final class Point {
        final long time;
        final Readings data;
        Point(long time,Readings data) { this.time=time; this.data=data; }
    }
    private final ArrayDeque<Point> points=new ArrayDeque<>();
    synchronized void add(long time,Readings data) {
        if (data==null || !points.isEmpty() && time<=points.getLast().time) return;
        if (points.size()==LIMIT) points.removeFirst();
        points.addLast(new Point(time,data));
    }
    synchronized List<Point> snapshot() { return new ArrayList<>(points); }
    synchronized void clear() { points.clear(); }
}
