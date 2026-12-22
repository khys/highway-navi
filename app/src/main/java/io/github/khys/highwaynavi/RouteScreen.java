package io.github.khys.highwaynavi;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarLocation;
import androidx.car.app.model.Distance;
import androidx.car.app.model.DistanceSpan;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Metadata;
import androidx.car.app.model.Place;
import androidx.car.app.model.PlaceListMapTemplate;
import androidx.car.app.model.PlaceMarker;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import java.util.List;

/**
 * Car-side point list for one sample route, in route order.
 *
 * The route-name sequence (e.g. 湾岸線 → C2 → 5号線 → 外環 → 関越道) has
 * no dedicated slot in PlaceListMapTemplate/ListTemplate, so it is
 * shown two ways for the real-car check: as the first row of page 1
 * (title 路線：…, carrying the first point's place/distance so the map
 * template accepts it) and in the template title. Which of these
 * survives truncation on the head unit is part of what we verify.
 *
 * With location permission this is a PlaceListMapTemplate; without it,
 * rows cannot carry the required distance span, so it falls back to a
 * plain ListTemplate.
 */
public final class RouteScreen extends Screen {
    private final SampleRoutes.Route route;
    private final int page;

    public RouteScreen(CarContext carContext, SampleRoutes.Route route, int page) {
        super(carContext);
        this.route = route;
        this.page = page;
        DiagLog.observeScreen(this, "RouteScreen(route=" + route.id
                + ", page=" + page + ")");
    }

    @Override
    public Template onGetTemplate() {
        CarContext context = getCarContext();
        List<SampleRoutes.Point> points = route.points;
        Location here = lastKnownLocation(context);
        boolean mapMode = here != null;
        int limit = contentLimit(context, mapMode);
        // Page 1 spends one row on the route-name guidance row.
        int firstPageCapacity = Math.max(1, limit - 1);
        int pageCount = points.size() <= firstPageCapacity ? 1
                : 1 + (points.size() - firstPageCapacity + limit - 1) / limit;
        int safePage = Math.min(page, pageCount - 1);
        int from = safePage == 0 ? 0
                : firstPageCapacity + (safePage - 1) * limit;
        int to = Math.min(from + (safePage == 0 ? firstPageCapacity : limit),
                points.size());

        ItemList.Builder list = new ItemList.Builder();
        if (safePage == 0) {
            list.addItem(guidanceRow(context, here, mapMode));
        }
        for (int i = from; i < to; i++) {
            list.addItem(pointRow(context, here, mapMode, points.get(i), i - from + 1));
        }

        String title = route.routeLine;
        ActionStrip strip = pagingStrip(safePage, pageCount, mapMode);
        DiagLog.log(context, "car", "RouteScreen template="
                + (mapMode ? "PlaceListMapTemplate" : "ListTemplate")
                + " route=" + route.id
                + " rows=" + (to - from) + "/" + points.size()
                + " page=" + (safePage + 1) + "/" + pageCount
                + " limit=" + limit + " mapMode=" + mapMode
                + " titleLen=" + title.length()
                + " location=" + locationText(here));

        if (mapMode) {
            PlaceListMapTemplate.Builder builder = new PlaceListMapTemplate.Builder()
                    .setTitle(title)
                    .setHeaderAction(Action.BACK)
                    .setItemList(list.build())
                    .setCurrentLocationEnabled(context.checkSelfPermission(
                            Manifest.permission.ACCESS_FINE_LOCATION)
                            == PackageManager.PERMISSION_GRANTED)
                    .setAnchor(new Place.Builder(
                            CarLocation.create(here.getLatitude(), here.getLongitude()))
                            .build())
                    .setOnContentRefreshListener(() -> {
                        DiagLog.log(context, "car",
                                "RouteScreen onContentRefresh page=" + page);
                        invalidate();
                    });
            if (strip != null) {
                builder.setActionStrip(strip);
            }
            return builder.build();
        }
        ListTemplate.Builder builder = new ListTemplate.Builder()
                .setTitle(title)
                .setHeaderAction(Action.BACK)
                .setSingleList(list.build());
        if (strip != null) {
            builder.setActionStrip(strip);
        }
        return builder.build();
    }

    private Row guidanceRow(CarContext context, Location here, boolean mapMode) {
        SampleRoutes.Point first = route.points.get(0);
        Row.Builder row = new Row.Builder()
                .setTitle("路線：" + route.routeLine)
                .setOnClickListener(() -> DiagLog.log(context, "car",
                        "RouteScreen guidance row tap route=" + route.id));
        if (mapMode) {
            row.addText(distanceText(here, first, route.title));
            row.setMetadata(placeMetadata(first, "路"));
        } else {
            row.addText(route.title);
        }
        return row.build();
    }

    private Row pointRow(CarContext context, Location here, boolean mapMode,
                         SampleRoutes.Point point, int markerNumber) {
        Row.Builder row = new Row.Builder()
                .setTitle(point.name)
                .setOnClickListener(() -> openInNavi(point));
        if (mapMode) {
            row.addText(distanceText(here, point, point.kindAndRoute()));
            row.setMetadata(placeMetadata(point, String.valueOf(markerNumber)));
        } else {
            row.addText(point.kindAndRoute());
        }
        return row.build();
    }

    private Metadata placeMetadata(SampleRoutes.Point point, String label) {
        return new Metadata.Builder()
                .setPlace(new Place.Builder(CarLocation.create(point.lat, point.lon))
                        .setMarker(new PlaceMarker.Builder().setLabel(label).build())
                        .build())
                .build();
    }

    private SpannableStringBuilder distanceText(Location here,
                                                SampleRoutes.Point point,
                                                String suffix) {
        float[] dist = new float[1];
        Location.distanceBetween(here.getLatitude(), here.getLongitude(),
                point.lat, point.lon, dist);
        SpannableStringBuilder text = new SpannableStringBuilder();
        text.append(" ", DistanceSpan.create(distanceOf(dist[0])),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.append(" · ").append(suffix);
        return text;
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

    private ActionStrip pagingStrip(int safePage, int pageCount, boolean mapMode) {
        ActionStrip.Builder strip = new ActionStrip.Builder();
        int buttons = 0;
        if (safePage > 0) {
            strip.addAction(new Action.Builder()
                    .setTitle("前へ")
                    .setOnClickListener(() -> {
                        DiagLog.log(getCarContext(), "car",
                                "RouteScreen paging 前へ from page=" + safePage);
                        getScreenManager().pop();
                    })
                    .build());
            buttons++;
        }
        if (safePage + 1 < pageCount) {
            strip.addAction(new Action.Builder()
                    .setTitle("次へ")
                    .setOnClickListener(() -> {
                        DiagLog.log(getCarContext(), "car",
                                "RouteScreen paging 次へ from page=" + safePage);
                        getScreenManager().push(
                                new RouteScreen(getCarContext(), route, safePage + 1));
                    })
                    .build());
            buttons++;
        }
        if (buttons < 2) {
            int limitType = mapMode
                    ? ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST
                    : ConstraintManager.CONTENT_LIMIT_TYPE_LIST;
            strip.addAction(new Action.Builder()
                    .setTitle("記録")
                    .setOnClickListener(() -> CarToast.makeText(getCarContext(),
                            DiagLog.recordMarker(getCarContext(),
                                    "RouteScreen(route=" + route.id
                                            + ",page=" + safePage + ")", limitType),
                            CarToast.LENGTH_LONG).show())
                    .build());
        }
        return strip.build();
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

    private int contentLimit(CarContext context, boolean mapMode) {
        try {
            int limit = context.getCarService(ConstraintManager.class)
                    .getContentLimit(mapMode
                            ? ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST
                            : ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
            if (limit > 0) {
                return limit;
            }
        } catch (RuntimeException ignored) {
        }
        return 6;
    }

    private static Distance distanceOf(float meters) {
        if (meters < 1000f) {
            return Distance.create(Math.round(meters / 10f) * 10.0,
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
