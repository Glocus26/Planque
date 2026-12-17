package io.github.glocus26.planque.glass;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

/** Un panneau en verre, posé au-dessus d'une {@link GlassSource} de la même fenêtre. Voir {@link GlassPane}. */
public class GlassFrameLayout extends FrameLayout {

    private final GlassPane pane = new GlassPane();
    private final Rect area = new Rect();
    private final boolean pressable;

    public GlassFrameLayout(Context context) { this(context, null); }

    public GlassFrameLayout(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        pane.density = getResources().getDisplayMetrics().density;
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.GlassFrameLayout);
        pane.cornerRadius = a.getDimension(R.styleable.GlassFrameLayout_glassCornerRadius, -1f);
        pressable = a.getBoolean(R.styleable.GlassFrameLayout_glassPressable, false);
        pane.raised = !pressable;
        pane.frost = a.getDimension(R.styleable.GlassFrameLayout_glassFrost, 0f);
        pane.bevel = a.getDimension(R.styleable.GlassFrameLayout_glassBevel,
                GlassPane.DEFAULT_BEVEL_DP * pane.density);
        pane.setColors(
                a.getColor(R.styleable.GlassFrameLayout_glassTint, context.getColor(R.color.glass_tint)),
                a.getColor(R.styleable.GlassFrameLayout_glassFlatColor, context.getColor(R.color.glass_flat)));
        a.recycle();
        pane.attachTo(this);

        setWillNotDraw(false);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        pane.radiusFor(view.getWidth(), view.getHeight()));
            }
        });
        setClipToOutline(true);
    }

    GlassPane pane() { return pane; }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        area.set(0, 0, w, h);
        invalidateOutline();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        pane.draw(canvas, area, 255);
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
}
