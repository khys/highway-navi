package io.github.khys.highwaynavi;

import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

/** Car-side sample-route picker. */
public final class RouteListScreen extends Screen {
    public RouteListScreen(CarContext carContext) {
        super(carContext);
        DiagLog.observeScreen(this, "RouteListScreen");
    }

    @Override
    public Template onGetTemplate() {
        CarContext context = getCarContext();
        Location here = lastKnownLocation(context);
        ItemList.Builder list = new ItemList.Builder();
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            list.addItem(new Row.Builder()
                    .setTitle(route.title)
                    .addText(route.routeLine)
                    .addText(summaryLine(route, here))
                    .setOnClickListener(() -> {
                        DiagLog.log(context, "car",
                                "RouteListScreen tap route=" + route.id);
                        Settings.setRouteId(context, route.id);
                        getScreenManager().push(
                                new RouteScreen(context, route, 0));
                    })
                    .build());
        }
        DiagLog.log(context, "car", "RouteListScreen template=ListTemplate rows="
                + SampleRoutes.ALL.size()
                + " selected=" + Settings.routeId(context));
        return new ListTemplate.Builder()
                .setTitle("高速SA・JCTナビ")
                .setHeaderAction(Action.APP_ICON)
                .setSingleList(list.build())
                .build();
    }

    /** "地点8件（SA/PA 2件） · 次のSA/PA 三芳PA（下り） 直線で約40km" */
    private static String summaryLine(SampleRoutes.Route route, Location here) {
        String summary = SampleRoutes.routeSummary(route);
        if (here == null) {
            return summary;
        }
        SampleRoutes.Point nearest = null;
        double nearestMeters = Double.MAX_VALUE;
        for (SampleRoutes.Point p : route.points) {
            if (!p.kind.equals("SA") && !p.kind.equals("PA")) {
                continue;
            }
            double d = SampleRoutes.distanceMeters(here.getLatitude(),
                    here.getLongitude(), p.lat, p.lon);
            if (d < nearestMeters) {
                nearestMeters = d;
                nearest = p;
            }
        }
        if (nearest == null) {
            return summary;
        }
        return summary + " · 最寄りSA/PA " + nearest.name + " 直線で"
                + SampleRoutes.formatDistance(nearestMeters);
    }

    private static Location lastKnownLocation(CarContext context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager lm =
                (LocationManager) context.getSystemService(
                        android.content.Context.LOCATION_SERVICE);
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
