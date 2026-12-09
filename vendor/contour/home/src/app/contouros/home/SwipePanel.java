package app.contouros.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/**
 * Windows Mobile style 2-page horizontal pager:
 * Page 0 = Home tile grid, Page 1 = All Apps list to the right.
 * Swiping right-to-left anywhere on Home drags both pages smoothly with the finger.
 */
final class SwipePanel extends FrameLayout {
    interface Listener { void onPageChanged(int page); }

    private final int slop;
    private final int minFlingVel;
    private float downX, downY, dragStartOffset, offsetX;
    private boolean dragging;
    private int page;
    private VelocityTracker tracker;
    private ValueAnimator snapAnim;
    private Listener listener;

    SwipePanel(Context c) {
        super(c);
        ViewConfiguration vc = ViewConfiguration.get(c);
        slop = vc.getScaledTouchSlop();
        minFlingVel = vc.getScaledMinimumFlingVelocity() * 2;
    }

    void setListener(Listener listener) { this.listener = listener; }
    int currentPage() { return page; }

    void showPage(int target, boolean animate) {
        int clamped = target <= 0 ? 0 : 1;
        int prev = page;
        page = clamped;
        float goal = -clamped * getWidth();
        if (snapAnim != null) { snapAnim.cancel(); snapAnim = null; }
        if (!animate || getWidth() <= 0) {
            applyOffset(goal);
        } else {
            snapAnim = ValueAnimator.ofFloat(offsetX, goal);
            snapAnim.setDuration(220L);
            snapAnim.setInterpolator(new DecelerateInterpolator(2f));
            snapAnim.addUpdateListener(a -> applyOffset((Float) a.getAnimatedValue()));
            snapAnim.start();
        }
        if (prev != page && listener != null) listener.onPageChanged(page);
    }

    private void applyOffset(float x) {
        int w = getWidth();
        float minX = w > 0 ? -w : 0f;
        offsetX = Math.max(minX, Math.min(0f, x));
        if (getChildCount() > 0) getChildAt(0).setTranslationX(offsetX);
        if (getChildCount() > 1) getChildAt(1).setTranslationX(offsetX + w);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.layout(0, 0, w, h);
        }
        if (!dragging && snapAnim == null) applyOffset(-page * w);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            dragStartOffset = offsetX;
            dragging = false;
            if (snapAnim != null) { snapAnim.cancel(); snapAnim = null; }
            resetTracker(e);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (tracker != null) tracker.addMovement(e);
            float dx = e.getX() - downX, dy = e.getY() - downY;
            boolean validDir = (page == 0 && dx < -slop) || (page == 1 && dx > slop);
            if (validDir && Math.abs(dx) > Math.abs(dy) * 1.35f) {
                dragging = true;
                downX = e.getX();
                dragStartOffset = offsetX;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            releaseTracker();
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!dragging) return super.onTouchEvent(e);
        if (tracker != null) tracker.addMovement(e);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            applyOffset(dragStartOffset + (e.getX() - downX));
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float vx = 0f;
            if (tracker != null) {
                tracker.computeCurrentVelocity(1000);
                vx = tracker.getXVelocity();
            }
            releaseTracker();
            dragging = false;
            int w = Math.max(1, getWidth());
            int next = page;
            if (vx < -minFlingVel) next = 1;
            else if (vx > minFlingVel) next = 0;
            else next = (-offsetX > w * 0.30f) ? 1 : 0;
            showPage(next, true);
        }
        return true;
    }

    private void resetTracker(MotionEvent e) {
        releaseTracker();
        tracker = VelocityTracker.obtain();
        tracker.addMovement(e);
    }

    private void releaseTracker() {
        if (tracker != null) { tracker.recycle(); tracker = null; }
    }
}
