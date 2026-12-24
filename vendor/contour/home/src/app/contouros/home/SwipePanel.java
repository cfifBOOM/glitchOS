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
 * 3-mode gesture panel:
 * - SWIPE_LEFT (0): Windows Mobile horizontal swipe right-to-left to All Apps.
 * - SWIPE_UP   (1): Classic Android bottom-up swipe to open All Apps drawer (grid/list).
 * - SWIPE_NONE (2): Swipe disabled (locked tile board).
 */
final class SwipePanel extends FrameLayout {
    interface Listener { void onPageChanged(int page); }

    private final int slop;
    private final int minFlingVel;
    private int gestureMode = ChoiceProfile.SWIPE_LEFT;
    private float downX, downY, dragStartOffset, offset;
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

    void setGestureMode(int mode) {
        this.gestureMode = ChoiceProfile.clampChoice(mode);
        if (this.gestureMode == ChoiceProfile.SWIPE_NONE && page != 0) showPage(0, false);
        else applyOffset(-page * span());
    }

    void setListener(Listener listener) { this.listener = listener; }
    int currentPage() { return page; }

    private boolean isVertical() { return gestureMode == ChoiceProfile.SWIPE_UP; }
    private int span() { return Math.max(1, isVertical() ? getHeight() : getWidth()); }

    void showPage(int target, boolean animate) {
        int clamped = (gestureMode == ChoiceProfile.SWIPE_NONE || target <= 0) ? 0 : 1;
        int prev = page;
        page = clamped;
        float goal = -clamped * span();
        if (snapAnim != null) { snapAnim.cancel(); snapAnim = null; }
        if (!animate || span() <= 1) {
            applyOffset(goal);
        } else {
            snapAnim = ValueAnimator.ofFloat(offset, goal);
            snapAnim.setDuration(220L);
            snapAnim.setInterpolator(new DecelerateInterpolator(2f));
            snapAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    applyOffset((Float) a.getAnimatedValue());
                }
            });
            snapAnim.start();
        }
        if (prev != page && listener != null) listener.onPageChanged(page);
    }

    private void applyOffset(float v) {
        int s = isVertical() ? getHeight() : getWidth();
        float minV = s > 0 ? -s : 0f;
        offset = Math.max(minV, Math.min(0f, v));
        if (getChildCount() > 0) {
            View c0 = getChildAt(0);
            c0.setTranslationX(isVertical() ? 0f : offset);
            c0.setTranslationY(0f);
            c0.setAlpha(isVertical() ? Math.max(0.25f, 1f + (offset / Math.max(1f, s)) * 0.75f) : 1f);
        }
        if (getChildCount() > 1) {
            View c1 = getChildAt(1);
            if (isVertical()) {
                c1.setTranslationX(0f);
                c1.setTranslationY(offset + s);
                c1.setVisibility(offset < -1f ? VISIBLE : INVISIBLE);
            } else {
                c1.setTranslationY(0f);
                c1.setTranslationX(offset + s);
                c1.setVisibility(VISIBLE);
            }
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).layout(0, 0, w, h);
        }
        if (!dragging && snapAnim == null) applyOffset(-page * (isVertical() ? h : w));
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (gestureMode == ChoiceProfile.SWIPE_NONE) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            dragStartOffset = offset;
            dragging = false;
            if (snapAnim != null) { snapAnim.cancel(); snapAnim = null; }
            resetTracker(e);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (tracker != null) tracker.addMovement(e);
            float dx = e.getX() - downX, dy = e.getY() - downY;
            if (!isVertical()) {
                boolean validDir = (page == 0 && dx < -slop) || (page == 1 && dx > slop);
                if (validDir && Math.abs(dx) > Math.abs(dy) * 1.35f) {
                    dragging = true;
                    downX = e.getX();
                    dragStartOffset = offset;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
            } else {
                boolean childCanScroll = false;
                if (page == 0 && dy < -slop && getChildCount() > 0) {
                    // Allow swipe up from bottom 25% of screen anytime, or anywhere when ScrollView is at bottom.
                    boolean inBottomZone = downY > getHeight() * 0.72f;
                    childCanScroll = !inBottomZone && getChildAt(0).canScrollVertically(1);
                } else if (page == 1 && dy > slop && getChildCount() > 1) {
                    childCanScroll = canAnyChildScrollUp(getChildAt(1));
                }
                boolean validDir = (page == 0 && dy < -slop) || (page == 1 && dy > slop);
                if (validDir && !childCanScroll && Math.abs(dy) > Math.abs(dx) * 1.35f) {
                    dragging = true;
                    downY = e.getY();
                    dragStartOffset = offset;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            releaseTracker();
        }
        return false;
    }

    private static boolean canAnyChildScrollUp(View v) {
        if (v.canScrollVertically(-1)) return true;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (canAnyChildScrollUp(vg.getChildAt(i))) return true;
            }
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!dragging) return super.onTouchEvent(e);
        if (tracker != null) tracker.addMovement(e);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            float delta = isVertical() ? (e.getY() - downY) : (e.getX() - downX);
            applyOffset(dragStartOffset + delta);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float v = 0f;
            if (tracker != null) {
                tracker.computeCurrentVelocity(1000);
                v = isVertical() ? tracker.getYVelocity() : tracker.getXVelocity();
            }
            releaseTracker();
            dragging = false;
            int s = span();
            int next;
            if (v < -minFlingVel) next = 1;
            else if (v > minFlingVel) next = 0;
            else next = (-offset > s * 0.28f) ? 1 : 0;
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
