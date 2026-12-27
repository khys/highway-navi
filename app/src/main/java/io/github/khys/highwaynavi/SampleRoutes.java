package io.github.khys.highwaynavi;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Built-in sample routes for the v0.1 prototype. Point coordinates are
 * real OpenStreetMap positions fetched 2026-12-14 via the Nominatim
 * search API (OSM object ids noted per point); SA/PA use the 下り
 * (outbound) facility. 大泉JCT has no junction node in OSM yet, so its
 * position is the centroid of the OSM way named 大泉JCT（建設中）
 * (way 760909515) and may be a few hundred metres off.
 * © OpenStreetMap contributors, ODbL.
 */
public final class SampleRoutes {
    private SampleRoutes() {
    }

    public static final class Point {
        public final String name;
        /** SA / PA / JCT / IC */
        public final String kind;
        /** Route this point sits on / transfers to, e.g. "C2中央環状線". */
        public final String routeName;
        public final double lat;
        public final double lon;

        Point(String name, String kind, String routeName, double lat, double lon) {
            this.name = name;
            this.kind = kind;
            this.routeName = routeName;
            this.lat = lat;
            this.lon = lon;
        }

        /** "JCT · C2中央環状線" style subtitle fragment. */
        public String kindAndRoute() {
            return kind + " · " + routeName;
        }
    }

    public static final class Route {
        public final String id;
        public final String title;
        /** Route-name sequence, e.g. "湾岸線 → C2 → 5号線 → 外環 → 関越道". */
        public final String routeLine;
        public final List<Point> points;

        Route(String id, String title, String routeLine, List<Point> points) {
            this.id = id;
            this.title = title;
            this.routeLine = routeLine;
            this.points = points;
        }
    }

    public static final Route SHUTO_KANETSU = new Route(
            "shuto-kanetsu",
            "首都高C2→関越道",
            "湾岸線 → C2中央環状線 → 5号池袋線 → 外環 → 関越道",
            Arrays.asList(
                    // node 3387909450
                    new Point("大井JCT", "JCT", "湾岸線→C2", 35.6090956, 139.7528699),
                    // node 3387909708
                    new Point("大橋JCT", "JCT", "C2中央環状線", 35.6500324, 139.6905701),
                    // node 308925199
                    new Point("西新宿JCT", "JCT", "C2中央環状線", 35.6889467, 139.6823751),
                    // node 263987949
                    new Point("熊野町JCT", "JCT", "C2→5号池袋線", 35.7426640, 139.7078730),
                    // node 252174163
                    new Point("美女木JCT", "JCT", "5号線→外環", 35.8201791, 139.6377873),
                    // way 760909515 centroid (no junction node in OSM)
                    new Point("大泉JCT", "JCT", "外環→関越道", 35.7520598, 139.5979802),
                    // way 254969270 三芳PA (下り)
                    new Point("三芳PA（下り）", "PA", "関越道", 35.8419270, 139.5023164),
                    // node 252179511 高坂ＳＡ（下り）
                    new Point("高坂SA（下り）", "SA", "関越道", 35.9831736, 139.3809151)));

    public static final Route TOMEI = new Route(
            "tomei",
            "東名→新東名",
            "東名 → 新東名",
            Arrays.asList(
                    // node 252681869
                    new Point("東京IC", "IC", "東名", 35.6286736, 139.6152536),
                    // way 285333484 海老名SA (下り)
                    new Point("海老名SA（下り）", "SA", "東名", 35.4315825, 139.4014876),
                    // way 452264793 中井PA (下り)
                    new Point("中井PA（下り）", "PA", "東名", 35.3428601, 139.2035182),
                    // way 1044777743 足柄SA (下り)
                    new Point("足柄SA（下り）", "SA", "東名", 35.3135011, 138.9679834),
                    // node 3827348278
                    new Point("御殿場JCT", "JCT", "東名→新東名", 35.2703360, 138.9159506),
                    // way 677653496 駿河湾沼津SA (下り)
                    new Point("駿河湾沼津SA（下り）", "SA", "新東名", 35.1520659, 138.8108197)));

    public static final List<Route> ALL = Arrays.asList(SHUTO_KANETSU, TOMEI);

    public static Route byId(String id) {
        for (Route route : ALL) {
            if (route.id.equals(id)) {
                return route;
            }
        }
        return ALL.get(0);
    }

    /** Straight-line distance in metres (haversine). */
    public static double distanceMeters(double lat1, double lon1,
                                        double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.sqrt(a));
    }

    /** "約12.3km" / "約800m" for phone-side display. */
    public static String formatDistance(double meters) {
        if (meters < 1000) {
            return String.format(Locale.JAPAN, "約%dm", Math.round(meters / 10.0) * 10);
        }
        return String.format(Locale.JAPAN, "約%.1fkm", meters / 1000.0);
    }

    /**
     * Car-list row title with the remaining distance in the title
     * itself (the distance buried in the subtitle was hard to pick out
     * while driving, DHU check 2026-12-27). In fallback mode the
     * distance is straight-line and says so, so it is not mistaken for
     * route-along remaining distance.
     */
    public static String carTitle(Point point, Double remainingMeters,
                                  boolean progressMode) {
        if (remainingMeters == null) {
            return point.name;
        }
        if (progressMode) {
            return point.name + "　あと" + formatDistance(remainingMeters)
                    .replace("約", "");
        }
        return point.name + "　直線で" + formatDistance(remainingMeters);
    }

    /** "地点8件（SA/PA 2件）" style summary for the route picker. */
    public static String routeSummary(Route route) {
        int restStops = 0;
        for (Point p : route.points) {
            if (p.kind.equals("SA") || p.kind.equals("PA")) {
                restStops++;
            }
        }
        return "地点" + route.points.size() + "件（SA/PA " + restStops + "件）";
    }
}
