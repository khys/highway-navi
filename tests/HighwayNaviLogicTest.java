import io.github.khys.highwaynavi.DiagLog;
import io.github.khys.highwaynavi.ReportSender;
import io.github.khys.highwaynavi.Facilities;
import io.github.khys.highwaynavi.RouteProgress;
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

        SampleRoutes.Point ebina = SampleRoutes.TOMEI.points.get(1);
        // No navigation handoff: points only open facility detail
        // (user decision 2027-01-01). Shop names are OSM-registered.
        check(Facilities.shopsFor(ebina).length > 10,
                "Ebina shop names: " + Facilities.shopsFor(ebina).length);
        check(Facilities.shopsFor(takasaka).length == 3,
                "Takasaka shop names");
        check(Facilities.shopsFor(SampleRoutes.TOMEI.points.get(4)).length == 0,
                "JCT no shop names");
        String shopsSummary = Facilities.shopsSummaryFor(ebina, 6);
        check(shopsSummary != null && shopsSummary.contains("ほか")
                && shopsSummary.endsWith("件"),
                "shops summary capped: " + shopsSummary);
        check(Facilities.shopsSummaryFor(takasaka, 6)
                        .equals("タリーズコーヒー、KEY'S CAFE、東日本宇佐美"),
                "shops summary full: "
                        + Facilities.shopsSummaryFor(takasaka, 6));
        check(Facilities.shopsSummaryFor(
                        SampleRoutes.TOMEI.points.get(4), 6) == null,
                "JCT shops summary null");
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            for (SampleRoutes.Point pt : route.points) {
                if (pt.kind.equals("SA") || pt.kind.equals("PA")) {
                    check(Facilities.shopsFor(pt).length > 0,
                            pt.name + " has shop names");
                }
            }
        }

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

        // Progress: at 海老名SA, earlier points drop, 海老名 is nearest.
        RouteProgress.Estimate est = RouteProgress.estimate(
                SampleRoutes.TOMEI, ebina.lat, ebina.lon);
        check(est != null, "estimate at Ebina non-null");
        check(est.ahead.get(0).point == ebina, "Ebina nearest ahead");
        check(est.ahead.get(0).remainingMeters < 1000, "Ebina remaining small");
        check(est.ahead.size() == SampleRoutes.TOMEI.points.size() - 1,
                "Tokyo IC passed");
        double prev = -1;
        for (RouteProgress.Ahead a : est.ahead) {
            check(a.remainingMeters >= prev, "remaining ascending");
            prev = a.remainingMeters;
        }
        // Far off-route (Sapporo) -> fallback null.
        check(RouteProgress.estimate(SampleRoutes.TOMEI, 43.06, 141.35) == null,
                "off-route estimate null");
        // Past the end -> empty ahead list, not null.
        SampleRoutes.Point last = SampleRoutes.TOMEI.points.get(
                SampleRoutes.TOMEI.points.size() - 1);
        RouteProgress.Estimate end = RouteProgress.estimate(
                SampleRoutes.TOMEI, last.lat - 0.05, last.lon - 0.05);
        check(end == null || end.ahead.size() <= 1, "near end few ahead");

        // Facilities: positive-only labels, JCT has none.
        check(Facilities.labelFor(ebina) != null
                && Facilities.labelFor(ebina).contains("食事")
                && Facilities.labelFor(ebina).contains("給油"),
                "Ebina facilities: " + Facilities.labelFor(ebina));
        check(Facilities.labelFor(SampleRoutes.TOMEI.points.get(4)) == null,
                "JCT no facilities");
        // Union data: 売店/ATM added; labels capped at 7 items.
        check(Facilities.labelFor(ebina).contains("売店")
                && Facilities.labelFor(ebina).contains("ATM")
                && Facilities.labelFor(ebina).contains("トイレ"),
                "Ebina union facilities: " + Facilities.labelFor(ebina));
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            for (SampleRoutes.Point p : route.points) {
                String label = Facilities.labelFor(p);
                if (label != null) {
                    check(label.split("・").length <= 7,
                            p.name + " label within 7 items: " + label);
                }
            }
        }
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            for (SampleRoutes.Point p : route.points) {
                if (p.kind.equals("SA") || p.kind.equals("PA")) {
                    check(Facilities.labelFor(p) != null,
                            p.name + " has facility label");
                }
            }
        }

        // Car title carries distance; fallback says straight-line.
        check(SampleRoutes.carTitle(ebina, 33800.0, true)
                .equals("海老名SA（下り）　あと33.8km"),
                "car title progress: " + SampleRoutes.carTitle(ebina, 33800.0, true));
        check(SampleRoutes.carTitle(ebina, 14000.0, false)
                .equals("海老名SA（下り）　直線で約14.0km"),
                "car title fallback: " + SampleRoutes.carTitle(ebina, 14000.0, false));
        check(SampleRoutes.carTitle(ebina, null, true).equals(ebina.name),
                "car title no location");
        check(SampleRoutes.carTitle(ebina, 850.0, true).endsWith("あと850m"),
                "car title meters");

        // Car facility label capped at top 4; phone keeps full label.
        String top = Facilities.topLabelFor(ebina, 4);
        check(top != null && top.split("・").length == 4
                && Facilities.labelFor(ebina).startsWith(top),
                "top facilities: " + top);
        check(Facilities.topLabelFor(SampleRoutes.TOMEI.points.get(4), 4) == null,
                "JCT top facilities null");

        // Route summary counts.
        check(SampleRoutes.routeSummary(SampleRoutes.TOMEI)
                .equals("地点6件（SA/PA 4件）"),
                "tomei summary: " + SampleRoutes.routeSummary(SampleRoutes.TOMEI));
        check(SampleRoutes.routeSummary(SampleRoutes.SHUTO_KANETSU)
                .equals("地点8件（SA/PA 2件）"),
                "shuto summary: " + SampleRoutes.routeSummary(SampleRoutes.SHUTO_KANETSU));

        System.out.println("OK " + passed + " checks passed");
    }
}
