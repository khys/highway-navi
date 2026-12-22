import io.github.khys.highwaynavi.DiagLog;
import io.github.khys.highwaynavi.NaviLauncher;
import io.github.khys.highwaynavi.ReportSender;
import io.github.khys.highwaynavi.SampleRoutes;

/** Plain-JVM logic tests (no JUnit in this manual-build setup). */
public final class HighwayNaviLogicTest {
    private static int passed = 0;

    private static void check(boolean cond, String label) {
        if (!cond) {
            throw new AssertionError("FAILED: " + label);
        }
        passed++;
    }

    public static void main(String[] args) {
        // Sample routes are well-formed.
        check(SampleRoutes.ALL.size() == 2, "two sample routes");
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            check(!route.points.isEmpty(), route.id + " has points");
            check(route.routeLine.contains("→"), route.id + " routeLine has sequence");
            for (SampleRoutes.Point p : route.points) {
                check(p.lat > 30 && p.lat < 46 && p.lon > 129 && p.lon < 146,
                        p.name + " coords in Japan");
                check(p.kind.equals("SA") || p.kind.equals("PA")
                        || p.kind.equals("JCT") || p.kind.equals("IC"),
                        p.name + " kind valid");
            }
        }
        check(SampleRoutes.byId("tomei") == SampleRoutes.TOMEI, "byId tomei");
        check(SampleRoutes.byId("unknown") == SampleRoutes.ALL.get(0),
                "byId falls back to first");

        // Distances: 大井JCT -> 高坂SA is roughly 55km straight-line.
        SampleRoutes.Point oi = SampleRoutes.SHUTO_KANETSU.points.get(0);
        SampleRoutes.Point takasaka = SampleRoutes.SHUTO_KANETSU.points.get(
                SampleRoutes.SHUTO_KANETSU.points.size() - 1);
        double d = SampleRoutes.distanceMeters(oi.lat, oi.lon,
                takasaka.lat, takasaka.lon);
        check(d > 45000 && d < 65000, "Oi->Takasaka distance sane: " + d);
        check(SampleRoutes.distanceMeters(oi.lat, oi.lon, oi.lat, oi.lon) == 0,
                "zero distance");
        check(SampleRoutes.formatDistance(850).equals("約850m"), "format m");
        check(SampleRoutes.formatDistance(12345).equals("約12.3km"), "format km");

        // Handoff URIs carry coordinates and an encoded name.
        String geo = NaviLauncher.buildGeoUri(takasaka);
        check(geo.startsWith("geo:35.983174,139.380915?q=35.983174,139.380915("),
                "geo uri shape: " + geo);
        check(!geo.contains("高坂"), "geo uri name encoded");
        String url = NaviLauncher.buildUrl(takasaka);
        check(url.startsWith("yjcarnavi://navi/select?lat=35.983174&lon=139.380915&name="),
                "yahoo url shape: " + url);

        // Log trimming keeps the tail at a line boundary.
        String trimmed = DiagLog.trimToLimit("a\nb\nc\nd\n", 4);
        check(trimmed.equals("c\nd\n") || trimmed.equals("d\n"),
                "trim keeps tail lines: [" + trimmed + "]");
        check(DiagLog.trimToLimit("short", 100).equals("short"), "trim no-op");

        // Report payload shape.
        String payload = ReportSender.buildPayload(
                "io.github.khys.highwaynavi", "高速SA・JCTナビ", "0.5", 5,
                "manual", "uid123", "body", 0L);
        check(payload.contains("\"kind\":{\"stringValue\":\"manual\"}"),
                "report payload kind");
        check(payload.contains(
                "\"expireAt\":{\"timestampValue\":\"1970-01-31T00:00:00.000Z\"}"),
                "report payload expireAt");
        check(ReportSender.configured(), "report configured");

        System.out.println("OK " + passed + " checks passed");
    }
}
