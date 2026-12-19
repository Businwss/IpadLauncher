package com.vibe.padlauncher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Лёгкий лаунчер в стиле iPad (iOS 6, 2012). Без библиотек, всё рисуется кодом. */
public class MainActivity extends Activity {

    static class App { String label, pkg; ComponentName cn; Bitmap icon; }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private List<App> grid = new ArrayList<>();
    private List<App> dock = new ArrayList<>();
    private FrameLayout root;
    private Pager pager;
    private LinearLayout dots;
    private int lastW = -1, lastH = -1, statusH, navH, page = 0, pageCount = 1;
    private boolean loaded = false;

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        statusH = resPx("status_bar_height", dp(24));
        navH = resPx("navigation_bar_height", 0);
        root = new FrameLayout(this);
        setContentView(root);
        root.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if (r - l != lastW || bt - t != lastH) { lastW = r - l; lastH = bt - t; relayout(); }
        });
        loadApps();
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
    }

    @Override protected void onStop() {
        super.onStop();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (pager != null) pager.snapTo(0);
    }

    @Override public void onBackPressed() { if (pager != null) pager.snapTo(0); }

    // ---------- данные ----------

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<App> all = new ArrayList<>();
            int s = dp(76);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                if (ri.activityInfo.packageName.equals(getPackageName())) continue;
                try {
                    App a = new App();
                    a.label = String.valueOf(ri.loadLabel(pm));
                    a.pkg = ri.activityInfo.packageName;
                    a.cn = new ComponentName(a.pkg, ri.activityInfo.name);
                    a.icon = styled(ri.loadIcon(pm), s);
                    all.add(a);
                } catch (Throwable ignored) {}
            }
            Collections.sort(all, (x, y) -> x.label.compareToIgnoreCase(y.label));
            List<App> d = new ArrayList<>();
            for (String pk : defaultDock(pm)) {
                for (App a : all) if (a.pkg.equals(pk)) { d.add(a); break; }
            }
            all.removeAll(d);
            ui.post(() -> { grid = all; dock = d; loaded = true; relayout(); });
        }).start();
    }

    private LinkedHashSet<String> defaultDock(PackageManager pm) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        Intent[] probes = {
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
            new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
            new Intent(Settings.ACTION_SETTINGS)
        };
        for (Intent i : probes) {
            try {
                ResolveInfo ri = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri != null && ri.activityInfo != null && !ri.activityInfo.packageName.equals("android"))
                    out.add(ri.activityInfo.packageName);
            } catch (Exception ignored) {}
        }
        return out;
    }

    // ---------- раскладка ----------

    private void relayout() {
        int w = root.getWidth(), h = root.getHeight();
        if (!loaded || w == 0 || h == 0) return;
        root.removeAllViews();

        boolean land = w > h;
        int cols = land ? 5 : 4, rows = land ? 4 : 5;
        int top = statusH + dp(18), dockH = dp(104), dotsH = dp(26);
        int availH = h - top - dockH - dotsH - navH;
        int cellW = w / cols, cellH = availH / rows;
        int iconPx = Math.min(dp(76), (int) (cellW * 0.7f));
        int perPage = cols * rows;
        pageCount = Math.max(1, (grid.size() + perPage - 1) / perPage);
        if (page >= pageCount) page = pageCount - 1;

        // страницы
        pager = new Pager(this, w, pageCount);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        for (int p = 0; p < pageCount; p++) {
            FrameLayout pg = new FrameLayout(this);
            strip.addView(pg, new LinearLayout.LayoutParams(w, availH));
            for (int k = 0; k < perPage; k++) {
                int idx = p * perPage + k;
                if (idx >= grid.size()) break;
                View cell = makeCell(grid.get(idx), cellW, iconPx, true);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cellW, cellH);
                lp.leftMargin = (k % cols) * cellW;
                lp.topMargin = (k / cols) * cellH;
                pg.addView(cell, lp);
            }
        }
        pager.addView(strip, new ViewGroup.LayoutParams(w * pageCount, availH));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(w, availH);
        plp.topMargin = top;
        root.addView(pager, plp);

        // точки страниц
        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < pageCount; i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Color.WHITE);
            d.setBackground(g);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(7), dp(7));
            dl.setMargins(dp(5), 0, dp(5), 0);
            dots.addView(d, dl);
        }
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-1, dotsH, Gravity.BOTTOM);
        dlp.bottomMargin = dockH + navH;
        root.addView(dots, dlp);

        // док (стеклянная полка)
        FrameLayout dockBar = new FrameLayout(this);
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x66FFFFFF, 0x22FFFFFF});
        dockBar.setBackground(glass);
        View line = new View(this);
        line.setBackgroundColor(0x99FFFFFF);
        dockBar.addView(line, new FrameLayout.LayoutParams(-1, Math.max(1, dp(1)), Gravity.TOP));
        LinearLayout dockRow = new LinearLayout(this);
        dockRow.setGravity(Gravity.CENTER);
        for (App a : dock) {
            View c = makeCell(a, 0, iconPx, false);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.setMargins(dp(16), 0, dp(16), 0);
            dockRow.addView(c, cl);
        }
        dockBar.addView(dockRow, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams dblp = new FrameLayout.LayoutParams(-1, dockH, Gravity.BOTTOM);
        dblp.bottomMargin = navH;
        root.addView(dockBar, dblp);

        pager.onPage = this::updateDots;
        pager.post(() -> { pager.scrollTo(page * w, 0); updateDots(); });
    }

    private void updateDots() {
        if (pager == null || dots == null) return;
        int w = Math.max(1, pager.getWidth());
        page = Math.max(0, Math.min(pageCount - 1, Math.round(pager.getScrollX() / (float) w)));
        for (int i = 0; i < dots.getChildCount(); i++) dots.getChildAt(i).setAlpha(i == page ? 1f : 0.35f);
    }

    private View makeCell(App a, int cellW, int iconPx, boolean label) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(label ? Gravity.CENTER_HORIZONTAL | Gravity.TOP : Gravity.CENTER);
        if (label) cell.setPadding(0, dp(6), 0, 0);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(a.icon);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        cell.addView(iv, new LinearLayout.LayoutParams(iconPx, iconPx));
        if (label) {
            TextView tv = new TextView(this);
            tv.setText(a.label);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setShadowLayer(2, 0, 1.5f, 0xCC000000);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(cellW - dp(8), -2);
            tl.topMargin = dp(4);
            cell.addView(tv, tl);
        }
        cell.setOnTouchListener((v, e) -> {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) iv.setColorFilter(0x77000000, PorterDuff.Mode.SRC_ATOP);
            else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) iv.clearColorFilter();
            return false;
        });
        cell.setOnClickListener(v -> launch(a, iv));
        cell.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle(a.label)
                    .setPositiveButton("Удалить", (d, w) -> startActivity(
                            new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))))
                    .setNegativeButton("Отмена", null).show();
            return true;
        });
        return cell;
    }

    private void launch(App a, View from) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(a.cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            Bundle o = ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
            startActivity(i, o);
        } catch (Exception e) { /* приложение удалено/отключено */ }
    }

    // ---------- иконки в стиле iOS 6 ----------

    private Bitmap styled(Drawable d, int s) {
        Bitmap cb = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(cb);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, s, 0xFFF6F6F6, 0xFFC9C9C9, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, s, s, p);
        int in = (int) (s * 0.12f);
        d.setBounds(in, in, s - in, s - in);
        d.draw(c);
        // глянцевый блик верхней половины
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new LinearGradient(0, 0, 0, s * 0.55f, 0x88FFFFFF, 0x1FFFFFFF, Shader.TileMode.CLAMP));
        Path gp = new Path();
        gp.moveTo(0, 0); gp.lineTo(s, 0); gp.lineTo(s, s * 0.38f);
        gp.quadTo(s / 2f, s * 0.58f, 0, s * 0.38f); gp.close();
        c.drawPath(gp, g);

        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas oc = new Canvas(out);
        float pad = s * 0.06f;
        RectF r = new RectF(pad, pad, s - pad, s - pad);
        float rad = r.width() * 0.225f;
        Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
        sh.setColor(0xFF000000);
        sh.setShadowLayer(s * 0.04f, 0, s * 0.025f, 0xAA000000);
        oc.drawRoundRect(r, rad, rad, sh);
        Paint ip = new Paint(Paint.ANTI_ALIAS_FLAG);
        ip.setShader(new BitmapShader(cb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        oc.drawRoundRect(r, rad, rad, ip);
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bp.setStyle(Paint.Style.STROKE);
        bp.setStrokeWidth(Math.max(1f, s / 70f));
        bp.setColor(0x55000000);
        oc.drawRoundRect(r, rad, rad, bp);
        return out;
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private int resPx(String name, int def) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : def;
    }

    // ---------- пейджер со «щёлкающим» снапом ----------

    static class Pager extends HorizontalScrollView {
        Runnable onPage;
        private final int pageW, pages;
        private VelocityTracker vt;

        Pager(Context c, int pageW, int pages) {
            super(c);
            this.pageW = pageW; this.pages = pages;
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
        }

        void snapTo(int p) {
            p = Math.max(0, Math.min(pages - 1, p));
            smoothScrollTo(p * pageW, 0);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(e);
            boolean r = super.onTouchEvent(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                vt.computeCurrentVelocity(1000);
                float vx = vt.getXVelocity();
                vt.recycle(); vt = null;
                float p = getScrollX() / (float) pageW;
                int t = vx < -500 ? (int) Math.floor(p) + 1 : vx > 500 ? (int) Math.floor(p) : Math.round(p);
                snapTo(t);
            }
            return r;
        }

        @Override protected void onScrollChanged(int l, int t, int ol, int ot) {
            super.onScrollChanged(l, t, ol, ot);
            if (onPage != null) onPage.run();
        }
    }
}
