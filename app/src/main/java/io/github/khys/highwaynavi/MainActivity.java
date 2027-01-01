package io.github.khys.highwaynavi;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Phone side: pick a sample route, see its SA/JCT points with
 * straight-line distances and facility detail, open official traffic
 * pages, and share the verification log after a real-car check.
 * Points are never handed to a navigation app as a destination
 * (removed 2027-01-01: it overwrote the final destination).
 */
public final class MainActivity extends Activity {
    private static final int REQ_LOCATION = 1;
    private static final int NAVY = 0xFF232F3E;
    private static final int BORDER = 0xFFD9DEE5;
    private static final int MUTED = 0xFF5B6774;
    private static final int GREEN = 0xFF0B6E4F;

    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        // targetSdk 35+ edge-to-edge: keep content clear of system bars.
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0, insets.getSystemWindowInsetTop(), 0,
                    insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);
        DiagLog.log(this, "phone", "MainActivity onCreate");
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        root.removeAllViews();
        root.addView(text("高速SA・JCTナビ v0.12", 22, NAVY, true));
        root.addView(text("サンプル経路のSA/PA・JCTと路線名の並びを、Android Autoの"
                + "車載画面で現在地から先の順に確認できます。寄るSA/PAを決めるための"
                + "情報表示専用で、目的地の設定はしません。",
                14, MUTED, false));

        if (!hasLocationPermission()) {
            LinearLayout card = card();
            card.addView(text("位置情報の許可", 16, NAVY, true));
            card.addView(text("車載画面に現在地と各地点までの距離を表示するために使います。"
                    + "許可しなくても一覧と詳細表示は使えます。", 14, MUTED, false));
            Button grant = button("位置情報を許可する");
            grant.setOnClickListener(v -> requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION));
            card.addView(grant);
            root.addView(card);
        }

        root.addView(sectionLabel("サンプル経路"));
        String selectedId = Settings.routeId(this);
        for (SampleRoutes.Route route : SampleRoutes.ALL) {
            LinearLayout card = card();
            boolean selected = route.id.equals(selectedId);
            card.addView(text((selected ? "● " : "○ ") + route.title,
                    16, selected ? GREEN : NAVY, true));
            card.addView(text(route.routeLine, 14, MUTED, false));
            Button pick = button(selected ? "選択中" : "この経路を選ぶ");
            pick.setEnabled(!selected);
            pick.setOnClickListener(v -> {
                Settings.setRouteId(this, route.id);
                DiagLog.log(this, "phone", "route selected=" + route.id);
                refresh();
            });
            card.addView(pick);
            root.addView(card);
        }

        SampleRoutes.Route route = SampleRoutes.byId(selectedId);
        root.addView(sectionLabel("地点一覧：" + route.title));
        root.addView(text("タップすると施設の詳細（店名の全件）を表示します。",
                13, MUTED, false));
        Location here = lastKnownLocation();
        for (SampleRoutes.Point point : route.points) {
            LinearLayout card = card();
            card.addView(text(point.name, 16, NAVY, true));
            String detail = point.kindAndRoute();
            if (here != null) {
                detail += " · 現在地から" + SampleRoutes.formatDistance(
                        SampleRoutes.distanceMeters(here.getLatitude(),
                                here.getLongitude(), point.lat, point.lon));
            }
            card.addView(text(detail, 14, MUTED, false));
            String facilities = Facilities.labelFor(point);
            if (facilities != null) {
                card.addView(text("施設: " + facilities, 14, MUTED, false));
            }
            String distanceText = here == null ? null
                    : "現在地から直線で" + SampleRoutes.formatDistance(
                            SampleRoutes.distanceMeters(here.getLatitude(),
                                    here.getLongitude(), point.lat, point.lon));
            card.setOnClickListener(v -> showPointDetail(point, distanceText));
            root.addView(card);
        }

        root.addView(sectionLabel("交通情報（公式ページ）"));
        LinearLayout traffic = card();
        traffic.addView(text("渋滞・通行止め・冬用タイヤ／チェーン規制は公式ページで確認します。",
                14, MUTED, false));
        traffic.addView(linkButton("ドラとら（NEXCO）", "https://www.drivetraffic.jp/"));
        traffic.addView(linkButton("JARTIC 道路交通情報", "https://www.jartic.or.jp/"));
        traffic.addView(linkButton("首都高速ドライバーズサイト", "https://www.shutoko.jp/"));
        root.addView(traffic);

        root.addView(sectionLabel("検証ログ"));
        LinearLayout logCard = card();
        logCard.addView(text("検証のあと「レポートを送信」を押してください。"
                + "環境記録も自動で含まれます。", 14, MUTED, false));
        LinearLayout row2 = buttonRow();
        Button clear = button("ログを消去");
        clear.setOnClickListener(v -> {
            DiagLog.clear(this);
            refresh();
        });
        row2.addView(clear);
        logCard.addView(row2);
        Button sendReport = button("レポートを送信");
        sendReport.setOnClickListener(v -> {
            DiagLog.snapshot(this, "report");
            String body = DiagLog.shareText(this);
            if (body.isEmpty()) {
                Toast.makeText(this, "ログはまだありません", Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, "送信中…", Toast.LENGTH_SHORT).show();
            new Thread(() -> ReportSender.send(this, "manual", body,
                    (ok, message) -> runOnUiThread(() ->
                            Toast.makeText(this, message, Toast.LENGTH_LONG).show())))
                    .start();
        });
        logCard.addView(sendReport);
        String tail = DiagLog.tail(this, 30);
        logCard.addView(text(tail.isEmpty() ? "（ログはまだありません）" : tail,
                11, MUTED, false));
        root.addView(logCard);

        root.addView(text("施設表示（食事・給油等）はOSMとOverture Mapsに"
                        + "登録がある分だけです。"
                        + "表示がないSA/PAにも施設がある場合があります。",
                12, MUTED, false));
        root.addView(text("地点座標・施設情報: © OpenStreetMap contributors (ODbL)"
                        + " / Overture Maps Foundation"
                        + " (CDLA Permissive 2.0・Apache 2.0・CC0-1.0)",
                12, MUTED, false));
        Button licenses = button("データ出典とライセンス");
        licenses.setOnClickListener(v -> showLicenses());
        root.addView(licenses);
    }

    /** Facility detail for one point: full label + all shop names. */
    private void showPointDetail(SampleRoutes.Point point,
                                 String distanceText) {
        DiagLog.log(this, "phone", "point detail tap name=" + point.name
                + " kind=" + point.kind);
        StringBuilder body = new StringBuilder(point.kindAndRoute());
        if (distanceText != null) {
            body.append("\n").append(distanceText);
        }
        String facilities = Facilities.labelFor(point);
        if (facilities != null) {
            body.append("\n\n施設: ").append(facilities);
            String[] shops = Facilities.shopsFor(point);
            if (shops.length > 0) {
                body.append("\n\n店名（OSM登録分 ").append(shops.length)
                        .append("件）");
                for (String shop : shops) {
                    body.append("\n・").append(shop);
                }
            }
            body.append("\n\n表示は登録がある分のみです。"
                    + "表示がない施設・店がある場合があります。");
        } else {
            body.append("\n\n施設情報はありません（")
                    .append(point.kind.equals("JCT")
                            ? "路線の乗り換え地点" : "出入口")
                    .append("）。");
        }
        TextView view = text(body.toString(), 14, 0xFF1A1A1A, false);
        int pad = dp(16);
        view.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new AlertDialog.Builder(this)
                .setTitle(point.name)
                .setView(scroll)
                .setPositiveButton("閉じる", null)
                .show();
    }

    /** Data attribution + full license texts (res/raw/licenses.txt). */
    private void showLicenses() {
        String body;
        try (java.io.InputStream in =
                     getResources().openRawResource(R.raw.licenses)) {
            body = new String(in.readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            body = "ライセンス文を読み込めませんでした";
        }
        TextView view = text(body, 12, 0xFF1A1A1A, false);
        int pad = dp(16);
        view.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new AlertDialog.Builder(this)
                .setTitle("データ出典とライセンス")
                .setView(scroll)
                .setPositiveButton("閉じる", null)
                .show();
    }

    private Button linkButton(String label, String url) {
        Button b = button(label);
        b.setOnClickListener(v -> {
            DiagLog.log(this, "phone", "traffic link tap label=" + label);
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (RuntimeException e) {
                Toast.makeText(this, "ページを開けませんでした", Toast.LENGTH_LONG).show();
            }
        });
        return b;
    }

    private void shareLog() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "高速SA・JCTナビ 検証ログ");
        intent.putExtra(Intent.EXTRA_TEXT, DiagLog.shareText(this));
        startActivity(Intent.createChooser(intent, "ログを共有"));
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private Location lastKnownLocation() {
        if (!hasLocationPermission()) {
            return null;
        }
        LocationManager lm =
                (LocationManager) getSystemService(Context.LOCATION_SERVICE);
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

    // ------------------------------------------------------------------ UI

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) {
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView sectionLabel(String value) {
        TextView tv = text(value, 15, NAVY, true);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) tv.getLayoutParams();
        lp.topMargin = dp(14);
        return tv;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setStroke(dp(1), BORDER);
        bg.setCornerRadius(dp(12));
        card.setBackground(bg);
        int pad = dp(14);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private LinearLayout buttonRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        lp.topMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }
}
