package io.github.glocus26.planque.glass;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * Un élément en verre, posé au-dessus d'une {@link GlassSource} de la même fenêtre.
 *
 * Android 13+ : réfraction, teinte et reflets par shader ({@link GlassShader}).
 * Liquid Glass inactif ou Android 12 et moins : surface opaque, sans imitation.
 */
public class GlassFrameLayout extends FrameLayout {

    private static final String TAG = "LiquidGlass";
    private static final float DEFAULT_BEVEL_DP = 24f;
    private static final float BLUR_DP = 0.8f;

    /** Compilation du shader refusée une fois par l'appareil : on n'insiste pas. */
    private static boolean shaderBroken = false;

    private final int sourceId;
    private final float cornerRadius;   // négatif : pilule (moitié de la hauteur)
    private final boolean pressable;
    private final float frost;
    private final float bevel;
    private final int tint;
    private final float density;
    private final Paint flatPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Nullable private GlassSource source;
    private Object node;                // RenderNode
    private Object shader;              // RuntimeShader (API 33+), compilé une seule fois
    private int effectWidth = -1;
    private int effectHeight = -1;
    private final int[] ownPosition = new int[2];
    private final int[] sourcePosition = new int[2];
    private int lastDx = Integer.MIN_VALUE;
    private int lastDy = Integer.MIN_VALUE;

    private final ViewTreeObserver.OnPreDrawListener backdropWatcher = () -> {
        redrawIfBackdropMoved();
        return true;
    };

    public GlassFrameLayout(Context context) { this(context, null); }

    public GlassFrameLayout(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.GlassFrameLayout);
        sourceId = a.getResourceId(R.styleable.GlassFrameLayout_glassSource, View.NO_ID);
        cornerRadius = a.getDimension(R.styleable.GlassFrameLayout_glassCornerRadius, -1f);
        pressable = a.getBoolean(R.styleable.GlassFrameLayout_glassPressable, false);
        frost = a.getDimension(R.styleable.GlassFrameLayout_glassFrost, 0f);
        bevel = a.getDimension(R.styleable.GlassFrameLayout_glassBevel, DEFAULT_BEVEL_DP * density);
        tint = a.getColor(R.styleable.GlassFrameLayout_glassTint, context.getColor(R.color.glass_tint));
        flatPaint.setColor(a.getColor(R.styleable.GlassFrameLayout_glassFlatColor,
                context.getColor(R.color.glass_flat)));
        a.recycle();

        setWillNotDraw(false);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), effectiveRadius());
            }
        });
        setClipToOutline(true);
    }

    private float effectiveRadius() {
        float max = Math.min(getWidth(), getHeight()) / 2f;
        return cornerRadius < 0 ? max : Math.min(cornerRadius, max);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (sourceId != View.NO_ID) {
            source = findNearestSource();
        }
        getViewTreeObserver().addOnPreDrawListener(backdropWatcher);
    }

    /**
     * Un écran peut avoir sa propre source, du même identifiant : elle passe avant celle de la fenêtre.
     * On ne regarde que les enfants directs de chaque parent, sinon on trouverait la source d'un
     * autre écran, encore présent le temps de la transition.
     */
    @Nullable
    private GlassSource findNearestSource() {
        for (ViewParent p = getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ViewGroup group = (ViewGroup) p;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getId() == sourceId && child instanceof GlassSource) return (GlassSource) child;
            }
        }
        return null;
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(backdropWatcher);
        source = null;
        super.onDetachedFromWindow();
    }

    /** Avant chaque image : on redessine si le fond a changé ou si le verre a bougé. */
    private void redrawIfBackdropMoved() {
        if (source == null || !GlassSettings.isEnabled() || getWidth() == 0 || !isShown()) return;
        getLocationInWindow(ownPosition);
        source.getLocationInWindow(sourcePosition);
        int dx = ownPosition[0] - sourcePosition[0];
        int dy = ownPosition[1] - sourcePosition[1];
        if (dx != lastDx || dy != lastDy || source.isDirty()) invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        effectWidth = -1;
        invalidateOutline();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (GlassSettings.isSupported() && GlassSettings.isEnabled() && !shaderBroken
                && source != null && canvas.isHardwareAccelerated() && Api33.draw(this, canvas, w, h)) {
            return;
        }
        float r = effectiveRadius();
        canvas.drawRoundRect(0, 0, w, h, r, r, flatPaint);
    }

    /** Le verre « gonfle » légèrement sous le doigt. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (pressable && isEnabled() && GlassSettings.isEnabled()) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                animateScale(1.04f, 160);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                animateScale(1f, 280);
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private void animateScale(float scale, long duration) {
        animate().scaleX(scale).scaleY(scale).setDuration(duration)
                .setInterpolator(new OvershootInterpolator(2f)).start();
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33 {

        static boolean draw(GlassFrameLayout g, Canvas canvas, int w, int h) {
            RenderNode backdrop = (RenderNode) g.source.node();
            if (backdrop == null || !backdrop.hasDisplayList()) return false;
            g.getLocationInWindow(g.ownPosition);
            g.source.getLocationInWindow(g.sourcePosition);
            g.lastDx = g.ownPosition[0] - g.sourcePosition[0];
            g.lastDy = g.ownPosition[1] - g.sourcePosition[1];

            RenderNode n = (RenderNode) g.node;
            if (n == null) {
                n = new RenderNode("Glass");
                g.node = n;
            }
            n.setPosition(0, 0, w, h);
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
            RecordingCanvas recording = n.beginRecording(w, h);
            try {
                // Verre agrandi par l'appui : on compense pour que le fond reste en place.
                float sx = g.getScaleX();
                float sy = g.getScaleY();
                if (sx != 1f || sy != 1f) {
                    recording.translate(w / 2f, h / 2f);
                    recording.scale(1f / sx, 1f / sy);
                    recording.translate(-w / 2f * sx, -h / 2f * sy);
                }
                recording.translate(-g.lastDx, -g.lastDy);
                recording.drawRenderNode(backdrop);
            } finally {
                n.endRecording();
            }
            canvas.drawRenderNode(n);
            return true;
        }

        private static RenderEffect createEffect(GlassFrameLayout g, int w, int h) {
            RuntimeShader s = (RuntimeShader) g.shader;
            if (s == null) {
                s = new RuntimeShader(GlassShader.SOURCE);
                g.shader = s;
            }
            float bevel = Math.min(g.bevel, Math.min(w, h) / 2f);
            s.setFloatUniform("size", w, h);
            s.setFloatUniform("radius", g.effectiveRadius());
            s.setFloatUniform("height", bevel);
            s.setFloatUniform("amount", bevel * 1.6f);
            s.setFloatUniform("chroma", 0.9f);
            s.setFloatUniform("saturation", 1.7f);
            s.setFloatUniform("tint", Color.red(g.tint) / 255f, Color.green(g.tint) / 255f,
                    Color.blue(g.tint) / 255f, Color.alpha(g.tint) / 255f);
            s.setFloatUniform("rimWidth", 1.5f * g.density);
            s.setFloatUniform("rimWhite", 0.12f);
            s.setFloatUniform("shine", 1f);
            float blur = Math.max(BLUR_DP * g.density, g.frost);
            return RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(s, "content"),
                    RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
        }
    }
}
