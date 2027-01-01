package io.github.khys.highwaynavi;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;

import java.util.ArrayList;
import java.util.List;

/**
 * Car-side point list for one sample route: points still ahead of the
 * current position, nearest first, with approximate route-along
 * remaining distance. ListTemplate only — the earlier
 * PlaceListMapTemplate showed the selected SA/PA on a map pane, which
 * the user found useless while driving (2026-12-26 DHU check).
 *
 * The set of displayed points is fixed when the screen opens; a timer
 * refreshes only the distance values (distance-only updates do not
 * consume the 5-step task limit, row roll-up would). Reopening the
 * screen re-estimates progress and drops passed points.
 *
 * Without a usable position (no permission, no fix, or far off the
 * selected route) it falls back to plain route order with
 * straight-line distances, and says so in the first row.
 *
 * No action strip: the old 記録 button was prototype clutter (removed
 * 2026-12-27); paging is list-end rows. Rows carry a kind icon and the
 * remaining distance in the title (DHU look-and-feel fix 2026-12-27).
 * Tapping a row opens PointDetailScreen (facility detail) only; the
 * old destination handoff to a navigation app was removed 2027-01-01
 * (it overwrote the final destination).
 */
public final class RouteScreen extends Screen {
    private static final long REFRESH_MS = 15_000;

    private final SampleRoutes.Route route;
    private final int page;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            invalidate();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    /** Points fixed at first template build; null until then. */
    private List<SampleRoutes.Point> displayPoints;
    /** True when progress estimation succeeded at first build. */
    private boolean progressMode;

    public RouteScreen(CarContext carContext, SampleRoutes.Route route, int page) {
        super(carContext);
        this.route = route;
        this.page = page;
        DiagLog.observeScreen(this, "RouteScreen(route=" + route.id
                + ", page=" + page + ")");
        getLifecycle().addObserver((LifecycleEventObserver) (owner, event) -> {
            if (event == Lifecycle.Event.ON_RESUME) {
                handler.removeCallbacks(refresh);
                handler.postDelayed(refresh, REFRESH_MS);
            } else if (event == Lifecycle.Event.ON_PAUSE
                    || event == Lifecycle.Event.ON_DESTROY) {
                handler.removeCallbacks(refresh);
            }
        });
    }

    @Override
    public Template onGetTemplate() {
        CarContext context = getCarContext();
        Location here = lastKnownLocation(context);
        if (displayPoints == null) {
            fixDisplayPoints(here);
        }
        int limit = contentLimit(context);
        // Reserve rows: guidance row on page 1, paging rows at list end.
        int capacity = Math.max(1, limit - 2);
        int pageCount = Math.max(1,
                (displayPoints.size() + capacity - 1) / capacity);
        int safePage = Math.min(page, pageCount - 1);
        int from = safePage * capacity;
        int to = Math.min(from + capacity, displayPoints.size());

        ItemList.Builder list = new ItemList.Builder();
        if (safePage == 0 && !progressMode) {
            list.addItem(guidanceRow(here));
        }
        for (int i = from; i < to; i++) {
            list.addItem(pointRow(here, displayPoints.get(i)));
        }
        if (displayPoints.isEmpty()) {
            list.addItem(new Row.Builder()
                    .setTitle("この先の地点はありません")
                    .addText("ルートの終点を通り過ぎた可能性があります")
                    .build());
        }
        if (safePage + 1 == pageCount && !displayPoints.isEmpty()) {
            list.addItem(new Row.Builder()
                    .setTitle("施設表示は登録がある分のみ")
                    .addText("表示なし≠施設なし。タップで詳細")
                    .build());
        }
        if (safePage > 0) {
            list.addItem(new Row.Builder()
                    .setTitle("前へ（" + (safePage + 1) + "/" + pageCount + "）")
                    .setOnClickListener(() -> {
                        DiagLog.log(context, "car",
                                "RouteScreen paging 前へ from page=" + safePage);
                        getScreenManager().pop();
                    })
                    .build());
        }
        if (safePage + 1 < pageCount) {
            list.addItem(new Row.Builder()
                    .setTitle("次へ（" + (safePage + 1) + "/" + pageCount + "）")
                    .setOnClickListener(() -> {
                        DiagLog.log(context, "car",
                                "RouteScreen paging 次へ from page=" + safePage);
                        getScreenManager().push(
                                new RouteScreen(context, route, safePage + 1));
                    })
                    .build());
        }

        DiagLog.log(context, "car", "RouteScreen template=ListTemplate"
                + " route=" + route.id
                + " rows=" + (to - from) + "/" + displayPoints.size()
                + " page=" + (safePage + 1) + "/" + pageCount
                + " limit=" + limit + " progressMode=" + progressMode
                + " location=" + locationText(here));

        return new ListTemplate.Builder()
                .setTitle(route.routeLine)
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build())
                .build();
    }

    /** Decide once which points this screen shows (no auto roll-up). */
    private void fixDisplayPoints(Location here) {
        RouteProgress.Estimate estimate = here == null ? null
                : RouteProgress.estimate(route,
                        here.getLatitude(), here.getLongitude());
        if (estimate != null) {
            progressMode = true;
            displayPoints = new ArrayList<>();
            for (RouteProgress.Ahead a : estimate.ahead) {
                displayPoints.add(a.point);
            }
            DiagLog.log(getCarContext(), "car",
                    "RouteScreen progress ahead=" + displayPoints.size()
                            + "/" + route.points.size()
                            + " lateralM=" + Math.round(estimate.lateralMeters));
        } else {
            progressMode = false;
            displayPoints = route.points;
            DiagLog.log(getCarContext(), "car",
                    "RouteScreen progress fallback location="
                            + locationText(here));
        }
    }

    /** Fallback-only status row; route line already sits in the header. */
    private Row guidanceRow(Location here) {
        String status = here == null
                ? "現在地が取れないためルート順に全地点を表示"
                : "選択ルートから離れているためルート順に全地点を表示";
        return new Row.Builder()
                .setTitle(status)
                .addText("距離は現在地からの直線距離です")
                .build();
    }

    private Row pointRow(Location here, SampleRoutes.Point point) {
        Double remaining = remainingMeters(here, point);
        Row.Builder row = new Row.Builder()
                .setTitle(SampleRoutes.carTitle(point, remaining, progressMode))
                .setImage(kindIcon(point.kind))
                .addText(point.kindAndRoute())
                .setOnClickListener(() -> openDetail(point, remaining));
        String facilities = Facilities.topLabelFor(point, 4);
        if (facilities != null) {
            row.addText(facilities);
        }
        return row.build();
    }

    /** Kind icon generated by tools/make-row-icons.py. */
    private CarIcon kindIcon(String kind) {
        int resId;
        switch (kind) {
            case "SA": resId = R.drawable.ic_row_sa; break;
            case "PA": resId = R.drawable.ic_row_pa; break;
            case "JCT": resId = R.drawable.ic_row_jct; break;
            default: resId = R.drawable.ic_row_ic; break;
        }
        return new CarIcon.Builder(
                IconCompat.createWithResource(getCarContext(), resId)).build();
    }

    /**
     * Route-along remaining distance in progress mode (recomputed from
     * the latest fix, clamped at 0 for points just passed), otherwise
     * straight-line distance; null without a position.
     */
    private Double remainingMeters(Location here, SampleRoutes.Point point) {
        if (here == null) {
            return null;
        }
        if (progressMode) {
            RouteProgress.Estimate estimate = RouteProgress.estimate(route,
                    here.getLatitude(), here.getLongitude());
            if (estimate != null) {
                for (RouteProgress.Ahead a : estimate.ahead) {
                    if (a.point == point) {
                        return a.remainingMeters;
                    }
                }
                return 0.0;
            }
        }
        return SampleRoutes.distanceMeters(here.getLatitude(),
                here.getLongitude(), point.lat, point.lon);
    }

    private void openDetail(SampleRoutes.Point point, Double remaining) {
        CarContext context = getCarContext();
        DiagLog.log(context, "car", "RouteScreen row tap name=" + point.name
                + " kind=" + point.kind + " route=" + route.id + " page=" + page);
        String distanceLabel = null;
        if (remaining != null) {
            distanceLabel = progressMode
                    ? "あと" + SampleRoutes.formatDistance(remaining)
                            .replace("約", "")
                    : "現在地から直線で"
                            + SampleRoutes.formatDistance(remaining);
        }
        getScreenManager().push(
                new PointDetailScreen(context, point, distanceLabel));
    }

    /** Provider / age / accuracy only; coordinates stay out of the log. */
    private static String locationText(Location here) {
        if (here == null) {
            return "none";
        }
        long ageSec = Math.max(0, (System.currentTimeMillis() - here.getTime()) / 1000);
        return "provider=" + here.getProvider() + " ageSec=" + ageSec
                + " accuracyM=" + (here.hasAccuracy()
                ? String.valueOf(Math.round(here.getAccuracy())) : "?");
    }

    private int contentLimit(CarContext context) {
        try {
            int limit = context.getCarService(ConstraintManager.class)
                    .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
            if (limit > 0) {
                return limit;
            }
        } catch (RuntimeException ignored) {
        }
        return 6;
    }


    private static Location lastKnownLocation(Context context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager lm =
                (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            return null;
        }
        Location best = null;
        for (String provider : new String[]{
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER}) {
            try {
                Location loc = lm.getLastKnownLocation(provider);
                if (loc != null && (best == null || loc.getTime() > best.getTime())) {
                    best = loc;
                }
            } catch (RuntimeException ignored) {
            }
        }
        return best;
    }
}
