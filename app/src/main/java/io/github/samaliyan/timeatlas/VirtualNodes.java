package io.github.samaliyan.timeatlas;

import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

/**
 * Makes the parts of a hand-drawn view (days of a month, months of a year, cities in the planner) visible to
 * TalkBack as separate items that can be explored by touch, read and activated with a double tap.
 * The host view gives the items; this class does the platform plumbing.
 */
@SuppressWarnings("deprecation")   // obtain() is the documented way on API 26–29
final class VirtualNodes extends AccessibilityNodeProvider {

    interface Items {
        int count();

        void bounds(int index, Rect out);

        CharSequence label(int index);

        boolean selected(int index);

        /** Double tap on the item; true when something happened. */
        boolean click(int index);

        /** Swipe up / down with two fingers or the scroll gestures on the whole view (-1 or +1). */
        boolean scroll(int direction);
    }

    private static final int NONE = Integer.MIN_VALUE;
    private final View host;
    private final Items items;
    private final AccessibilityManager am;
    private int focused = NONE, hovered = NONE;
    private final Rect r = new Rect();
    private final int[] loc = new int[2];

    VirtualNodes(View host, Items items) {
        this.host = host;
        this.items = items;
        am = (AccessibilityManager) host.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
    }

    @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) {
        if (id == View.NO_ID) {
            AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(host);
            host.onInitializeAccessibilityNodeInfo(info);
            for (int i = 0; i < items.count(); i++) info.addChild(host, i);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            info.setScrollable(true);
            return info;
        }
        if (id < 0 || id >= items.count()) return null;
        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
        info.setSource(host, id);
        info.setParent(host);
        info.setPackageName(host.getContext().getPackageName());
        info.setClassName("android.widget.Button");
        info.setContentDescription(items.label(id));
        items.bounds(id, r);
        info.setBoundsInParent(r);
        host.getLocationOnScreen(loc);
        r.offset(loc[0], loc[1]);
        info.setBoundsInScreen(r);
        info.setEnabled(true);
        info.setVisibleToUser(true);
        info.setFocusable(true);
        info.setClickable(true);
        info.setSelected(items.selected(id));
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        if (focused == id) {
            info.setAccessibilityFocused(true);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS);
        } else {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS);
        }
        return info;
    }

    @Override public boolean performAction(int id, int action, Bundle args) {
        if (id == View.NO_ID) {
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return items.scroll(1);
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return items.scroll(-1);
            return host.performAccessibilityAction(action, args);
        }
        switch (action) {
            case AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS:
                if (focused == id) return false;
                if (focused != NONE) send(focused, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                focused = id;
                host.invalidate();
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                return true;
            case AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS:
                if (focused != id) return false;
                focused = NONE;
                host.invalidate();
                send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                return true;
            case AccessibilityNodeInfo.ACTION_CLICK:
                if (!items.click(id)) return false;
                send(id, AccessibilityEvent.TYPE_VIEW_CLICKED);
                return true;
            default:
                return false;
        }
    }

    /** Explore by touch: call from the host's dispatchHoverEvent. */
    boolean onHover(MotionEvent e) {
        if (am == null || !am.isEnabled() || !am.isTouchExplorationEnabled()) return false;
        int id = at(e.getX(), e.getY());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                if (id != hovered) {
                    int old = hovered;
                    hovered = id;
                    if (id != NONE) send(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER);
                    if (old != NONE) send(old, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                }
                return id != NONE;
            case MotionEvent.ACTION_HOVER_EXIT:
                if (hovered != NONE) send(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                hovered = NONE;
                return true;
            default:
                return false;
        }
    }

    /** The items changed (new month, new data): let TalkBack read them again. */
    void invalidate() {
        if (am == null || !am.isEnabled() || host.getParent() == null) return;
        AccessibilityEvent ev = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        ev.setContentChangeTypes(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
        host.onInitializeAccessibilityEvent(ev);
        host.getParent().requestSendAccessibilityEvent(host, ev);
    }

    private int at(float x, float y) {
        for (int i = 0; i < items.count(); i++) {
            items.bounds(i, r);
            if (r.contains((int) x, (int) y)) return i;
        }
        return NONE;
    }

    private void send(int id, int type) {
        if (am == null || !am.isEnabled() || host.getParent() == null) return;
        AccessibilityEvent ev = AccessibilityEvent.obtain(type);
        ev.setSource(host, id);
        ev.setPackageName(host.getContext().getPackageName());
        ev.setClassName("android.widget.Button");
        ev.setEnabled(true);
        CharSequence l = items.label(id);
        if (l != null) ev.getText().add(l);
        host.getParent().requestSendAccessibilityEvent(host, ev);
    }
}
