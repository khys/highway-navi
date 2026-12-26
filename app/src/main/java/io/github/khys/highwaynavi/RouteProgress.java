package io.github.khys.highwaynavi;

import java.util.ArrayList;
import java.util.List;

/**
 * Estimates progress along a sample route from the current position.
 *
 * The route is a polyline through the sample points (not the real road
 * geometry), so distances are approximate: segment lengths are
 * straight-line distances between consecutive points, and the current
 * position is projected onto the nearest segment. Points whose
 * cumulative distance is behind the projection are treated as passed.
 *
 * If the position is far from every segment (off-route, wrong route
 * selected, or before the start), {@link #estimate} returns null and
 * the caller falls back to plain route order.
 */
public final class RouteProgress {
    private RouteProgress() {
    }

    /** Max lateral distance from the route polyline to trust progress. */
    public static final double MAX_LATERAL_METERS = 3000.0;
    /** A point this far behind the projection still counts as ahead. */
    public static final double PASSED_MARGIN_METERS = 300.0;

    public static final class Ahead {
        public final SampleRoutes.Point point;
        /** Route-along remaining distance in metres (approximate). */
        public final double remainingMeters;

        Ahead(SampleRoutes.Point point, double remainingMeters) {
            this.point = point;
            this.remainingMeters = remainingMeters;
        }
    }

    public static final class Estimate {
        /** Points still ahead, nearest first. May be empty (route done). */
        public final List<Ahead> ahead;
        /** Lateral distance from the route polyline in metres. */
        public final double lateralMeters;

        Estimate(List<Ahead> ahead, double lateralMeters) {
            this.ahead = ahead;
            this.lateralMeters = lateralMeters;
        }
    }

    /** Cumulative straight-line distance of each point from route start. */
    public static double[] cumulativeMeters(SampleRoutes.Route route) {
        double[] cum = new double[route.points.size()];
        for (int i = 1; i < cum.length; i++) {
            SampleRoutes.Point a = route.points.get(i - 1);
            SampleRoutes.Point b = route.points.get(i);
            cum[i] = cum[i - 1]
                    + SampleRoutes.distanceMeters(a.lat, a.lon, b.lat, b.lon);
        }
        return cum;
    }

    /**
     * Project (lat, lon) onto the route polyline. Returns null when the
     * position is more than {@link #MAX_LATERAL_METERS} from the route.
     */
    public static Estimate estimate(SampleRoutes.Route route,
                                    double lat, double lon) {
        double[] cum = cumulativeMeters(route);
        double bestLateral = Double.MAX_VALUE;
        double bestProgress = 0;
        for (int i = 1; i < route.points.size(); i++) {
            SampleRoutes.Point a = route.points.get(i - 1);
            SampleRoutes.Point b = route.points.get(i);
            double[] proj = projectOnSegment(lat, lon, a, b);
            if (proj[1] < bestLateral) {
                bestLateral = proj[1];
                bestProgress = cum[i - 1] + proj[0] * (cum[i] - cum[i - 1]);
            }
        }
        if (bestLateral > MAX_LATERAL_METERS) {
            return null;
        }
        List<Ahead> ahead = new ArrayList<>();
        for (int i = 0; i < route.points.size(); i++) {
            if (cum[i] >= bestProgress - PASSED_MARGIN_METERS) {
                ahead.add(new Ahead(route.points.get(i),
                        Math.max(0, cum[i] - bestProgress)));
            }
        }
        return new Estimate(ahead, bestLateral);
    }

    /**
     * Returns {t, lateralMeters}: t in [0,1] along segment a→b for the
     * closest point, using a local equirectangular approximation.
     */
    private static double[] projectOnSegment(double lat, double lon,
                                             SampleRoutes.Point a,
                                             SampleRoutes.Point b) {
        double kx = 111320.0 * Math.cos(Math.toRadians(lat));
        double ky = 110540.0;
        double ax = (a.lon - lon) * kx;
        double ay = (a.lat - lat) * ky;
        double bx = (b.lon - lon) * kx;
        double by = (b.lat - lat) * ky;
        double dx = bx - ax;
        double dy = by - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : -(ax * dx + ay * dy) / len2;
        t = Math.max(0, Math.min(1, t));
        double px = ax + t * dx;
        double py = ay + t * dy;
        return new double[]{t, Math.hypot(px, py)};
    }
}
