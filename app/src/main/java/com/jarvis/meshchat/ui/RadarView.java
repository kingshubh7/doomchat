package com.jarvis.meshchat.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;
import com.jarvis.meshchat.model.AppTheme;
import com.jarvis.meshchat.model.Peer;
import java.util.ArrayList;
import java.util.List;

/**
 * Nearby mesh radar view optimized to cache SweepGradient across frames (no 30 FPS GC churn).
 */
public class RadarView extends View {
    private float angle = 0.0f;
    private final Paint blipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix sweepMatrix = new Matrix();
    private final List<Blip> blips = new ArrayList<>();
    private List<Peer> peers = new ArrayList<>();
    private OnPeerTapListener tapListener;
    private AppTheme theme;

    private SweepGradient cachedSweep;
    private int cachedW = -1;
    private int cachedH = -1;
    private int cachedColor = 0;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            angle = (angle + 3.2f) % 360.0f;
            invalidate();
            if (isAttachedToWindow()) {
                postDelayed(this, 33L);
            }
        }
    };

    public interface OnPeerTapListener {
        void onPeerTap(Peer peer);
    }

    private static final class Blip {
        Peer peer;
        float x;
        float y;
    }

    public RadarView(Context context, AppTheme theme) {
        super(context);
        this.theme = theme;
        this.ringPaint.setStyle(Paint.Style.STROKE);
        this.ringPaint.setStrokeWidth(2.0f);
        this.sweepPaint.setStyle(Paint.Style.FILL);
        this.labelPaint.setTextSize(UiUtils.dp(context, 10.0f));
        this.labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setTheme(AppTheme theme) {
        this.theme = theme;
        this.cachedSweep = null;
        invalidate();
    }

    public void setPeers(List<Peer> peers) {
        this.peers = peers == null ? new ArrayList<>() : peers;
        invalidate();
    }

    public void setOnPeerTapListener(OnPeerTapListener listener) {
        this.tapListener = listener;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(this.tick);
        post(this.tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(this.tick);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float cx = w / 2.0f;
        float cy = h / 2.0f;
        float radius = Math.min(w, h) * 0.44f;

        this.blipPaint.setColor(this.theme.card);
        canvas.drawCircle(cx, cy, radius, this.blipPaint);

        if (this.cachedSweep == null || this.cachedW != w || this.cachedH != h || this.cachedColor != this.theme.online) {
            int c = this.theme.online;
            int transparent = Color.argb(0, Color.red(c), Color.green(c), Color.blue(c));
            int glow = Color.argb(95, Color.red(c), Color.green(c), Color.blue(c));
            this.cachedSweep = new SweepGradient(cx, cy, new int[]{transparent, transparent, glow}, new float[]{0.0f, 0.8f, 1.0f});
            this.cachedW = w;
            this.cachedH = h;
            this.cachedColor = c;
        }
        this.sweepMatrix.setRotate(this.angle, cx, cy);
        this.cachedSweep.setLocalMatrix(this.sweepMatrix);
        this.sweepPaint.setShader(this.cachedSweep);
        canvas.drawCircle(cx, cy, radius, this.sweepPaint);

        this.ringPaint.setColor(Color.argb(65, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)));
        float r1 = radius * 0.33f;
        float r2 = radius * 0.66f;
        canvas.drawCircle(cx, cy, r1, this.ringPaint);
        canvas.drawCircle(cx, cy, r2, this.ringPaint);
        canvas.drawCircle(cx, cy, radius, this.ringPaint);
        canvas.drawLine(cx - radius, cy, cx + radius, cy, this.ringPaint);
        canvas.drawLine(cx, cy - radius, cx, cy + radius, this.ringPaint);

        this.labelPaint.setColor(Color.argb(130, Color.red(theme.textSecondary), Color.green(theme.textSecondary), Color.blue(theme.textSecondary)));
        canvas.drawText("5m", cx + UiUtils.dp(getContext(), 12.0f), (cy - r1) + UiUtils.dp(getContext(), 10.0f), this.labelPaint);
        canvas.drawText("20m", cx + UiUtils.dp(getContext(), 14.0f), (cy - r2) + UiUtils.dp(getContext(), 10.0f), this.labelPaint);
        canvas.drawText("MESH", cx + UiUtils.dp(getContext(), 18.0f), (cy - radius) + UiUtils.dp(getContext(), 11.0f), this.labelPaint);

        this.blipPaint.setColor(this.theme.accent);
        canvas.drawCircle(cx, cy, UiUtils.dp(getContext(), 6.0f), this.blipPaint);

        this.blips.clear();
        for (Peer peer : this.peers) {
            if (!peer.isOnline()) {
                continue;
            }
            float dist;
            if (peer.hopCount > 0) {
                dist = Math.min(0.95f, (peer.hopCount * 0.08f) + 0.72f);
            } else if (peer.transport != null && peer.transport.contains("LAN")) {
                dist = 0.28f;
            } else {
                dist = peer.rssi == 0 ? 0.5f : Math.max(0.2f, Math.min(0.92f, ((-peer.rssi) - 40.0f) / 60.0f));
            }
            int hash = peer.nodeId == null ? 0 : (peer.nodeId.hashCode() & 0x7FFFFFFF);
            double rad = ((hash % 360) * Math.PI) / 180.0d;
            float bx = cx + ((float) Math.cos(rad)) * radius * dist;
            float by = cy + ((float) Math.sin(rad)) * radius * dist;

            int color;
            if ("LOCKED".equals(peer.privacyMode) && !peer.authorized) {
                color = Color.parseColor("#F59E0B");
            } else if (peer.hopCount > 0) {
                color = Color.parseColor("#A78BFA");
            } else if (peer.transport != null && peer.transport.contains("LAN")) {
                color = this.theme.accent;
            } else {
                color = this.theme.online;
            }

            this.blipPaint.setColor(Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)));
            canvas.drawCircle(bx, by, UiUtils.dp(getContext(), 10.0f), this.blipPaint);
            this.blipPaint.setColor(color);
            canvas.drawCircle(bx, by, UiUtils.dp(getContext(), 5.0f), this.blipPaint);

            this.labelPaint.setColor(this.theme.textPrimary);
            String name = peer.nickname == null ? "Peer" : peer.nickname;
            String shortName = name.length() > 9 ? name.substring(0, 9) : name;
            canvas.drawText(shortName, bx, by - UiUtils.dp(getContext(), 10.0f), this.labelPaint);

            Blip b = new Blip();
            b.peer = peer;
            b.x = bx;
            b.y = by;
            this.blips.add(b);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && this.tapListener != null) {
            float x = event.getX();
            float y = event.getY();
            float hit = UiUtils.dp(getContext(), 22.0f);
            float hitSq = hit * hit;
            for (Blip b : this.blips) {
                float dx = x - b.x;
                float dy = y - b.y;
                if ((dx * dx) + (dy * dy) <= hitSq) {
                    this.tapListener.onPeerTap(b.peer);
                    return true;
                }
            }
        }
        return true;
    }
}
