/**
 * PixelBoard - Gboard Enhancement Mod
 *
 * Maintained and customized by Akshay Kadam (@Akshayykadam)
 * Repository: https://github.com/Akshayykadam/PixelBoard
 * Licensed under the GNU General Public License v3.0 (GPLv3)
 */
package com.akshaykadam.pixelboard.extension.rambler;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Keeps Gboard's own Rambler minimize key next to the finish key on the right side instead of replacing the close key.
 *
 * <p>With the AL toolbar off, stock Gboard swaps the Rambler close key for a minimize key that
 * collapses the keyboard into the floating voice toolbar. The patch keeps the close key and moves
 * the minimize key into the header's end extra key slot (or start extra key slot as fallback),
 * ensuring 6dp start padding, collapsing the opposite unused extra slot, and aligning the
 * center banner cleanly with the left close button.</p>
 */
public final class GboardRamblerMinimizeKeyRuntime {
    private static final String START_EXTRA_KEY_NAME = "key_pos_header_start_extra_key";
    private static final String END_EXTRA_KEY_NAME = "key_pos_header_end_extra_key";
    private static final Map<ViewGroup, Boolean> bannerListeners =
            Collections.synchronizedMap(new WeakHashMap<ViewGroup, Boolean>());
    private static final Map<ViewGroup, Boolean> bannerParentListeners =
            Collections.synchronizedMap(new WeakHashMap<ViewGroup, Boolean>());

    private static int minimizeKeySlotId;
    private static int oppositeSlotId;
    private static boolean minimizeKeyPlaced;

    private GboardRamblerMinimizeKeyRuntime() {
    }

    /** Returns the active minimize key slot ID while placed, or 0 otherwise. */
    public static int activeMinimizeKeySlotId() {
        return minimizeKeyPlaced ? minimizeKeySlotId : 0;
    }

    /** Returns the slot for the minimize key, or 0 to keep Gboard's stock placement. */
    public static int placeMinimizeKey() {
        int id = resolveMinimizeKeySlotId(null);
        minimizeKeyPlaced = id != 0;
        return id;
    }

    /** Returns the slot to clear when the Rambler header is torn down, or 0 if nothing was placed. */
    public static int clearMinimizeKey() {
        if (!minimizeKeyPlaced) {
            return 0;
        }
        minimizeKeyPlaced = false;
        return resolveMinimizeKeySlotId(null);
    }

    /**
     * Undoes the Rambler header's hiding of non-Rambler slots for the minimize key slot,
     * collapses the opposite unused extra key slot, and fits long banner text cleanly.
     */
    public static void revealMinimizeKey(ViewGroup header) {
        if (!minimizeKeyPlaced || header == null) {
            return;
        }
        Context context = header.getContext();
        int id = resolveMinimizeKeySlotId(context);
        if (id == 0) {
            return;
        }
        View key = header.findViewById(id);
        if (key != null) {
            key.animate().cancel();
            key.setAlpha(1.0f);
            key.setVisibility(View.VISIBLE);
            int minPadStart = Math.round(6f * key.getResources().getDisplayMetrics().density);
            if (key.getPaddingStart() < minPadStart) {
                key.setPaddingRelative(minPadStart, key.getPaddingTop(),
                        key.getPaddingEnd(), key.getPaddingBottom());
            }
        }
        int otherId = oppositeSlotId;
        if (otherId != 0 && otherId != id) {
            View otherSlot = header.findViewById(otherId);
            if (otherSlot != null && otherSlot != key && otherSlot.getVisibility() != View.GONE) {
                otherSlot.animate().cancel();
                otherSlot.setAlpha(0f);
                otherSlot.setVisibility(View.GONE);
            }
        }
        if (!bannerListeners.containsKey(header)) {
            bannerListeners.put(header, Boolean.TRUE);
            header.addOnLayoutChangeListener((v, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> fitRamblerBanner(header));
        }
        fitRamblerBanner(header);
        header.post(() -> fitRamblerBanner(header));
    }

    private static void fitRamblerBanner(ViewGroup header) {
        if (!minimizeKeyPlaced || header == null) {
            return;
        }
        HorizontalScrollView scrollView = findVisibleHorizontalScrollView(header);
        if (scrollView == null) {
            return;
        }
        alignRamblerBanner(scrollView);
    }

    /**
     * Left-aligns the Rambler banner view inside its FrameLayout slot without changing font size,
     * clearing any asymmetric parent horizontal padding added by StatusViewController.
     */
    public static void alignRamblerBanner(View bannerView) {
        if (bannerView == null) {
            return;
        }
        float density = bannerView.getResources().getDisplayMetrics().density;
        if (bannerView.getPaddingLeft() != 0 || bannerView.getPaddingRight() != 0) {
            bannerView.setPadding(0, bannerView.getPaddingTop(), 0, bannerView.getPaddingBottom());
        }
        if (bannerView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bannerView.getLayoutParams();
            int wantedEnd = minimizeKeyPlaced ? Math.round(4f * density) : 0;
            int wantedGravity = Gravity.START | Gravity.CENTER_VERTICAL;
            if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT
                    || lp.gravity != wantedGravity
                    || lp.getMarginStart() != 0
                    || lp.getMarginEnd() != wantedEnd) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.gravity = wantedGravity;
                lp.setMarginStart(0);
                lp.setMarginEnd(wantedEnd);
                bannerView.setLayoutParams(lp);
            }
        }
        if (bannerView instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) bannerView;
            vg.setClipChildren(true);
            vg.setClipToPadding(true);
        }
        if (bannerView.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) bannerView.getParent();
            clearBannerParentHorizontalPadding(parent);
            parent.post(() -> clearBannerParentHorizontalPadding(parent));
            if (!bannerParentListeners.containsKey(parent)) {
                bannerParentListeners.put(parent, Boolean.TRUE);
                parent.addOnLayoutChangeListener((v, left, top, right, bottom,
                        oldLeft, oldTop, oldRight, oldBottom) -> {
                    if (parent.getPaddingLeft() != 0 || parent.getPaddingRight() != 0) {
                        parent.post(() -> clearBannerParentHorizontalPadding(parent));
                    }
                });
            }
            parent.setClipChildren(true);
            parent.setClipToPadding(true);
            if (parent.getParent() instanceof ViewGroup) {
                ((ViewGroup) parent.getParent()).setClipChildren(true);
            }
        }
    }

    private static void clearBannerParentHorizontalPadding(ViewGroup parent) {
        if (parent == null) {
            return;
        }
        if (parent.getPaddingLeft() != 0 || parent.getPaddingRight() != 0) {
            parent.setPadding(0, parent.getPaddingTop(), 0, parent.getPaddingBottom());
        }
    }

    private static HorizontalScrollView findVisibleHorizontalScrollView(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return null;
        }
        if (view instanceof HorizontalScrollView) {
            return (HorizontalScrollView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                HorizontalScrollView found = findVisibleHorizontalScrollView(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static int resolveMinimizeKeySlotId(Context context) {
        if (minimizeKeySlotId != 0) {
            return minimizeKeySlotId;
        }
        Context target = context != null ? context : GboardRambler1803OfficialSelectionRuntime.applicationContext();
        if (target == null) {
            return 0;
        }
        try {
            String pkg = target.getPackageName();
            int startId = target.getResources().getIdentifier(START_EXTRA_KEY_NAME, "id", pkg);
            int endId = target.getResources().getIdentifier(END_EXTRA_KEY_NAME, "id", pkg);
            if (endId != 0) {
                minimizeKeySlotId = endId;
                oppositeSlotId = startId;
            } else {
                minimizeKeySlotId = startId;
                oppositeSlotId = 0;
            }
        } catch (Throwable ignored) {
            minimizeKeySlotId = 0;
            oppositeSlotId = 0;
        }
        return minimizeKeySlotId;
    }

    static void resetForTests() {
        minimizeKeySlotId = 0;
        oppositeSlotId = 0;
        minimizeKeyPlaced = false;
    }

    static void seedSlotKeyIdForTests(int id) {
        minimizeKeySlotId = id;
    }

    static void seedEndExtraKeyIdForTests(int id) {
        seedSlotKeyIdForTests(id);
    }
}
