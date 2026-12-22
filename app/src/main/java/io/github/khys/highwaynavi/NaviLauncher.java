package io.github.khys.highwaynavi;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.car.app.CarContext;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * Hands a highway point (SA/JCT/…) to a navigation app.
 *
 * Car-screen taps use the official Android for Cars handoff:
 * CarContext.startCarApp(ACTION_NAVIGATE, geo:lat,lng?q=lat,lng(name)).
 * The receiving app cannot be specified; the host delivers it to the
 * most recently launched navigation app on the car screen. Whether
 * Yahoo!カーナビ accepts an SA as destination/via-point this way is
 * exactly what the real-car check verifies.
 *
 * Phone taps use Yahoo!カーナビ's official URL scheme
 * (yjcarnavi://navi/select?lat=..&lon=..&name=..).
 */
public final class NaviLauncher {
    private NaviLauncher() {
    }

    private static String encodeName(SampleRoutes.Point point) {
        try {
            return URLEncoder.encode(point.name, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return point.name;
        }
    }

    public static String buildUrl(SampleRoutes.Point point) {
        return String.format(Locale.US,
                "yjcarnavi://navi/select?lat=%f&lon=%f&name=%s",
                point.lat, point.lon, encodeName(point));
    }

    public static String buildGeoUri(SampleRoutes.Point point) {
        return String.format(Locale.US, "geo:%f,%f?q=%f,%f(%s)",
                point.lat, point.lon, point.lat, point.lon, encodeName(point));
    }

    /** Car-screen tap. Returns null on success, or a short error message. */
    public static String launchCar(CarContext context, SampleRoutes.Point point) {
        String geo = buildGeoUri(point);
        Intent intent = new Intent(CarContext.ACTION_NAVIGATE, Uri.parse(geo));
        DiagLog.log(context, "navi", "launch attempt source=車載"
                + " method=startCarApp/ACTION_NAVIGATE"
                + " name=" + point.name + " kind=" + point.kind + " geo=" + geo);
        try {
            context.startCarApp(intent);
            DiagLog.log(context, "navi", "launch OK source=車載"
                    + " method=startCarApp/ACTION_NAVIGATE name=" + point.name);
            return null;
        } catch (RuntimeException e) {
            DiagLog.log(context, "navi", "launch FAILED source=車載"
                    + " method=startCarApp/ACTION_NAVIGATE name=" + point.name
                    + " exception=" + e.getClass().getName()
                    + " message=" + e.getMessage());
            return "ナビの起動に失敗しました（" + e.getClass().getSimpleName() + "）";
        }
    }

    /** Phone tap via the Yahoo!カーナビ URL scheme. */
    public static String launch(Context context, SampleRoutes.Point point,
                                String source) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(buildUrl(point)));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        DiagLog.log(context, "navi", "launch attempt source=" + source
                + " method=yjcarnavi-url-scheme name=" + point.name);
        try {
            context.startActivity(intent);
            DiagLog.log(context, "navi", "launch OK source=" + source
                    + " method=yjcarnavi-url-scheme name=" + point.name);
            return null;
        } catch (ActivityNotFoundException e) {
            DiagLog.log(context, "navi", "launch FAILED source=" + source
                    + " method=yjcarnavi-url-scheme name=" + point.name
                    + " exception=ActivityNotFoundException");
            return "Yahoo!カーナビが見つかりません";
        } catch (RuntimeException e) {
            DiagLog.log(context, "navi", "launch FAILED source=" + source
                    + " method=yjcarnavi-url-scheme name=" + point.name
                    + " exception=" + e.getClass().getName()
                    + " message=" + e.getMessage());
            return "起動に失敗しました（" + e.getClass().getSimpleName() + "）";
        }
    }
}
