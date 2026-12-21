package online.j2mc.acloud;

public class ReadingsTest {
    public static void main(String[] args) {
        for (String bad : new String[]{"", "Done (10s)", "@acloud-metrics 12 -1 4",
                 "@acloud-metrics 1 2 NaN", "@acloud-metrics 1 3", "chat @acloud-metrics 0 2 4",
                 "@acloud-metrics nope 0 9", "@acloud-metrics -10 0 12"}) {
            if (Readings.parse(bad)!=null) throw new AssertionError(bad);
        }
        Readings data=Readings.parse("@acloud-metrics 224 3 20.01");
        if (data.heap!=224 || data.players!=3 || data.tps!=20) throw new AssertionError();
        System.out.println("Paper readings and invalid input OK");
    }
}
