package io.github.khys.highwaynavi;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.Distance;
import androidx.car.app.model.DistanceSpan;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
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
 * Action strip holds at most one custom-title action (Car App Library
 * limit; two crashed よく行く店ナビ v0.12 in DHU). Paging is therefore
 * list-end rows, like fav v0.13.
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
        if (safePage == 0) {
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
                .setActionStrip(new ActionStrip.Builder()
                        .addAction(new Action.Builder()
                                .setTitle("記録")
                                .setOnClickListener(() -> CarToast.makeText(
                                        context,
                                        DiagLog.recordMarker(context,
                                                "RouteScreen(route=" + route.id
                                                        + ",page=" + safePage + ")",
                                                ConstraintManager
                                                        .CONTENT_LIMIT_TYPE_LIST),
                                        CarToast.LENGTH_LONG).show())
                                .build())
                        .build())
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

    private Row guidanceRow(Location here) {
        String status;
        if (progressMode) {
            status = "現在地から先の地点（距離は概算）";
        } else if (here == null) {
            status = "現在地が取れないためルート順に全地点を表示";
        } else {
            status = "選択ルートから離れているためルート順に全地点を表示";
        }
        return new Row.Builder()
                .setTitle("路線：" + route.routeLine)
                .addText(status)
                .addText("施設表示は登録がある分のみ（表示なし≠施設なし）")
                .setOnClickListener(() -> DiagLog.log(getCarContext(), "car",
                        "RouteScreen guidance row tap route=" + route.id))
                .build();
    }

    private Row pointRow(Location here, SampleRoutes.Point point) {
        Row.Builder row = new Row.Builder()
                .setTitle(point.name)
                .setOnClickListener(() -> openInNavi(point));
        StringBuilder suffix = new StringBuilder(point.kindAndRoute());
        String facilities = Facilities.labelFor(point);
        if (facilities != null) {
            suffix.append(" · ").append(facilities);
        }
        Double remaining = remainingMeters(here, point);
        if (remaining != null) {
            SpannableStringBuilder text = new SpannableStringBuilder();
            text.append("あと ");
            text.append(" ", DistanceSpan.create(distanceOf(remaining)),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.append(" · ").append(suffix);
            row.addText(text);
        } else {
            row.addText(suffix.toString());
        }
        return row.build();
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

    private void openInNavi(SampleRoutes.Point point) {
        CarContext context = getCarContext();
        DiagLog.log(context, "car", "RouteScreen row tap name=" + point.name
                + " kind=" + point.kind + " route=" + route.id + " page=" + page);
        String error = NaviLauncher.launchCar(context, point);
        if (error != null) {
            CarToast.makeText(context, error, CarToast.LENGTH_LONG).show();
        } else {
            CarToast.makeText(context, "ナビを開きます: " + point.name,
                    CarToast.LENGTH_SHORT).show();
        }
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

    private static Distance distanceOf(double meters) {
        if (meters < 1000) {
            return Distance.create(Math.round(meters / 10.0) * 10.0,
                    Distance.UNIT_METERS);
        }
        return Distance.create(meters / 1000.0, Distance.UNIT_KILOMETERS_P1);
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
