package io.github.glocus26.planque.glass;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.os.Build;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * Ce que le verre « voit » : ce conteneur enregistre le dessin de ses enfants dans un
 * RenderNode, que chaque {@link GlassFrameLayout} redessine sous lui, déformé.
 *
 * Un verre ne doit jamais être placé dans sa propre source : le nœud se contiendrait lui-même.
 */
public class GlassSource extends FrameLayout {

    private Object node;   // RenderNode (API 29+), typé Object pour les versions plus anciennes
    private final int fillColor;

    public GlassSource(Context context) { this(context, null); }

    public GlassSource(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.GlassSource);
        fillColor = a.getColor(R.styleable.GlassSource_glassFillColor, Color.TRANSPARENT);
        a.recycle();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (GlassSettings.isSupported() && GlassSettings.isEnabled()
                && canvas.isHardwareAccelerated() && getWidth() > 0 && getHeight() > 0) {
            recordAndDraw(canvas);
        } else {
            drawContent(canvas);
        }
    }

    private void drawContent(Canvas canvas) {
        if (Color.alpha(fillColor) != 0) canvas.drawColor(fillColor);
        super.dispatchDraw(canvas);
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void recordAndDraw(Canvas canvas) {
        RenderNode n = (RenderNode) node;
        if (n == null) {
            n = new RenderNode("GlassSource");
            node = n;
        }
        n.setPosition(0, 0, getWidth(), getHeight());
        RecordingCanvas recording = n.beginRecording(getWidth(), getHeight());
        try {
            drawContent(recording);
        } finally {
            n.endRecording();
        }
        canvas.drawRenderNode(n);
    }

    /** Dernier dessin enregistré, ou null avant le premier. */
    @Nullable
    Object node() { return node; }
}
