package io.github.khys.highwaynavi;

import android.content.Context;
import android.content.SharedPreferences;

/** Phone-side choices shared with the car screens. */
public final class Settings {
    private static final String PREFS = "settings";
    private static final String KEY_ROUTE = "route_id";

    private Settings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String routeId(Context context) {
        return prefs(context).getString(KEY_ROUTE, SampleRoutes.ALL.get(0).id);
    }

    public static void setRouteId(Context context, String routeId) {
        prefs(context).edit().putString(KEY_ROUTE, routeId).apply();
    }

    public static String summary(Context context) {
        return "route=" + routeId(context);
    }
}
