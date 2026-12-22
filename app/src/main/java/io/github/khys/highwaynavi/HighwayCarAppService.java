package io.github.khys.highwaynavi;

import android.content.Intent;
import android.content.res.Configuration;

import androidx.car.app.CarAppService;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.validation.HostValidator;

/** Android Auto entry point (POI category). */
public final class HighwayCarAppService extends CarAppService {
    @Override
    public void onCreate() {
        super.onCreate();
        DiagLog.log(this, "car", "HighwayCarAppService onCreate");
        // The library reads car-app-api.level from the APK during the
        // getAppInfo handshake; log whether it is readable this time.
        try (java.io.InputStream in = getClass().getClassLoader()
                .getResourceAsStream("car-app-api.level")) {
            DiagLog.log(this, "car", "car-app-api.level="
                    + (in == null ? "MISSING"
                            : new String(in.readAllBytes()).trim()));
        } catch (Exception e) {
            DiagLog.log(this, "car", "car-app-api.level read failed: " + e);
        }
        // Main-looper heartbeat: if these markers stop, the main thread
        // is blocked before the host handshake reaches createHostValidator.
        android.os.Handler main = new android.os.Handler(
                android.os.Looper.getMainLooper());
        for (long delay : new long[]{1000, 5000, 15000}) {
            main.postDelayed(() -> DiagLog.log(this, "car",
                    "main looper alive +" + delay + "ms"), delay);
        }
    }

    @Override
    public HostValidator createHostValidator() {
        DiagLog.log(this, "car", "createHostValidator");
        return new HostValidator.Builder(this)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build();
    }

    @Override
    public Session onCreateSession(SessionInfo sessionInfo) {
        DiagLog.log(this, "car", "onCreateSession info=" + sessionInfo);
        Session session = new Session() {
            @Override
            public Screen onCreateScreen(Intent intent) {
                DiagLog.log(getCarContext(), "car", "Session onCreateScreen intent="
                        + describe(intent));
                // Snapshot/host queries run off the session-start path.
                android.content.Context app = getApplicationContext();
                androidx.car.app.CarContext car = getCarContext();
                new Thread(() -> {
                    DiagLog.snapshot(app, "car session");
                    DiagLog.logCarHost(car);
                }, "car-env-snapshot").start();
                // Route list first, so both sample routes can be tried in
                // one parked session without touching the phone.
                return new RouteListScreen(getCarContext());
            }

            @Override
            public void onNewIntent(Intent intent) {
                super.onNewIntent(intent);
                DiagLog.log(getCarContext(), "car",
                        "Session onNewIntent intent=" + describe(intent));
            }

            @Override
            public void onCarConfigurationChanged(Configuration configuration) {
                super.onCarConfigurationChanged(configuration);
                DiagLog.log(getCarContext(), "car",
                        "Session onCarConfigurationChanged uiMode=0x"
                                + Integer.toHexString(configuration.uiMode)
                                + " darkMode=" + getCarContext().isDarkMode());
            }
        };
        DiagLog.observeSession(session);
        return session;
    }

    private static String describe(Intent intent) {
        if (intent == null) {
            return "null";
        }
        return "action=" + intent.getAction() + " data=" + intent.getData();
    }
}
