package io.github.glocus26.planque.glass;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * Une plaque de verre dans une vue : elle redessine, déformée, la {@link GlassSource} placée derrière.
 *
 * Android 13+ : réfraction, teinte et reflets par shader ({@link GlassShader}).
 * Liquid Glass inactif ou Android 12 et moins : couleur unie, sans imitation.
 */
final class GlassPane implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {

    private static final String TAG = "LiquidGlass";
    static final float DEFAULT_BEVEL_DP = 24f;
    private static final float BLUR_DP = 0.8f;

    /** Compilation du shader refusée une fois par l'appareil : on n'insiste pas. */
    private static boolean shaderBroken = false;

    /** Négatif : pilule (moitié du petit côté). */
    float cornerRadius = -1f;
    float frost;
    float bevel;
    float density = 1f;
    /** Panneau épais, ou bouton lisse. */
    boolean raised;
    private int tint;
    private final Paint flatPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Nullable private View host;
    @Nullable private GlassSource source;
    /** Le panneau de verre sous celui-ci. */
    @Nullable private GlassPane panel;
    private Object node;                // RenderNode
    private Object shader;              // RuntimeShader (API 33+), compilé une seule fois
    private int effectWidth = -1;
    private int effectHeight = -1;
    private final int[] hostPosition = new int[2];
    private final int[] sourcePosition = new int[2];
    private int lastDx = Integer.MIN_VALUE;
    private int lastDy = Integer.MIN_VALUE;

    void setColors(int tint, int flat) {
        flatPaint.setColor(flat);
        if (tint == this.tint) return;
        this.tint = tint;
        effectWidth = -1;
    }

    /** La vue qui porte le verre. Sans effet si c'est déjà elle. */
    void attachTo(@Nullable View view) {
        if (view == host) return;
        if (host != null) {
            host.removeOnAttachStateChangeListener(this);
            onViewDetachedFromWindow(host);
        }
        host = view;
        if (view == null) return;
        view.addOnAttachStateChangeListener(this);
        if (view.isAttachedToWindow()) onViewAttachedToWindow(view);
    }

    @Override
    public void onViewAttachedToWindow(View view) {
        source = findNearestSource(view);
        panel = findPanel(view);
        effectWidth = -1;
        view.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
        view.getViewTreeObserver().removeOnPreDrawListener(this);
        source = null;
        panel = null;
    }

    @Nullable
    private static GlassPane findPanel(View view) {
        for (ViewParent p = view.getParent(); p instanceof View; p = p.getParent()) {
            if (p instanceof GlassFrameLayout) return ((GlassFrameLayout) p).pane();
        }
        return null;
    }

    /**
     * Un verre relit le fond directement, pas le panneau qui le porte : sans reprendre le voile et le
     * flou de ce panneau, un bouton laisserait voir le fond mieux que ce qui l'entoure.
     */
    private int tintOverPanel() {
        if (panel == null) return tint;
        int under = panel.tintOverPanel();
        float own = Color.alpha(tint) / 255f;
        float below = Color.alpha(under) / 255f * (1f - own);
        float total = own + below;
        if (total == 0f) return Color.TRANSPARENT;
        return Color.argb(Math.round(total * 255f),
                Math.round((Color.red(tint) * own + Color.red(under) * below) / total),
                Math.round((Color.green(tint) * own + Color.green(under) * below) / total),
                Math.round((Color.blue(tint) * own + Color.blue(under) * below) / total));
    }

    private float frostOverPanel() {
        return panel == null ? frost : Math.max(frost, panel.frostOverPanel());
    }

    /**
     * Un écran peut avoir sa propre source : elle passe avant celle de la fenêtre. On ne regarde que
     * les enfants directs de chaque parent, sinon on trouverait la source d'un autre écran, encore
     * présent le temps de la transition. Une source qui contient la vue ne compte pas.
     */
    @Nullable
    private static GlassSource findNearestSource(View view) {
        View from = view;
        for (ViewParent p = view.getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ViewGroup group = (ViewGroup) p;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child != from && child instanceof GlassSource) return (GlassSource) child;
            }
            from = group;
        }
        return null;
    }

    /** Avant chaque image : on redessine si le fond a changé ou si le verre a bougé. */
    @Override
    public boolean onPreDraw() {
        View view = host;
        if (view == null || source == null || !isLive() || view.getWidth() == 0 || !view.isShown()) return true;
        locate(view);
        int dx = hostPosition[0] - sourcePosition[0];
        int dy = hostPosition[1] - sourcePosition[1];
        if (dx != lastDx || dy != lastDy || source.isDirty()) view.invalidate();
        // Noté ici aussi : une vue qui ne se dessine pas redemanderait sinon une image sans fin.
        lastDx = dx;
        lastDy = dy;
        return true;
    }

    private static boolean isLive() {
        return GlassSettings.isSupported() && GlassSettings.isEnabled() && !shaderBroken;
    }

    private void locate(View view) {
        view.getLocationInWindow(hostPosition);
        source.getLocationInWindow(sourcePosition);
    }

    float radiusFor(int w, int h) {
        float max = Math.min(w, h) / 2f;
        return cornerRadius < 0 ? max : Math.min(cornerRadius, max);
    }

    void draw(Canvas canvas, Rect area, int alpha) {
        if (area.isEmpty()) return;
        if (isLive() && source != null && canvas.isHardwareAccelerated() && Api33.draw(this, canvas, area, alpha)) {
            return;
        }
        float r = radiusFor(area.width(), area.height());
        int color = flatPaint.getColor();
        if (alpha != 255) flatPaint.setAlpha(Color.alpha(color) * alpha / 255);
        canvas.drawRoundRect(area.left, area.top, area.right, area.bottom, r, r, flatPaint);
        flatPaint.setColor(color);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33 {

        static boolean draw(GlassPane g, Canvas canvas, Rect area, int alpha) {
            RenderNode backdrop = (RenderNode) g.source.node();
            if (backdrop == null || !backdrop.hasDisplayList()) return false;
            g.locate(g.host);
            g.lastDx = g.hostPosition[0] - g.sourcePosition[0];
            g.lastDy = g.hostPosition[1] - g.sourcePosition[1];

            RenderNode n = (RenderNode) g.node;
            if (n == null) {
                n = new RenderNode("Glass");
                g.node = n;
            }
            int w = area.width();
            int h = area.height();
            n.setPosition(area);
            n.setAlpha(alpha / 255f);
            if (g.effectWidth != w || g.effectHeight != h) {
                try {
                    n.setRenderEffect(createEffect(g, w, h));
                } catch (RuntimeException e) {
                    Log.e(TAG, "Shader refusé par l'appareil : verre opaque", e);
                    shaderBroken = true;
                    return false;
                }
                g.effectWidth = w;
                g.effectHeight = h;
            }
            // Verre agrandi ou réduit par une animation : on compense pour que le fond reste en place.
            float sx = 1f;
            float sy = 1f;
            View view = g.host;
            while (view != null) {
                sx *= view.getScaleX();
                sy *= view.getScaleY();
                view = view.getParent() instanceof View ? (View) view.getParent() : null;
            }
            RecordingCanvas recording = n.beginRecording(w, h);
            try {
                recording.translate(-area.left, -area.top);
                if (sx > 0f && sy > 0f && (sx != 1f || sy != 1f)) recording.scale(1f / sx, 1f / sy);
                recording.translate(-g.lastDx, -g.lastDy);
                recording.drawRenderNode(backdrop);
            } finally {
                n.endRecording();
            }
            canvas.drawRenderNode(n);
            return true;
        }

        private static RenderEffect createEffect(GlassPane g, int w, int h) {
            RuntimeShader s = (RuntimeShader) g.shader;
            if (s == null) {
                s = new RuntimeShader(GlassShader.SOURCE);
                g.shader = s;
            }
            float bevel = Math.min(g.bevel, Math.min(w, h) / 2f);
            s.setFloatUniform("size", w, h);
            s.setFloatUniform("radius", g.radiusFor(w, h));
            s.setFloatUniform("height", bevel);
            s.setFloatUniform("amount", bevel * (g.raised ? 1.6f : 0.6f));
            s.setFloatUniform("chroma", g.raised ? 0.5f : 0f);
            s.setFloatUniform("relief", g.raised ? 1f : 0f);
            s.setFloatUniform("saturation", 1.7f);
            int tint = g.tintOverPanel();
            s.setFloatUniform("tint", Color.red(tint) / 255f, Color.green(tint) / 255f,
                    Color.blue(tint) / 255f, Color.alpha(tint) / 255f);
            s.setFloatUniform("rimWidth", (g.raised ? 1.5f : 1.2f) * g.density);
            s.setFloatUniform("rimWhite", 0.12f);
            s.setFloatUniform("shine", 1f);
            float blur = Math.max(BLUR_DP * g.density, g.frostOverPanel());
            return RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(s, "content"),
                    RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
        }
    }
}
