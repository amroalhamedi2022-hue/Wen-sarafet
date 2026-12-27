package app.wensarafet.tracker;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Point;
import android.os.PowerManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * Ported optical choreography from the isolated 1.8.8-sandbox.
 * Strictly view-local state: NEVER computes money, changes a stored preference,
 * or supplies new financial destinations. Original tab click handlers remain
 * the only route from a completed horizontal swipe.
 *
 * This class can be absent/disabled without altering any app function.
 */
public final class WenScreenVisualMotion {
    private static final PathInterpolator SOFT = new PathInterpolator(.18f,.78f,.22f,1f);
    private static final PathInterpolator RELEASE = new PathInterpolator(.2f,.8f,.2f,1f);
    static final String PRIMARY_SCROLL_TAG = "wen_primary_scroll";
    static final String PRIMARY_DOCK_TAG = "wen_primary_dock";
    private static final int HOME = 0, LAST_TAB = 3;
    private final Context context;
    private TextView[] originalTabs;
    private int lastPrimaryTab = -1;
    private boolean firstPrimaryIcons = true;
    private boolean fabOpening;
    private boolean currentIsFabPage;
    private int fabOriginX, fabOriginY, fabRadius;
    private int visualGeneration;
    private boolean tracking, dragging;
    private float startX, startY;
    private int swipeStartTab;
    private float swipeProgress;
    private ValueAnimator pageAnimator;
    private float committedProgress;
    private View previewPage;
    private int previewTarget=-1;
    private int dragDirection;
    private FrameLayout previewHost;
    private View swipeDock;
    private int dockBackgroundAlpha = 255;
    private boolean swallowGesture;
    private final android.graphics.RenderEffect[] blurCache=new android.graphics.RenderEffect[15];
    private static void clearOptics(View view){
        if(view==null)return;
        view.setRenderEffect(null);
        view.setClipBounds(null);
        view.setTranslationX(0f);view.setTranslationY(0f);
        view.setScaleX(1f);view.setScaleY(1f);view.setAlpha(1f);
    }
    private void blurBelow(View view,float progress){
        if(view==null)return;
        float p=Math.max(0f,Math.min(1f,progress));
        int step=Math.round(14*p);
        try{
            if(step==0){view.setRenderEffect(null);return;}
            if(blurCache[step]==null){
                float radius=Ui.dp(context,step);
                blurCache[step]=android.graphics.RenderEffect.createBlurEffect(radius,radius,android.graphics.Shader.TileMode.CLAMP);
            }
            view.setRenderEffect(blurCache[step]);
        }catch(RuntimeException ignored){view.setRenderEffect(null);}
    }

    private void blurSwipeContent(View screen, float progress) {
        if (screen != null) blurBelow(screen.findViewWithTag(PRIMARY_SCROLL_TAG), progress);
    }

    public WenScreenVisualMotion(Context context) { this.context = context; }

    private boolean animate() {
        if (!ValueAnimator.areAnimatorsEnabled()) return false;
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return power == null || !power.isPowerSaveMode();
    }

    public void captureOriginalTabs(TextView home, TextView transactions, TextView debts,
                                    TextView analytics) {
        // The exact TextViews already have the 1.8.8 click callbacks attached.
        originalTabs = new TextView[]{home, transactions, debts, analytics};
    }

    public void markFabTap(View fab, FrameLayout root) {
        if (fab == null || root == null) return;
        int[] position = new int[2];
        int[] origin = new int[2];
        fab.getLocationOnScreen(position);
        root.getLocationOnScreen(origin);
        fabOriginX = position[0] - origin[0] + fab.getWidth() / 2;
        fabOriginY = position[1] - origin[1] + fab.getHeight() / 2;
        fabRadius = Math.max(1, Math.min(fab.getWidth(), fab.getHeight()) / 2);
        fabOpening = true;
    }

    /** True only while the shared FAB reveal (or its reverse) owns the screen. */
    public boolean hasFabTransition() { return fabOpening || currentIsFabPage; }

    private static void removeIfAttached(FrameLayout host, View oldView) {
        if (oldView != null && oldView.getParent() == host) {
            oldView.animate().cancel();
            host.removeView(oldView);
        }
    }

    private static void showImmediately(FrameLayout host, View previous, View next) {
        next.animate().cancel();
        clearOptics(next);
        if(previous!=null)clearOptics(previous);
        next.setVisibility(View.VISIBLE);
        next.setAlpha(1f);
        next.setTranslationX(0f);
        next.setTranslationY(0f);
        next.setScaleX(1f);
        next.setScaleY(1f);
        removeIfAttached(host, previous);
    }

    private void playReveal(FrameLayout host, View outgoing, View incoming,
                            boolean closing, int token) {
        final View animated = closing ? outgoing : incoming;
        if (animated == null || !animate()) {
            showImmediately(host, outgoing, incoming);
            return;
        }
        incoming.setAlpha(1f);
        incoming.setTranslationX(0f);
        incoming.setTranslationY(0f);
        incoming.setVisibility(closing ? View.VISIBLE : View.INVISIBLE);
        animated.post(() -> {
            if (token != visualGeneration || animated.getParent() != host
                    || animated.getWidth() == 0 || animated.getHeight() == 0
                    || !animate()) {
                if (token == visualGeneration) showImmediately(host, outgoing, incoming);
                return;
            }
            int cx = Math.max(0, Math.min(animated.getWidth(), fabOriginX));
            int cy = Math.max(0, Math.min(animated.getHeight(), fabOriginY));
            float r = (float) Math.hypot(Math.max(cx, animated.getWidth()-cx),
                    Math.max(cy, animated.getHeight()-cy));
            try {
                Animator reveal = ViewAnimationUtils.createCircularReveal(animated, cx, cy,
                        closing ? r : fabRadius, closing ? fabRadius : r);
                reveal.setDuration(265L);
                reveal.setInterpolator(SOFT);
                final boolean[] cleaned = {false};
                AnimatorListenerAdapter clean = new AnimatorListenerAdapter() {
                    private void finish() {
                        if (cleaned[0]) return;
                        cleaned[0] = true;
                        if (token == visualGeneration)
                            showImmediately(host, outgoing, incoming);
                    }
                    @Override public void onAnimationEnd(Animator animation) { finish(); }
                    @Override public void onAnimationCancel(Animator animation) { finish(); }
                };
                reveal.addListener(clean);
                incoming.setVisibility(View.VISIBLE);
                reveal.start();
            } catch (RuntimeException | LinkageError unavailable) {
                // A broken OEM shader never leaves an invisible finance screen.
                showImmediately(host, outgoing, incoming);
            }
        });
    }

    private void introIcons(View page) {
        if (!firstPrimaryIcons) return;
        firstPrimaryIcons = false;
        if (!animate()) return;
        String[] tags = {"wen_intro_header_accounts","wen_intro_header_settings",
                "wen_intro_nav_0","wen_intro_nav_1","wen_intro_nav_2",
                "wen_intro_nav_3","wen_intro_fab"};
        ArrayList<View> icons = new ArrayList<>();
        for (String tag : tags) {
            View item = page.findViewWithTag(tag);
            if (item == null) continue;
            item.animate().cancel();
            item.setAlpha(.88f);
            item.setScaleX(.95f);
            item.setScaleY(.95f);
            item.setTranslationY(Ui.dp(context,3));
            icons.add(item);
        }
        page.postOnAnimation(() -> {
            if (!page.isAttachedToWindow()) return;
            for (int i=0; i<icons.size(); i++) {
                View icon = icons.get(i);
                if (icon.isAttachedToWindow())
                    icon.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .translationY(0f).setStartDelay(i*14L).setDuration(190L)
                            .setInterpolator(RELEASE).start();
            }
        });
    }

    /**
     * Called solely after the original Activity has attached the new view.
     * Return true only when we fully own visual cleanup of the previous view.
     */
    public boolean transition(FrameLayout host, View previous, View next,
                              boolean targetPrimary, int tab) {
        // Legacy themes opt in only for the FAB reveal requested by the owner;
        // their existing tab/page motion remains otherwise unchanged.
        if(host==null||next==null)return false;
        final int token=++visualGeneration;
        if(pageAnimator!=null){pageAnimator.cancel();pageAnimator=null;}
        discardPreview();
        blurSwipeContent(previous, 0f);
        if(previous!=null){previous.animate().cancel();clearOptics(previous);}
        if(!targetPrimary&&!hasFabTransition()){committedProgress=0f;return false;}
        if (!animate()) {
            committedProgress=0f;
            if (fabOpening) currentIsFabPage = true;
            else if (targetPrimary) currentIsFabPage = false;
            fabOpening = false;
            if (targetPrimary) lastPrimaryTab = tab;
            showImmediately(host, previous, next);
            return true;
        }
        if (fabOpening) {
            fabOpening = false;
            currentIsFabPage = true;
            playReveal(host, previous, next, false, token);
            return true;
        }
        if (currentIsFabPage && targetPrimary && previous != null) {
            currentIsFabPage = false;
            lastPrimaryTab = tab;
            // Reverse: place the home page BEHIND the existing add form.
            host.removeView(next);
            host.addView(next, 0, new FrameLayout.LayoutParams(-1,-1));
            playReveal(host, previous, next, true, token);
            return true;
        }
        if (!targetPrimary) return false;
        currentIsFabPage = false;
        if (firstPrimaryIcons) {
            lastPrimaryTab = tab;
            showImmediately(host, previous, next);
            introIcons(next);
            return true;
        }
        final int direction = lastPrimaryTab >= HOME && lastPrimaryTab <= LAST_TAB
                ? Integer.compare(tab, lastPrimaryTab) : 0;
        lastPrimaryTab = tab;
        if(direction==0||previous==null||host.getWidth()==0){
            committedProgress=0f;
            showImmediately(host,previous,next);
            return true;
        }
        // Incoming page is above outgoing page. Only the outgoing layer blurs.
        // Finish and dispose both layers on cancellation, navigation or reduced motion.
        float initial=Math.min(1f,Math.max(0f,committedProgress));
        committedProgress=0f;
        final int width=host.getWidth();
        next.setVisibility(View.VISIBLE);next.setAlpha(1f);
        next.setTranslationX(-direction*width*(1f-initial));
        previous.setAlpha(1f);
        if (initial > 0f) pinSwipeDock(previous, next, width);
        if (initial > 0f) blurSwipeContent(previous, initial);
        else blurBelow(previous,initial);
        pageAnimator=ValueAnimator.ofFloat(initial,1f);
        pageAnimator.setDuration(Math.max(75L,(long)(280L*(1f-initial))));
        pageAnimator.setInterpolator(RELEASE);
        pageAnimator.addUpdateListener(a->{
            if(token!=visualGeneration)return;
            float p=(Float)a.getAnimatedValue();
            next.setTranslationX(-direction*width*(1f-p));
            if (initial > 0f) {
                blurSwipeContent(previous,p);
                fadeSwipeDock(p);
            } else blurBelow(previous,p);
        });
        pageAnimator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                if(token==visualGeneration){
                    next.setClipBounds(null);
                    restoreSwipeDock();
                    blurSwipeContent(previous, 0f);
                    showImmediately(host,previous,next);
                }
            }
        });
        pageAnimator.start();
        return true;
    }

    private static boolean protectedHorizontalTarget(View child, float rawX, float rawY) {
        if (child == null || child.getVisibility() != View.VISIBLE
                || child.getWidth() <= 0 || child.getHeight() <= 0) return false;
        int[] location = new int[2];
        child.getLocationOnScreen(location);
        if (rawX < location[0] || rawX > location[0]+child.getWidth()
                || rawY < location[1] || rawY > location[1]+child.getHeight()) return false;
        if (child instanceof HorizontalScrollView || child instanceof EditText
                || child instanceof SeekBar
                || child.canScrollHorizontally(-1) || child.canScrollHorizontally(1)) return true;
        if (!(child instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) child;
        for (int i=group.getChildCount()-1;i>=0;i--)
            if (protectedHorizontalTarget(group.getChildAt(i),rawX,rawY)) return true;
        return false;
    }

    private void discardPreview(){
        if(previewPage!=null&&previewHost!=null)removeIfAttached(previewHost,previewPage);
        previewPage=null;previewHost=null;previewTarget=-1;
        restoreSwipeDock();
    }

    private void fadeSwipeDock(float progress) {
        if (swipeDock != null && swipeDock.getBackground() != null) {
            float fade = .30f * (float) Math.sin(Math.PI * progress);
            swipeDock.getBackground().setAlpha(Math.round(dockBackgroundAlpha * (1f - fade)));
        }
    }

    private void pinSwipeDock(View screen, View incoming, int width) {
        View dock = screen.findViewWithTag(PRIMARY_DOCK_TAG);
        if (dock == null || dock.getBackground() == null || dock.getParent() != screen
                || dock.getTop() <= 0) return;
        swipeDock = dock;
        dockBackgroundAlpha = dock.getBackground().getAlpha();
        incoming.setClipBounds(new android.graphics.Rect(0, 0, width, dock.getTop()));
    }

    private void restoreSwipeDock() {
        if (swipeDock != null && swipeDock.getBackground() != null)
            swipeDock.getBackground().setAlpha(dockBackgroundAlpha);
        swipeDock = null;
    }

    private void resetSwipe(View screen,boolean committed){
        if(dragging&&originalTabs!=null)
            NavigationVisualDecorator.endSwipe(originalTabs,swipeStartTab,swipeProgress,committed);
        tracking=false;dragging=false;swipeProgress=0f;
        if(!committed){discardPreview();clearOptics(screen);blurSwipeContent(screen,0f);}
    }

    private void settleCancelled(View screen,FrameLayout host){
        if(previewPage==null||!animate()||swipeProgress<=0f){resetSwipe(screen,false);return;}
        final View incoming=previewPage;
        final int direction=dragDirection;
        final int token=++visualGeneration;
        float initial=swipeProgress;
        if(originalTabs!=null)NavigationVisualDecorator.endSwipe(originalTabs,swipeStartTab,swipeProgress,false);
        tracking=false;dragging=false;swipeProgress=0f;
        pageAnimator=ValueAnimator.ofFloat(initial,0f);
        pageAnimator.setDuration(180L);pageAnimator.setInterpolator(RELEASE);
        pageAnimator.addUpdateListener(a->{
            if(token!=visualGeneration)return;
            float p=(Float)a.getAnimatedValue();
            incoming.setTranslationX(-direction*host.getWidth()*(1f-p));
            blurSwipeContent(screen,p);
            fadeSwipeDock(p);
        });
        pageAnimator.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator a){
                if(token==visualGeneration){discardPreview();clearOptics(screen);blurSwipeContent(screen,0f);}
            }
        });
        pageAnimator.start();
    }

    /** A horizontal intent cancels the child gesture once, then moves the real
     * adjacent page over the current page. Vertical scrolling and tap/hold
     * remain native until the directional threshold is crossed. */
    public boolean interceptSwipe(MotionEvent event,FrameLayout host,View screen,
                                  boolean allowed,int tab,Consumer<MotionEvent> cancelChild,
                                  IntFunction<View> previewBuilder){
        int action=event.getActionMasked();
        if(swallowGesture){
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)swallowGesture=false;
            return true;
        }
        if(pageAnimator!=null&&pageAnimator.isRunning()){
            if(action==MotionEvent.ACTION_DOWN)swallowGesture=true;
            return true;
        }
        if(!allowed||host==null||screen==null||originalTabs==null||tab<HOME||tab>LAST_TAB){
            if(tracking||dragging)resetSwipe(screen,false);
            return false;
        }
        switch(action){
            case MotionEvent.ACTION_DOWN:
                resetSwipe(screen,false);
                startX=event.getX();startY=event.getY();swipeStartTab=tab;
                tracking=startY>Ui.dp(context,72)&&startY<host.getHeight()-Ui.dp(context,72)
                        &&startX>Ui.dp(context,18)&&startX<host.getWidth()-Ui.dp(context,18)
                        &&!protectedHorizontalTarget(screen,event.getRawX(),event.getRawY());
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                boolean consumed=dragging;
                if(consumed){settleCancelled(screen,host);swallowGesture=action!=MotionEvent.ACTION_CANCEL;}
                else resetSwipe(screen,false);
                return consumed;
            case MotionEvent.ACTION_MOVE:
                if(!tracking||swipeStartTab!=tab)return dragging;
                float dx=event.getX()-startX,dy=event.getY()-startY;
                if(!dragging){
                    if(Math.abs(dy)>Ui.dp(context,16)&&Math.abs(dy)>Math.abs(dx)*1.1f){
                        resetSwipe(screen,false);return false;
                    }
                    int direction=dx>0f?1:-1;
                    int target=tab+direction;
                    if(Math.abs(dx)>Math.max(Ui.dp(context,18),ViewConfiguration.get(context).getScaledTouchSlop()*1.5f)
                            &&Math.abs(dx)>Math.abs(dy)*1.08f&&target>=HOME&&target<=LAST_TAB){
                        dragging=true;dragDirection=direction;previewTarget=target;
                        MotionEvent cancel=MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        cancelChild.accept(cancel);cancel.recycle();
                        if(animate()){
                            try{
                                previewPage=previewBuilder.apply(target);
                                if(previewPage!=null){
                                    previewHost=host;
                                    previewPage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                                    previewPage.setTranslationX(-direction*host.getWidth());
                                    host.addView(previewPage,new FrameLayout.LayoutParams(-1,-1));
                                    pinSwipeDock(screen, previewPage, host.getWidth());
                                }
                            }catch(RuntimeException unavailable){discardPreview();previewTarget=target;}
                        }
                    }
                }
                if(dragging){
                    swipeProgress=Math.max(0f,Math.min(1f,dx*dragDirection/Math.max(1f,host.getWidth())));
                    if(previewPage!=null){
                        previewPage.setTranslationX(-dragDirection*host.getWidth()*(1f-swipeProgress));
                        blurSwipeContent(screen,swipeProgress);
                        fadeSwipeDock(swipeProgress);
                    }
                    NavigationVisualDecorator.followSwipe(originalTabs,tab,tab+dragDirection,swipeProgress);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
                if(!dragging){tracking=false;return false;}
                float distance=(event.getX()-startX)*dragDirection;
                int target=tab+dragDirection;
                long elapsed=Math.max(1L,event.getEventTime()-event.getDownTime());
                boolean fling=elapsed<=350L&&distance>=Ui.dp(context,36)
                        &&distance*1000f/elapsed>=Ui.dp(context,220);
                TextView destination=(fling||distance>=Math.min(Ui.dp(context,82),host.getWidth()*.18f))
                        &&target>=HOME&&target<=LAST_TAB?originalTabs[target]:null;
                if(destination!=null&&destination.isAttachedToWindow()){
                    committedProgress=previewPage!=null?swipeProgress:0f;
                    resetSwipe(screen,true);
                    destination.performClick();
                    // A route that failed its auth/availability check must not
                    // leave a non-interactive preview covering the live page.
                    if(previewPage!=null){discardPreview();clearOptics(screen);blurSwipeContent(screen,0f);committedProgress=0f;}
                }else{settleCancelled(screen,host);}
                return true;
            default:return dragging;
        }
    }
}
