package io.github.glocus26.planque.glass;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.xmlpull.v1.XmlPullParser;

/**
 * Le verre en fond de n'importe quelle vue : bouton, pastille, champ. S'écrit en XML avec
 * {@code <drawable class="…GlassDrawable" />}, seul ou dans un layer-list, pas dans un selector.
 * Sa couleur suit l'état de la vue ; une teinte transparente ne dessine rien.
 */
@Keep // Créé par son nom depuis le XML.
public final class GlassDrawable extends Drawable {

    private final GlassPane pane = new GlassPane();
    private ColorStateList tint = ColorStateList.valueOf(Color.TRANSPARENT);
    private ColorStateList flat = tint;
    private boolean visible;
    private int alpha = 255;

    @Override
    public void inflate(@NonNull Resources r, @NonNull XmlPullParser parser, @NonNull AttributeSet attrs,
            @Nullable Resources.Theme theme) {
        TypedArray a = theme == null
                ? r.obtainAttributes(attrs, R.styleable.GlassDrawable)
                : theme.obtainStyledAttributes(attrs, R.styleable.GlassDrawable, 0, 0);
        pane.density = r.getDisplayMetrics().density;
        pane.cornerRadius = a.getDimension(R.styleable.GlassDrawable_glassCornerRadius, -1f);
        pane.frost = a.getDimension(R.styleable.GlassDrawable_glassFrost, 0f);
        pane.bevel = a.getDimension(R.styleable.GlassDrawable_glassBevel, GlassPane.DEFAULT_BEVEL_DP * pane.density);
        ColorStateList colors = a.getColorStateList(R.styleable.GlassDrawable_glassTint);
        if (colors != null) tint = colors;
        ColorStateList flatColors = a.getColorStateList(R.styleable.GlassDrawable_glassFlatColor);
        flat = flatColors != null ? flatColors : tint;
        a.recycle();
        applyState(getState());
    }

    private void applyState(int[] state) {
        int color = tint.getColorForState(state, tint.getDefaultColor());
        visible = Color.alpha(color) != 0;
        pane.setColors(color, flat.getColorForState(state, flat.getDefaultColor()));
    }

    @Override
    public boolean isStateful() {
        return tint.isStateful() || flat.isStateful();
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        applyState(state);
        invalidateSelf();
        return true;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        // Sans teinte, rien à dessiner : inutile de surveiller le fond.
        pane.attachTo(visible ? host() : null);
        if (visible) pane.draw(canvas, getBounds(), alpha);
    }

    /** La vue, à travers les drawables qui contiennent celui-ci. */
    @Nullable
    private View host() {
        Callback owner = getCallback();
        while (owner instanceof Drawable) owner = ((Drawable) owner).getCallback();
        return owner instanceof View ? (View) owner : null;
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        outline.setRoundRect(getBounds(), pane.radiusFor(getBounds().width(), getBounds().height()));
        outline.setAlpha(0f);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter filter) {
        // La couleur vient de la teinte.
    }

    /** Encore demandé par Android 9 et moins. */
    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
