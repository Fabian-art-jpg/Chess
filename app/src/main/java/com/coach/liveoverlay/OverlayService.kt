package com.coach.liveoverlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

public class OverlayService extends Service {

    private static final String CHANNEL_ID = "coach_live_overlay";
    private static final int NOTIF_ID = 1001;

    private WindowManager windowManager;
    private View overlayRoot;
    private LinearLayout headerLayout;
    private WebView webView;
    private Button btnMin;
    private Button btnExit;
    private WindowManager.LayoutParams params;
    private int currentAccentColor = Color.parseColor("#1976D2");
    private boolean minimized = false;

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundServiceNotification();

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        LayoutInflater inflater = LayoutInflater.from(this);
        overlayRoot = inflater.inflate(R.layout.overlay_layout, null);
        overlayRoot.setBackgroundColor(Color.TRANSPARENT);

        headerLayout = overlayRoot.findViewById(R.id.overlay_header);
        webView = overlayRoot.findViewById(R.id.webview);
        btnMin = overlayRoot.findViewById(R.id.btn_min);
        btnExit = overlayRoot.findViewById(R.id.btn_exit);

        setupWebView();
        setupControls();
        applyAccentToNativeFrame(currentAccentColor);

        int layoutType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        params.format = PixelFormat.TRANSLUCENT;
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = dp(48);

        windowManager.addView(overlayRoot, params);
    }

    private void setupWebView() {
        webView.setBackgroundColor(Color.TRANSPARENT);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new CoachBridge(), "CoachBridge");
        webView.loadUrl("file:///android_asset/analizador.html");
    }

    private void setupControls() {
        btnExit.setOnClickListener(v -> {
            stopForeground(true);
            stopSelf();
        });

        btnMin.setOnClickListener(v -> {
            minimized = !minimized;
            webView.setVisibility(minimized ? View.GONE : View.VISIBLE);
            btnMin.setText(minimized ? "+" : "X");
        });

        headerLayout.setOnTouchListener(new View.OnTouchListener() {
            private int initialX;
            private int initialY;
            private float initialTouchX;
            private float initialTouchY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = params.x;
                        initialY = params.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = initialX + (int) (event.getRawX() - initialTouchX);
                        params.y = initialY + (int) (event.getRawY() - initialTouchY);
                        if (overlayRoot.isAttachedToWindow()) {
                            windowManager.updateViewLayout(overlayRoot, params);
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void applyAccentToNativeFrame(int accentColor) {
        currentAccentColor = accentColor;
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(Color.parseColor("#B810131A"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(2), accentColor);
        overlayRoot.setBackground(bg);

        if (btnExit != null) {
            btnExit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accentColor));
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void startForegroundServiceNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Coach Live Overlay",
                    NotificationManager.IMPORTANCE_LOW
            );
            nm.createNotificationChannel(channel);
        }

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Coach Live Overlay")
                .setContentText("Overlay activo")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build();

        startForeground(NOTIF_ID, notification);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (overlayRoot != null && overlayRoot.isAttachedToWindow() && windowManager != null) {
            windowManager.removeView(overlayRoot);
        }
        if (webView != null) {
            webView.destroy();
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public class CoachBridge {
        @JavascriptInterface
        public void setAccentColor(final String hexColor) {
            if (overlayRoot == null) return;
            overlayRoot.post(() -> {
                try {
                    int parsed = Color.parseColor(hexColor.trim());
                    applyAccentToNativeFrame(parsed);
                } catch (IllegalArgumentException ignored) {
                }
            });
        }
    }
}
