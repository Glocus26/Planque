package io.github.glocus26.planque.glass;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.ChecksSdkIntAtLeast;

/**
 * Liquid Glass : actif ou inactif, rien entre les deux. Inactif (choix du joueur, ou
 * Android 12 et moins), les verres deviennent des surfaces opaques.
 * À utiliser depuis le thread principal.
 */
public final class GlassSettings {

    private static boolean enabled = isSupported();

    private GlassSettings() {}

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Applique le choix et redessine les verres déjà affichés sous {@code root}. */
    public static void setEnabled(boolean value, View root) {
        boolean next = value && isSupported();
        if (next == enabled) return;
        enabled = next;
        redraw(root);
    }

    private static void redraw(View view) {
        view.invalidate();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) redraw(group.getChildAt(i));
        }
    }
}
